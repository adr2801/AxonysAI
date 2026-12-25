@file:OptIn(ExperimentalProjectedApi::class, ExperimentalComposeUiApi::class)

package com.axonys.ai.xr

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.xr.glimmer.Button
import androidx.xr.glimmer.Card
import androidx.xr.glimmer.GlimmerTheme
import androidx.xr.glimmer.Text
import androidx.xr.glimmer.googlefonts.createGoogleSansFlexTypography
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import androidx.xr.projected.permissions.ProjectedPermissionsResultContract
import androidx.xr.projected.permissions.ProjectedPermissionsRequestParams
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.tasks.Tasks
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Activité projetée sur les lunettes.
 *
 * Le tap est l'action principale et contextuelle : arrêter l'audio, couper le
 * micro, annoncer le traitement, demander la permission micro, répéter le
 * dernier message ou annoncer l'état prêt. Le bouton Parler est atteint par
 * swipe et n'est jamais le focus initial ; la sortie se fait par le swipe
 * arrière.
 */
class GlassesMainActivity : ComponentActivity() {

    private lateinit var audioInterface: AudioInterface
    private lateinit var voiceInterface: VoiceInterface
    private lateinit var viewModel: AxonysViewModel

    @Volatile
    private var cachedIdentityToken: String? = null

    @Volatile
    private var cachedIdentityExpiryMs: Long = 0L

    /** Jeton d'identité Google pour le backend ; jamais journalisé ni stocké. */
    private suspend fun freshIdentityToken(): String? = withContext(Dispatchers.IO) {
        val clientId = BuildConfig.GOOGLE_CLIENT_ID
        if (clientId.isBlank()) return@withContext null
        val now = System.currentTimeMillis()
        cachedIdentityToken?.takeIf { now < cachedIdentityExpiryMs }?.let { return@withContext it }
        try {
            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(clientId)
                .build()
            val account = Tasks.await(
                GoogleSignIn.getClient(this@GlassesMainActivity, options).silentSignIn(),
                15,
                TimeUnit.SECONDS,
            )
            account.idToken?.takeIf { it.isNotBlank() }?.also { token ->
                cachedIdentityToken = token
                cachedIdentityExpiryMs = now + 45 * 60 * 1000L
            }
        } catch (e: Exception) {
            // Aucun contenu de jeton dans le log.
            Log.w("AxonysDebug", "Jeton d'identité XR indisponible : ${e.javaClass.simpleName}")
            null
        }
    }

    @Suppress("DEPRECATION")
    private val requestPermissionLauncher:
        ActivityResultLauncher<List<ProjectedPermissionsRequestParams>> =
        registerForActivityResult(ProjectedPermissionsResultContract()) { results ->
            if (results[Manifest.permission.RECORD_AUDIO] == true) {
                Log.d("AxonysDebug", "Permission micro accordée par le système")
                viewModel.onMicrophonePermissionGranted()
            } else {
                Log.e("AxonysDebug", "Permission micro refusée ou erreur système")
                viewModel.onMicrophonePermissionDenied()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Le premier élément focusable reçoit le focus initial : la carte tap.
        ComposeUiFlags.isInitialFocusOnFocusableAvailable = true

        // Backend authentifié : aucun secret fournisseur dans la bibliothèque XR.
        val backend = XrBackendClient(BuildConfig.AXONYS_BASE_URL) { freshIdentityToken() }
        val aiClient = AxonysAiClient { prompt -> backend.chat(prompt) }

        // Message d'accueil français : première réponse réellement répétable.
        val greeting = getString(R.string.hello_ai_glasses)
        audioInterface = AudioInterface(this, greeting)
        lifecycle.addObserver(audioInterface)

        viewModel = AxonysViewModel(aiClient, audioInterface, initialGreeting = greeting)
        // Nom d'assistant du compte (écran Identité) pour les états affichés/parlés.
        lifecycleScope.launch {
            backend.fetchAssistantName()?.let { viewModel.setAssistantName(it) }
            // Phase 1 : avatar généré du compte affiché sur les lunettes.
            viewModel.setAvatarBytes(backend.fetchAssistantAvatarBytes())
        }
        viewModel.setRecordPermission(
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )

        voiceInterface = VoiceInterface(
            context = this,
            onResult = { text -> viewModel.onVoiceResult(text) },
            onError = { code -> viewModel.onVoiceError(code) }
        )
        viewModel.bindVoiceInterface(voiceInterface)

        // Swipe arrière : callback dispatcher (l'ancien onBackPressed
        // déprécié peut ne pas être invoqué avec le retour prédictif) —
        // arrêter TTS et micro, puis fermer réellement l'activité.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                audioInterface.stopSpeaking()
                voiceInterface.stopListening()
                finish()
            }
        })

        setContent {
            GlimmerTheme(
                typography = createGoogleSansFlexTypography()
            ) {
                HomeScreen(
                    viewModel = viewModel,
                    requestRecordAudioPermission = ::requestRecordAudioPermission
                )
            }
        }
    }

    private fun requestRecordAudioPermission() {
        val params = ProjectedPermissionsRequestParams(
            permissions = listOf(Manifest.permission.RECORD_AUDIO),
            rationale = getString(R.string.permission_mic_rationale)
        )
        requestPermissionLauncher.launch(listOf(params))
        Log.d("AxonysDebug", "Demande de permission micro")
    }

    override fun onResume() {
        super.onResume()
        // La permission peut avoir été accordée ou révoquée hors de l'écran XR.
        viewModel.setRecordPermission(
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceInterface.destroy()
    }
}

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: AxonysViewModel,
    requestRecordAudioPermission: () -> Unit
) {
    val uiText by viewModel.uiText.collectAsState()
    val tapLabel by viewModel.tapLabel.collectAsState()
    val isListening by viewModel.isListening.collectAsState()
    val isProcessing by viewModel.isProcessing.collectAsState()
    val avatarBytes by viewModel.avatarBytes.collectAsState()

    val context = LocalContext.current

    GlassesScreen(
        modifier = modifier,
        uiText = uiText,
        tapLabel = tapLabel,
        isListening = isListening,
        isProcessing = isProcessing,
        avatarBytes = avatarBytes,
        onTap = {
            viewModel.onTapGesture(
                hasRecordPermission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED,
                requestPermission = requestRecordAudioPermission
            )
        },
        onTalk = {
            viewModel.onTalkGesture(
                hasRecordPermission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED,
                requestPermission = requestRecordAudioPermission
            )
        }
    )
}

/**
 * Écran stateless, pour l'aperçu et les tests visuels.
 *
 * La carte principale est composée en premier et porte le focus initial ;
 * le bouton Parler vient après dans l'ordre de focus (swipe).
 */
@Composable
fun GlassesScreen(
    uiText: String,
    tapLabel: String,
    isListening: Boolean,
    isProcessing: Boolean,
    onTap: () -> Unit,
    onTalk: () -> Unit,
    modifier: Modifier = Modifier,
    avatarBytes: ByteArray? = null
) {
    val primaryFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        primaryFocus.requestFocus()
    }

    Box(
        modifier = modifier
            .background(GlimmerTheme.colors.background)
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Surface principale : reçoit le tap et le focus initial.
            Card(
                onClick = onTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(primaryFocus),
                title = { Text(stringResource(id = R.string.app_name)) }
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Phase 1 + Phase 7 (plan v21) : visage de l'assistant
                    // sur les lunettes — avatar généré du compte quand
                    // disponible, sinon preset par défaut (cercle Nova).
                    val avatarBitmap = remember(avatarBytes) {
                        avatarBytes?.let { bytes ->
                            runCatching {
                                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }.getOrNull()?.asImageBitmap()
                        }
                    }
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .semantics { contentDescription = "Avatar de ton assistant" }
                        )
                    } else {
                        // Preset par défaut quand aucun avatar généré n'est
                        // connu du compte : cercle Nova (bleu-violet) pour
                        // garder un visage identifiables sur les lunettes.
                        val primaryColor = GlimmerTheme.colors.primary
                        Canvas(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .semantics { contentDescription = "Axonys : prêt" }
                        ) {
                            val size = size.minDimension
                            drawCircle(
                                color = primaryColor,
                                center = Offset(size / 2f, size / 2f),
                                radius = size / 2f
                            )
                        }
                    }
                    Text(
                        text = uiText,
                        modifier = Modifier.fillMaxWidth(),
                        style = GlimmerTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = tapLabel,
                        modifier = Modifier.fillMaxWidth(),
                        style = GlimmerTheme.typography.bodyMedium,
                        color = GlimmerTheme.colors.secondary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Bouton secondaire, accessible par swipe après la surface tap.
            Button(
                onClick = onTalk,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isProcessing
            ) {
                Text(
                    text = when {
                        isListening -> "Arrêter l'écoute"
                        isProcessing -> "Réflexion…"
                        else -> stringResource(id = R.string.talk)
                    }
                )
            }
        }
    }
}

@Preview(device = "id:ai_glasses_device", backgroundColor = 0x00FF00)
@Composable
fun GlassesScreenPreview() {
    GlimmerTheme(
        typography = createGoogleSansFlexTypography()
    ) {
        GlassesScreen(
            uiText = "Axonys est prêt. Touchez pour répéter, balayez pour parler.",
            tapLabel = "Touchez pour répéter",
            isListening = false,
            isProcessing = false,
            onTap = {},
            onTalk = {}
        )
    }
}
