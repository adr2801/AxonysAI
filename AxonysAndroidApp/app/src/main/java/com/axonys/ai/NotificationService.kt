package com.axonys.ai

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import org.json.JSONArray

class NotificationService : NotificationListenerService() {

    companion object {
        private const val LOGS_KEY_PREFIX = "notif_logs_"
        private const val CAPTURE_FLAG_PREFIX = "notif_capture_enabled_"
        private const val LEGACY_PREFS = "notification_logs"
        private const val LEGACY_KEY = "entries"
        private const val MAX_LOGS = 50
        private val lock = Any()

        fun isCaptureEnabled(context: android.content.Context, owner: String): Boolean {
            val prefs = try {
                PrefsManager.getEncryptedPrefs(context)
            } catch (_: IllegalStateException) {
                return false
            }
            if (prefs.contains(CAPTURE_FLAG_PREFIX + owner)) {
                return prefs.getBoolean(CAPTURE_FLAG_PREFIX + owner, false)
            }
            // Migration unique : les utilisateurs existants (logs legacy non
            // vides) gardent la capture, les nouveaux sont en opt-in explicite.
            val legacy = context.getSharedPreferences(LEGACY_PREFS, MODE_PRIVATE)
                .getString(LEGACY_KEY, null)
            val migrated = !legacy.isNullOrBlank() && legacy != "[]"
            prefs.edit().putBoolean(CAPTURE_FLAG_PREFIX + owner, migrated).apply()
            if (legacy != null) {
                context.getSharedPreferences(LEGACY_PREFS, MODE_PRIVATE).edit().remove(LEGACY_KEY).apply()
            }
            return migrated
        }

        fun setCaptureEnabled(context: android.content.Context, owner: String, enabled: Boolean) {
            try {
                PrefsManager.getEncryptedPrefs(context).edit()
                    .putBoolean(CAPTURE_FLAG_PREFIX + owner, enabled).apply()
                if (!enabled) {
                    PrefsManager.getEncryptedPrefs(context).edit()
                        .remove(LOGS_KEY_PREFIX + owner).apply()
                }
            } catch (_: IllegalStateException) {
                Log.w("AxonysNotif", "Capture flag not persisted: encrypted storage unavailable")
            }
        }

        fun getRecentNotifications(context: android.content.Context): String {
            val logs = readLogs(context)
            return if (logs.isEmpty()) "Aucune notification récente."
            else logs.takeLast(10).joinToString("\n")
        }

        private fun ownerKey(context: android.content.Context): String? {
            val owner = AgentSettingsOutbox.owner(context) ?: return null
            return LOGS_KEY_PREFIX + owner
        }

        private fun readLogs(context: android.content.Context): MutableList<String> {
            val key = ownerKey(context) ?: return mutableListOf()
            val encrypted = try {
                PrefsManager.getEncryptedPrefs(context)
            } catch (_: IllegalStateException) {
                return mutableListOf()
            }
            val rawLogs = encrypted.getString(key, null) ?: return mutableListOf()
            return try {
                val json = JSONArray(rawLogs)
                MutableList(json.length()) { index -> json.getString(index) }
            } catch (error: Exception) {
                Log.w("AxonysNotif", "Historique de notifications invalide: ${error.message}")
                mutableListOf()
            }
        }

        private fun writeLogs(context: android.content.Context, logs: List<String>) {
            val key = ownerKey(context) ?: return
            val encrypted = try {
                PrefsManager.getEncryptedPrefs(context)
            } catch (_: IllegalStateException) {
                return
            }
            val json = JSONArray()
            logs.forEach(json::put)
            encrypted.edit().putString(key, json.toString()).apply()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName
        val title = sbn.notification.extras.getString("android.title") ?: ""
        val text = sbn.notification.extras.getCharSequence("android.text")?.toString() ?: ""

        if (text.isNotBlank() && !packageName.contains("com.axonys.ai")) {
            val owner = AgentSettingsOutbox.owner(applicationContext) ?: return
            if (!isCaptureEnabled(applicationContext, owner)) return
            val logEntry = "[$packageName] $title: $text"
            synchronized(lock) {
                val logs = readLogs(applicationContext)
                logs.add(logEntry)
                if (logs.size > MAX_LOGS) logs.removeAt(0)
                writeLogs(applicationContext, logs)
            }
            // Jamais de contenu tiers en logcat : seul le paquet.
            Log.d("AxonysNotif", "Capture: $packageName")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val packageName = sbn.packageName
        val title = sbn.notification.extras.getString("android.title") ?: ""
        val text = sbn.notification.extras.getCharSequence("android.text")?.toString() ?: ""

        if (text.isNotBlank() && !packageName.contains("com.axonys.ai")) {
            val owner = AgentSettingsOutbox.owner(applicationContext) ?: return
            if (!isCaptureEnabled(applicationContext, owner)) return
            // Suppression par préfixe exact uniquement (fini le contains(text)
            // qui effaçait des entrées sans rapport).
            val prefix = "[$packageName] $title:"
            synchronized(lock) {
                val logs = readLogs(applicationContext)
                val initialSize = logs.size
                logs.removeAll { it.startsWith(prefix) }
                if (logs.size != initialSize) {
                    writeLogs(applicationContext, logs)
                    Log.d("AxonysNotif", "Suppression log notification: $packageName")
                }
            }
        }
    }
}
