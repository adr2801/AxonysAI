package com.axonys.ai

object AgentRuntimePolicy {
    fun canDisplayNotifications(paused: Boolean, pushEnabled: Boolean, appAllowed: Boolean, channelAllowed: Boolean) =
        !paused && pushEnabled && appAllowed && channelAllowed

    fun shouldRetry(statusCode: Int?, attempt: Int): Boolean =
        attempt < 6 && (statusCode == null || statusCode == 429 || statusCode >= 500)

    fun explanation(type: String): String = when (type) {
        "proactive_reasoning" -> "Analyse proactive du contexte Axonys."
        "morning_briefing" -> "Ton briefing autorisé, à partir de tes tâches et du contexte Google disponible."
        "task_due" -> "Une tâche en attente possède une échéance proche que tu as définie."
        "calendar_prep" -> "Un rendez-vous Google à venir a été relu avant ce rappel."
        "calendar_scan" -> "Vérification bornée des prochains rendez-vous Google."
        "briefing_requested" -> "Préparation du briefing que tu as autorisé."
        else -> "Activité de l’agent cloud."
    }

    fun statusLabel(status: String): String = when (status) {
        "pending", "retry" -> "En attente"
        "running" -> "En cours"
        "completed" -> "Terminé"
        "dead" -> "Échec persistant"
        "cancelled" -> "Annulé"
        "pushed" -> "Push envoyé"
        "acknowledged" -> "Affiché par l’application"
        "expired" -> "Expiré"
        else -> status
    }

    fun skipExplanation(reason: String): String = when (reason) {
        "AGENT_DISABLED", "GLOBAL_PAUSE" -> "Agent en pause."
        "MODEL_DAILY_LIMIT" -> "Le budget d’analyse quotidien est atteint."
        "SCENARIO_DISABLED" -> "Ce scénario n’est pas autorisé."
        "DAILY_LIMIT", "MODEL_DAILY_LIMIT" -> "Le budget quotidien est atteint."
        "TASK_CHANGED_OR_EXPIRED", "TASK_NOT_FOUND" -> "La tâche a changé, a disparu ou le rappel n’est plus utile."
        "EVENT_CHANGED_OR_EXPIRED" -> "Le rendez-vous a changé ou a déjà commencé."
        "EXPIRED_AFTER_QUIET_HOURS" -> "Les horaires silencieux dépassent la durée utile du rappel."
        "WORKSPACE_DISCONNECTED" -> "La connexion Workspace serveur est absente."
        "LEASE_LOST" -> "Le travail n’appartient plus à ce worker; aucune publication autorisée."
        else -> "La politique n’a pas autorisé cet envoi ($reason)."
    }
}
