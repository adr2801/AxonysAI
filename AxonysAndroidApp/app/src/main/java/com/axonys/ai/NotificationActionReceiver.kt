package com.axonys.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Actions de notification sûres et réversibles uniquement :
 * « Déjà fait » et « Ignorer » passent par l’endpoint typé du serveur
 * (même objet que Décisions/chat, idempotent), le balayage remonte comme
 * signal d’attention `swiped` distinct d’un refus. Aucun envoi externe ni
 * action irréversible n’est jamais déclenché depuis une notification.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra("action_kind") ?: return
        val proposalId = intent.getStringExtra("proposal_id").orEmpty()
        val notificationServerId = intent.getStringExtra("notification_server_id").orEmpty()
        val androidNotificationId = intent.getIntExtra("android_notification_id", 0)
        if (androidNotificationId != 0) {
            NotificationManagerCompat.from(context).cancel(androidNotificationId)
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val token = AuthManager.getFreshIdentityToken(context)
                if (token != null) {
                    val repository = AxonysRepository()
                    when (kind) {
                        "already_done" -> if (proposalId.isNotBlank()) {
                            repository.applyProposalAction(
                                token, proposalId,
                                ProposalActionRequest(action = "already_done")
                            )
                        }
                        "ignore" -> if (proposalId.isNotBlank()) {
                            repository.applyProposalAction(
                                token, proposalId,
                                ProposalActionRequest(action = "ignore")
                            )
                        }
                        "swiped" -> if (notificationServerId.isNotBlank()) {
                            repository.recordNotificationSwipe(token, notificationServerId)
                        }
                    }
                }
            } catch (error: Exception) {
                Log.w("NotificationAction", "Action $kind indisponible: ${error.javaClass.simpleName}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
