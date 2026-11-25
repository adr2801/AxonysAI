package com.axonys.ai

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

class AuthManager(private val activity: ComponentActivity) {

    // Aligné Console (14/10/2026) : scopes NARROWEST pour ce que fait le
    // client local — gmail.readonly (lecture chat), calendar.events.readonly
    // (lecture agenda), gmail.compose (envoi sur demande explicite), drive.readonly
    // (recherche Drive). L'écriture (calendar.events) est ajoutée uniquement via
    // le flux OAuth serveur (with_write=true) sur demande explicite.
    // Supprimés : gmail.modify (restreint), calendar.events (write, opt-in serveur),
    // documents (jamais utilisé), drive.file (ne couvre pas les fichiers utilisateur),
    // calendar.readonly (plus large que calendar.events.readonly).
    private val scope = "oauth2:https://www.googleapis.com/auth/gmail.readonly https://www.googleapis.com/auth/calendar.events.readonly https://www.googleapis.com/auth/gmail.compose https://www.googleapis.com/auth/drive.readonly"

    var onAuthSuccess: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null
    /** Callback appelee quand l'identite Google est etablie sans aucun scope
     *  Workspace (usage onboarding Board : fiche declaree, reprise multi-appareils). */
    var onIdentitySuccess: ((String) -> Unit)? = null
    /** Callback appelee apres la purge locale de la deconnexion, juste avant
     *  la recreation de l'activite : l'appelant remet a zero l'etat en memoire
     *  (le ViewModel survit a `recreate()`). */
    var onSignedOut: (() -> Unit)? = null

    private val googleSignInLauncher =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                handleSignInResult(account)
            } catch (e: ApiException) {
                Log.e("AxonysAuth", "Google Sign-In failed: ${e.statusCode}")
                onError?.invoke("Erreur Google: ${e.statusCode}") ?: Toast.makeText(activity, "Erreur Google: ${e.statusCode}", Toast.LENGTH_LONG).show()
            }
        }

    private val googleSignInIdentityOnlyLauncher =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                handleIdentityOnlyResult(account)
            } catch (e: ApiException) {
                Log.e("AxonysAuth", "Google Sign-In (identity only) failed: ${e.statusCode}")
                onError?.invoke("Erreur Google: ${e.statusCode}") ?: Toast.makeText(activity, "Erreur Google: ${e.statusCode}", Toast.LENGTH_LONG).show()
            }
        }

    /** Connexion complete : identite + acces Workspace (Gmail, Agenda, Drive,
     *  composition). Les scopes Workspace sont demandes dans ce flux. */
    fun startSignIn() {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail().requestProfile()
            .requestScopes(Scope("https://www.googleapis.com/auth/gmail.readonly"), Scope("https://www.googleapis.com/auth/calendar.events.readonly"), Scope("https://www.googleapis.com/auth/gmail.compose"), Scope("https://www.googleapis.com/auth/drive.readonly"))
            .requestIdToken(BuildConfig.GOOGLE_CLIENT_ID)
            .build()
        val client = GoogleSignIn.getClient(activity, gso)
        googleSignInLauncher.launch(client.signInIntent)
    }

    /** Connexion identite seulement : email, profil et jeton d'identite JWT.
     *  Aucun scope Workspace n'est demande. Utilisee a l'etape 1 de l'onboarding
     *  Board pour rattacher la fiche declaree au bon compte sans imposer
     *  l'acces aux mails/agenda/Drive. */
    fun signInIdentityOnly() {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail().requestProfile()
            .requestIdToken(BuildConfig.GOOGLE_CLIENT_ID)
            .build()
        val client = GoogleSignIn.getClient(activity, gso)
        googleSignInIdentityOnlyLauncher.launch(client.signInIntent)
    }

    /** Connexion complete Workspace : identite + scopes Gmail, Calendar, Drive.
     *  Utilisee quand l'utilisateur veut activer l'acces aux donnees Workspace. */
    fun signInWorkspace() {
        startSignIn()
    }

    private fun handleSignInResult(account: GoogleSignInAccount?) {
        if (account != null) {
            val gAccount = account.account
            if (gAccount == null) {
                Log.e("AxonysAuth", "Google Account is null")
                onError?.invoke("Compte Google introuvable")
                return
            }
            activity.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val token = GoogleAuthUtil.getToken(activity, gAccount, scope)
                    val prefs = PrefsManager.getEncryptedPrefs(activity)
                    val editor = prefs.edit()
                        .putString("google_id_token", token)
                        .putString("user_name", account.displayName ?: "Utilisateur")
                    // Jamais de non-JWT dans le slot d'identité (cf. getFreshIdentityToken).
                    account.idToken?.takeIf { isPlausibleJwt(it) }?.let {
                        editor.putString("axonys_identity_token", it)
                    }
                    editor.apply()
                    // Le cache mémoire doit être aligné tout de suite : sans ça
                    // les premiers appels cloud partent sans Bearer.
                    primeIdentityToken(account.idToken)
                    withContext(Dispatchers.Main) {
                        onMessage?.invoke("Accès Workspace activé !") ?: Toast.makeText(activity, "Accès Workspace activé !", Toast.LENGTH_SHORT).show()
                        onAuthSuccess?.invoke(account.displayName ?: "")
                    }
                } catch (e: Exception) {
                    Log.e("AxonysAuth", "Workspace token acquisition failed: ${e.javaClass.simpleName}")
                    if (e is UserRecoverableAuthException) {
                        e.intent?.let { googleSignInLauncher.launch(it) }
                    } else {
                        withContext(Dispatchers.Main) {
                            onError?.invoke("Erreur d'authentification workspace : ${e.message}")
                        }
                    }
                }
            }
        }
    }

    /** Gestion du resultat d'une connexion identite-seule : seul le jeton
     *  d'identite (JWT) est stocke dans axonys_identity_token. Aucun jeton
     *  d'acces Workspace (google_id_token) n'est demande ni stocke ici. */
    private fun handleIdentityOnlyResult(account: GoogleSignInAccount?) {
        if (account != null) {
            account.idToken?.takeIf { isPlausibleJwt(it) }?.let { idToken ->
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    val prefs = PrefsManager.getEncryptedPrefs(activity)
                    prefs.edit()
                        .putString("axonys_identity_token", idToken)
                        .putString("user_name", account.displayName ?: "Utilisateur")
                        .apply()
                    // Même raison que dans handleSignInResult : l'intercepteur
                    // lit le cache mémoire, il doit être rempli immédiatement.
                    primeIdentityToken(idToken)
                    withContext(Dispatchers.Main) {
                        onIdentitySuccess?.invoke(account.displayName ?: "")
                        onMessage?.invoke("Compte lie a Axonys.") ?: Toast.makeText(activity, "Compte lie a Axonys.", Toast.LENGTH_SHORT).show()
                    }
                }
            } ?: run {
                Log.e("AxonysAuth", "No usable identity token from Google sign-in")
                onError?.invoke("Jeton d'identite Google inutilisable")
            }
        }
    }

    fun signOut() {
        androidx.work.WorkManager.getInstance(activity).cancelAllWorkByTag("agent-notification-sync")
        androidx.work.WorkManager.getInstance(activity).cancelAllWorkByTag("agent-settings-sync")
        val client = GoogleSignIn.getClient(activity, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build())
        val prefs = PrefsManager.getEncryptedPrefs(activity)
        activity.lifecycleScope.launch(Dispatchers.IO) {
            // Le cache mémoire survit à la purge des prefs : le vider aussi,
            // sinon un jeton déjà révoqué serait servi encore 50 s.
            invalidateIdentityToken()
            val pushToken = prefs.getString("axonys_registered_push_token", null)
            val identityToken = withTimeoutOrNull(8000) {
                getFreshIdentityToken(activity)
            }
            if (pushToken != null && identityToken != null) {
                withTimeoutOrNull(5000) {
                    runCatching { AxonysRepository().revokeAgentPushToken(identityToken, pushToken) }
                }
            }
            if (identityToken != null) {
                withTimeoutOrNull(5000) {
                    runCatching { AxonysRepository().disconnectGoogleOAuth(identityToken) }
                }
            }
            withContext(Dispatchers.Main) {
                client.signOut().addOnCompleteListener {
                    prefs.edit()
                        .remove("google_id_token")
                        .remove("axonys_identity_token")
                        .remove("axonys_registered_push_token")
                        // Purge du brouillon onboarding local lie a ce compte
                        // (clefs prefixe "onboarding_", jamais de fuite vers le
                        // compte suivant).
                        .apply { prefs.all.keys.filter { it.startsWith("onboarding_") }.forEach { remove(it) } }
                        .apply()
                    onSignedOut?.invoke()
                    activity.recreate()
                }
            }
        }
    }

    suspend fun getFreshAccessToken(account: GoogleSignInAccount): String? = getFreshToken(activity, account)

    companion object {
        const val OAUTH_SCOPE = "oauth2:https://www.googleapis.com/auth/gmail.readonly https://www.googleapis.com/auth/calendar.events.readonly https://www.googleapis.com/auth/gmail.compose https://www.googleapis.com/auth/drive.readonly"
        @Volatile private var cachedIdentityToken: String? = null
        @Volatile private var cachedIdentityExpiryMs: Long = 0
        private val refreshMutex = kotlinx.coroutines.sync.Mutex()
        // Anti-boucle : limite les échecs consécutifs de refresh
        private var consecutiveFailures = 0
        private val MAX_CONSECUTIVE_FAILURES = 3
        private val FAILURE_BACKOFF_MS = 5 * 60 * 1000L // 5 min
        private var lastFailureLogMs = 0L
        private val FAILURE_LOG_THROTTLE_MS = 30_000L

        /** Éviction mémoire immédiate d'un jeton qui vient d'être refusé
         * (401, bannière reauth, sign-out) : la prochaine demande refait un
         * silent sign-in frais au lieu de rejouer la valeur morte pendant
         * la fenêtre de cache. */
        fun invalidateIdentityToken() {
            cachedIdentityToken = null
            cachedIdentityExpiryMs = 0
            consecutiveFailures = 0
        }

        /** Aligne immédiatement le cache mémoire sur un jeton fraîchement obtenu
         *  (connexion interactive). Sans cela, l'intercepteur HTTP — qui lit le
         *  cache de façon non bloquante — ne voit rien avant le prochain silent
         *  sign-in : les appels cloud partent sans Bearer juste après la
         *  connexion, jusqu'au retour dans l'app. */
        fun primeIdentityToken(token: String?) {
            val usable = token?.takeIf { isPlausibleJwt(it) && !isExpiredJwt(it) } ?: return
            cachedIdentityToken = usable
            cachedIdentityExpiryMs = cacheDeadlineMs(usable)
            consecutiveFailures = 0
        }

        /** Deadline de cache d'un jeton : son expiration réelle (`exp`) moins
         *  la marge anti-dérive, bornée à 50 min. L'ancienne valeur fixe de
         *  50 s faisait perdre un jeton encore valide ~1 h : tous les appels
         *  passant par l'intercepteur (`/chat`, `/chat/stream`, outils, tâches)
         *  partaient sans Bearer au bout d'une minute. */
        private fun cacheDeadlineMs(token: String): Long {
            val nowMs = System.currentTimeMillis()
            val maxMs = nowMs + 50 * 60 * 1000L
            val expMs = try {
                val payload = token.trim().split(".")[1]
                val padded = payload.padEnd(payload.length + (4 - payload.length % 4) % 4, '=')
                val json = String(java.util.Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
                Regex("\"exp\"\\s*:\\s*(\\d+)").find(json)
                    ?.groupValues?.get(1)?.toLongOrNull()?.times(1000L)?.minus(60_000L)
            } catch (e: Exception) {
                null
            }
            return minOf(maxMs, expMs ?: maxMs)
        }

        /** Récupère le jeton d'identité en cache **sans bloquer**.
         * Retourne le jeton s'il est valide (non expiré côté serveur, JWT plausible),
         * sinon null. Ne déclenche **jamais** de refresh — c'est le rôle
         * de `getFreshIdentityToken` appelé en arrière-plan par le ViewModel
         * ou les workers. L'intercepteur HTTP doit utiliser cette méthode
         * pour ne pas bloquer le thread OkHttp. */
        fun getCachedIdentityToken(): String? {
            val nowMs = System.currentTimeMillis()
            return cachedIdentityToken?.takeIf { nowMs < cachedIdentityExpiryMs && isPlausibleJwt(it) && !isExpiredJwt(it) }
        }

        /** Garde-fou structurel : un jeton d'identité est un JWT (3 segments).
         * Refuse le vide, les jetons d'accès opaques et toute valeur corrompue
         * — une valeur non-JWT rejouée donne des 401 `MalformedError` en boucle. */
        fun isPlausibleJwt(token: String?): Boolean {
            if (token.isNullOrBlank()) return false
            val parts = token.trim().split(".")
            return parts.size == 3 && parts.all { it.isNotEmpty() }
        }

        /** Expiration lue côté client (claim `exp`, sans vérifier la signature :
         * hygiène anti-rejeu, pas une preuve). Un JWT expiré — ou indatable —
         * ne doit jamais être envoyé ni servir de repli : le serveur le
         * rejetterait en 401 et la boucle 401/bannière repartirait.
         * `skewSeconds` absorbe la dérive d'horloge (défaut 60 s). */
        fun isExpiredJwt(token: String?, skewSeconds: Long = 60): Boolean {
            if (!isPlausibleJwt(token)) return true
            return try {
                val payload = token!!.trim().split(".")[1]
                val padded = payload.padEnd(payload.length + (4 - payload.length % 4) % 4, '=')
                val json = String(java.util.Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
                val exp = Regex("\"exp\"\\s*:\\s*(\\d+)").find(json)
                    ?.groupValues?.get(1)?.toLongOrNull() ?: return true
                exp <= System.currentTimeMillis() / 1000L + skewSeconds
            } catch (e: Exception) {
                true
            }
        }

        suspend fun getFreshIdentityToken(context: Context): String? = withContext(Dispatchers.IO) {
            if (BuildConfig.GOOGLE_CLIENT_ID.isBlank()) return@withContext null
            val nowMs = System.currentTimeMillis()
            cachedIdentityToken?.takeIf { nowMs < cachedIdentityExpiryMs && isPlausibleJwt(it) }?.let { return@withContext it }
            // Singleflight : à l'expiration du cache, tous les appelants
            // concurrents (intercepteur, workers, ViewModel) partagent UNE
            // seule course silent sign-in au lieu d'en déclencher dix en
            // parallèle — chacun un `Tasks.await` de 15 s sur son thread.
            refreshMutex.withLock {
                // Un pair a peut-être rafraîchi pendant l'attente du verrou.
                val nowLocked = System.currentTimeMillis()
                val racedCache = cachedIdentityToken
                    ?.takeIf { nowLocked < cachedIdentityExpiryMs && isPlausibleJwt(it) }
                if (racedCache != null) {
                    racedCache
                } else {
                    getFreshIdentityTokenLocked(context)
                }
            }
        }

        /** Corps verrouillé du refresh identité : ni le cache mémoire ni les
         * prefs ne sont relus par deux threads à la fois. */
        private suspend fun getFreshIdentityTokenLocked(context: Context): String? {
            val prefs = PrefsManager.getEncryptedPrefs(context)
            val rawStored = prefs.getString("axonys_identity_token", null)
            // Purge immédiate d'une valeur inutilisable : elle ne doit ni être
            // envoyée ni servir de repli (boucle 401 garantie sinon). Un
            // stocké expiré est jeté au lieu d'être rejoué : en cas d'échec
            // du silent sign-in, mieux vaut null (appel skippé) qu'un 401.
            var storedToken = rawStored?.takeIf { isPlausibleJwt(it) }
            if (!rawStored.isNullOrBlank() && storedToken == null) {
                Log.w("AxonysAuth", "Stored identity token discarded (not a JWT)")
            }
            if (storedToken != null && isExpiredJwt(storedToken)) {
                Log.w("AxonysAuth", "Stored identity token discarded (expired, not replayed)")
                storedToken = null
            }
            if (!rawStored.isNullOrBlank() && storedToken == null) {
                prefs.edit().remove("axonys_identity_token").apply()
            }
            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(BuildConfig.GOOGLE_CLIENT_ID)
                .build()
            return try {
                val account = Tasks.await(
                    GoogleSignIn.getClient(context, options).silentSignIn(),
                    15,
                    TimeUnit.SECONDS
                )
                val rawFresh = account.idToken
                val freshToken = rawFresh?.takeIf { isPlausibleJwt(it) && !isExpiredJwt(it) }
                if (freshToken == null && rawFresh != null) {
                    Log.w("AxonysAuth", "Google sign-in returned an unusable identity token (expired or malformed)")
                }
                val token = freshToken ?: storedToken?.takeIf { !isExpiredJwt(it) }
                token?.let {
                    prefs.edit().putString("axonys_identity_token", it).apply()
                    cachedIdentityToken = it
                    cachedIdentityExpiryMs = cacheDeadlineMs(it)
                    consecutiveFailures = 0 // Reset on success
                }
                token
            } catch (e: Exception) {
                // Anti-boucle : compteur d'échecs consécutifs
                consecutiveFailures++
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    Log.e("AxonysAuth", "Trop d'échecs consécutifs ($consecutiveFailures), pause de ${FAILURE_BACKOFF_MS / 1000}s")
                    cachedIdentityExpiryMs = System.currentTimeMillis() + FAILURE_BACKOFF_MS
                    return storedToken?.takeIf { !isExpiredJwt(it) }
                }
                // Log throttling : max 1 log par 30s
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastFailureLogMs > FAILURE_LOG_THROTTLE_MS) {
                    Log.w("AxonysAuth", "Unable to refresh API identity token: ${e.javaClass.simpleName}, using valid stored token or null")
                    lastFailureLogMs = nowMs
                }
                // Re-vérification : le temps a pu s'écouler pendant silentSignIn.
                storedToken?.takeIf { !isExpiredJwt(it) }?.let {
                    cachedIdentityToken = it
                    cachedIdentityExpiryMs = cacheDeadlineMs(it)
                }
                storedToken?.takeIf { !isExpiredJwt(it) }
            }
        }

        suspend fun getFreshToken(context: Context, googleAccount: GoogleSignInAccount?): String? = withContext(Dispatchers.IO) {
            val prefs = PrefsManager.getEncryptedPrefs(context)
            val storedToken = prefs.getString("google_id_token", null)
            // Compte en cache périmé (processus relancé, compte retiré…) :
            // relecture fraîche avant de rejouer un jeton stocké qui a
            // peut-être vécu (~1 h de vie pour un access token).
            val account = googleAccount ?: GoogleSignIn.getLastSignedInAccount(context)
            val gAccount = account?.account ?: return@withContext storedToken

            try {
                storedToken?.let { GoogleAuthUtil.clearToken(context, it) }
                val newToken = GoogleAuthUtil.getToken(context, gAccount, OAUTH_SCOPE)
                prefs.edit().putString("google_id_token", newToken)
                    .remove(WORKSPACE_RECONSENT_NEEDED).apply()
                newToken
            } catch (e: Exception) {
                // Log throttling : max 1 log par 30s
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastFailureLogMs > FAILURE_LOG_THROTTLE_MS) {
                    Log.w("AxonysAuth", "Workspace token refresh failed: ${e.javaClass.simpleName}")
                    lastFailureLogMs = nowMs
                }
                // Panne réseau : l'ancien jeton vit peut-être encore, on le
                // garde. Échec d'authentification/consentement : le renvoyer
                // produirait des 401 Google en boucle — on rend null pour que
                // les outils répondent « reconnecte » au lieu d'échouer en silence.
                // Cas re-consentement exigé par Google (scopes modifiés, grant
                // révoqué partiellement) : on lève un drapeau persistant pour
                // afficher la bannière « reconnecte » au lieu de mourir en silence.
                if (e is UserRecoverableAuthException) {
                    prefs.edit().putString(WORKSPACE_RECONSENT_NEEDED, System.currentTimeMillis().toString()).apply()
                    null
                } else if (e is java.io.IOException) storedToken else null
            }
        }

        /** Drapeau persistant « Google exige un nouveau consentement ».
         * Posé par getFreshToken, consommé par le ViewModel (bannière),
         * effacé à chaque jeton frais ou à l'acquittement. Jamais de jeton ici. */
        const val WORKSPACE_RECONSENT_NEEDED = "workspace_reconsent_needed"

        fun consumeWorkspaceReconsentNeeded(context: Context): Boolean {
            val prefs = PrefsManager.getEncryptedPrefs(context)
            if (!prefs.contains(WORKSPACE_RECONSENT_NEEDED)) return false
            prefs.edit().remove(WORKSPACE_RECONSENT_NEEDED).apply()
            return true
        }
    }
}
