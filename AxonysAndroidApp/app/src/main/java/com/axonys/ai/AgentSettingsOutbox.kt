package com.axonys.ai

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.gson.Gson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AgentSettingsIntent(
    val enabled: Boolean? = null,
    val dailyLimit: Int? = null,
    val discrete: Boolean? = null,
    val quietStart: String? = null,
    val quietEnd: String? = null,
    val clearQuiet: Boolean? = null,
    val briefingTime: String? = null,
    val autonomyLevel: String? = null,
    val autonomyByDomain: Map<String, String>? = null,
    val autonomyLevels: Map<String, Int>? = null,
    val notifStyle: String? = null,
    val scenarioChanges: Map<String, Boolean> = emptyMap()
) {
    fun merge(newer: AgentSettingsIntent) = AgentSettingsIntent(
        enabled = newer.enabled ?: enabled,
        dailyLimit = newer.dailyLimit ?: dailyLimit,
        discrete = newer.discrete ?: discrete,
        quietStart = if (newer.clearQuiet == true) null else newer.quietStart ?: quietStart,
        quietEnd = if (newer.clearQuiet == true) null else newer.quietEnd ?: quietEnd,
        clearQuiet = newer.clearQuiet ?: if (newer.quietStart != null) false else clearQuiet,
        briefingTime = newer.briefingTime ?: briefingTime,
        autonomyLevel = newer.autonomyLevel ?: autonomyLevel,
        autonomyByDomain = if (newer.autonomyLevel != null) null
            else autonomyByDomain.orEmpty() + newer.autonomyByDomain.orEmpty(),
        autonomyLevels = autonomyLevels.orEmpty() + newer.autonomyLevels.orEmpty(),
        notifStyle = newer.notifStyle ?: notifStyle,
        scenarioChanges = scenarioChanges + newer.scenarioChanges
    )

    fun patch(remote: AgentSettings): AgentSettingsPatch {
        require(this.autonomyByDomain.orEmpty().all { (domain, level) ->
            AgentAutonomyDomain.entries.any { it.key == domain } &&
                level in setOf("consultative", "bounded", "manual")
        }) { "Réglage d’autonomie par domaine invalide." }
        require(this.autonomyLevels.orEmpty().all { (domain, level) ->
            AgentAutonomyLevelDomain.entries.any { it.key == domain } && level in 0..5
        }) { "Niveau d’autonomie invalide (0 à 5)." }
        val scenarios = remote.scenarios.toMutableSet()
        scenarioChanges.forEach { (scenario, selected) ->
            if (selected) scenarios.add(scenario) else scenarios.remove(scenario)
        }
        val autonomyByDomain = remote.effectiveAutonomyByDomain().toMutableMap()
        if (autonomyLevel != null) {
            val level = if (autonomyLevel in setOf("bounded", "manual")) autonomyLevel else "consultative"
            AgentAutonomyDomain.entries.forEach { autonomyByDomain[it.key] = level }
        }
        autonomyByDomain.putAll(this.autonomyByDomain.orEmpty())
        val mergedLevels = remote.effectiveAutonomyLevels().toMutableMap()
        if (autonomyLevel != null) {
            val derived = if (autonomyLevel == "bounded") 3 else 1
            mergedLevels["tasks"] = derived
            mergedLevels["day_planning"] = derived
        }
        mergedLevels.putAll(this.autonomyLevels.orEmpty())
        val autonomyChanged = autonomyLevel != null || !this.autonomyByDomain.isNullOrEmpty()
        val legacyAutonomyLevel = when {
            !autonomyChanged -> null
            !this.autonomyByDomain.isNullOrEmpty() -> {
                val levels = autonomyByDomain.values.toSet()
                if (levels.size == 1) levels.first() else "consultative"
            }
            else -> autonomyLevel
        }
        return AgentSettingsPatch(
            enabled = enabled ?: remote.enabled,
            timezone = java.util.TimeZone.getDefault().id,
            daily_notification_limit = dailyLimit,
            discrete_mode = discrete,
            quiet_hours_start = quietStart,
            quiet_hours_end = quietEnd,
            clear_quiet_hours = clearQuiet,
            briefing_time = briefingTime,
            scenarios = if (scenarioChanges.isEmpty()) null else scenarios.toList(),
            autonomy_level = legacyAutonomyLevel,
            autonomy_by_domain = if (autonomyChanged) autonomyByDomain else null,
            autonomy_levels = if (autonomyChanged || !this.autonomyLevels.isNullOrEmpty()) {
                mergedLevels
            } else null,
            notif_style = notifStyle
        )
    }
}

object AgentSettingsOutbox {
    private val mutex = Mutex()
    private val flushMutex = Mutex()
    private val gson = Gson()

    fun owner(context: Context): String? = GoogleSignIn.getLastSignedInAccount(context)?.id
    fun key(owner: String) = "agent_settings_outbox_$owner"

    private fun parseIntent(raw: String?): AgentSettingsIntent? {
        if (raw.isNullOrBlank()) return null
        // JSON corrompu (kill pendant commit) : entrée purgée, jamais de
        // file bloquée ni de retry infini côté worker.
        return try {
            gson.fromJson(raw, AgentSettingsIntent::class.java)
        } catch (e: Exception) {
            android.util.Log.w("AgentSettingsOutbox", "Outbox corrompue, purgée: ${e.javaClass.simpleName}")
            null
        }
    }

    suspend fun enqueue(context: Context, owner: String, intent: AgentSettingsIntent): Boolean = mutex.withLock {
        val prefs = try {
            PrefsManager.getEncryptedPrefs(context)
        } catch (e: IllegalStateException) {
            return@withLock false
        }
        val previous = parseIntent(prefs.getString(key(owner), null))
        prefs.edit().putString(key(owner), gson.toJson(previous?.merge(intent) ?: intent)).commit()
    }

    suspend fun flush(context: Context, owner: String, token: String): Boolean = flushMutex.withLock {
        if (AgentSettingsOutbox.owner(context) != owner) return@withLock false
        val prefs = try {
            PrefsManager.getEncryptedPrefs(context)
        } catch (e: IllegalStateException) {
            return@withLock false
        }
        val serialized = mutex.withLock { prefs.getString(key(owner), null) } ?: return@withLock true
        val intent = parseIntent(serialized) ?: run {
            mutex.withLock { prefs.edit().remove(key(owner)).commit() }
            return@withLock true
        }
        val repository = AxonysRepository()
        // Les erreurs réseau remontent (retry borné côté worker) ; seuls les
        // changements de compte et la corruption purgée renvoient false/true.
        val remote = repository.getAgentSettings(token).settings
        if (AgentSettingsOutbox.owner(context) != owner) return@withLock false
        repository.patchAgentSettings(token, intent.patch(remote))
        if (AgentSettingsOutbox.owner(context) != owner) return@withLock false
        mutex.withLock {
            if (prefs.getString(key(owner), null) == serialized) prefs.edit().remove(key(owner)).commit()
        }
        true
    }

    suspend fun deleteCloudData(context: Context, owner: String, token: String): Boolean = flushMutex.withLock {
        check(AgentSettingsOutbox.owner(context) == owner)
        AxonysRepository().deleteAgentData(token)
        mutex.withLock {
            val prefs = PrefsManager.getEncryptedPrefs(context)
            prefs.edit().remove(key(owner)).putBoolean("agent_paused_$owner", true).commit()
        }
    }
}
