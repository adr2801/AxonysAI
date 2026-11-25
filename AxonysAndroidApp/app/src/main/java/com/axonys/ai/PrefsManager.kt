package com.axonys.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.KeyStore

object PrefsManager {
    private const val PREFS_NAME = "AxonysSecurePrefs"
    private const val OLD_PREFS_NAME = "AxonysPrefs"

    @Volatile
    private var memoryFallback: SharedPreferences? = null

    fun getEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            createEncryptedPrefs(context)
        } catch (e: Exception) {
            Log.w("PrefsManager", "Encrypted storage error (${e.javaClass.simpleName}): attempting auto-recovery...")
            purgeCorruptedStorage(context)
            try {
                createEncryptedPrefs(context)
            } catch (retryException: Exception) {
                Log.e("PrefsManager", "Encrypted storage recovery failed: ${retryException.javaClass.simpleName}. Falling back to readable prefs.", retryException)
                getReadablePrefs(context)
            }
        }
    }

    /** Vrai si le stockage chiffré est lisible maintenant (faux après reboot
     * non déverrouillé ou clé invalidée). Ne lève jamais. */
    fun isEncryptedStorageAvailable(context: Context): Boolean {
        return try {
            createEncryptedPrefs(context)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Préférences lisibles dans tous les cas : chiffrées si possibles, sinon
     * cache mémoire volatil (jamais persisté en clair). Les écritures critiques
     * (tokens) doivent vérifier `isEncryptedStorageAvailable` et refuser de
     * persister en mode dégradé plutôt que fuir vers du stockage clair. */
    @Synchronized
    fun getReadablePrefs(context: Context): SharedPreferences {
        return try {
            createEncryptedPrefs(context)
        } catch (e: Exception) {
            Log.w("PrefsManager", "Using volatile in-memory prefs: ${e.javaClass.simpleName}")
            memoryFallback ?: context.getSharedPreferences(
                "AxonysVolatilePrefs", Context.MODE_PRIVATE
            ).also { memoryFallback = it }
        }
    }

    /** Recrée le trousseau chiffré (bouton « réparer le stockage ») : supprime
     * la clé maître invalide puis régénère. Les secrets précédents sont
     * perdus (re-login requis) — jamais de migration depuis du clair ici. */
    fun resetEncryptedStorage(context: Context): Boolean {
        return try {
            purgeCorruptedStorage(context)
            createEncryptedPrefs(context)
            synchronized(this) { memoryFallback = null }
            true
        } catch (e: Exception) {
            Log.e("PrefsManager", "Storage repair failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun purgeCorruptedStorage(context: Context) {
        runCatching {
            context.deleteSharedPreferences(PREFS_NAME)
        }
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
        }
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun getUnencryptedPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(OLD_PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Migrates sensitive data from unencrypted to encrypted prefs if necessary.
     * Idempotente et sans crash : faux si le stockage est indisponible ou si
     * un commit échoue (re-tentée au prochain démarrage).
     */
    fun migrateIfNeeded(context: Context): Boolean {
        return try {
            val oldPrefs = getUnencryptedPrefs(context)
            val newPrefs = getEncryptedPrefs(context)
            val sensitiveKeys = listOf("google_id_token", "axonys_identity_token", "user_id", "user_name")

            val newEditor = newPrefs.edit()
            val oldEditor = oldPrefs.edit()
            var migrated = false

            sensitiveKeys.forEach { key ->
                if (oldPrefs.contains(key)) {
                    if (!newPrefs.contains(key)) {
                        val value = oldPrefs.getString(key, null)
                        newEditor.putString(key, value)
                        migrated = true
                    }
                    oldEditor.remove(key)
                }
            }

            if (migrated && !newEditor.commit()) {
                Log.e("PrefsManager", "Unable to migrate credentials to encrypted storage")
                return false
            }
            if (!oldEditor.commit()) {
                Log.e("PrefsManager", "Unable to remove legacy plaintext preferences")
                return false
            }
            true
        } catch (e: Exception) {
            Log.e("PrefsManager", "Migration skipped: ${e.javaClass.simpleName}")
            false
        }
    }
}
