package com.axonys.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Objet de la connexion Google qui va suivre : identite seule ou acces Workspace.
 *
 * L'ecran est affiche AVANT le flow OAuth pour expliquer ce que Google va montrer,
 * y compris l'avertissement « application non verifiee » lorsque le projet Google
 * n'a pas encore ete valide par Google. Aucun contournement : l'utilisateur peut
 * annuler, et l'ecran Google garde son role de consentement.
 */
enum class OAuthNoticePurpose {
    /** Identite seule : e-mail + nom, aucun acces aux mails/agenda/Drive. */
    IDENTITY,

    /** Acces Workspace : lecture Gmail/Agenda/Drive + actions explicites. */
    WORKSPACE,
}

/**
 * Pop-up de preparation au consentement Google.
 *
 * @param purpose nature de l'acces demande (adapte le texte et les donnees listees).
 * @param onDismiss l'utilisateur annule : aucun flow OAuth n'est lance.
 * @param onContinue l'utilisateur confirme : l'appelant lance le flow OAuth.
 */
@Composable
fun OAuthNoticeDialog(
    purpose: OAuthNoticePurpose,
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) {
    val workspace = purpose == OAuthNoticePurpose.WORKSPACE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Avant de vous connecter à Google",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = if (workspace) {
                        "Google va ouvrir son écran d'autorisation. Il peut afficher " +
                            "l'avertissement « Google n'a pas vérifié cette application »."
                    } else {
                        "Google va ouvrir son écran d'autorisation pour confirmer " +
                            "votre adresse e-mail et votre nom."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Pourquoi ? Axonys est une application indépendante à diffusion " +
                        "limitée. Son projet Google n'a pas encore été vérifié par Google : " +
                        "un éventuel avertissement décrit ce statut, pas un problème de " +
                        "sécurité de vos données.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (workspace) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Si l'avertissement apparaît, touchez « Paramètres avancés », " +
                            "puis « Continuer » (ou « Aller à Axonys »).",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Accès demandé : lecture de vos e-mails (Gmail), de votre " +
                            "agenda et de votre Drive. Un brouillon ou un événement n'est créé " +
                            "que lorsque vous le demandez explicitement.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Accès demandé : votre adresse e-mail et votre nom. " +
                            "Aucun accès à vos e-mails, votre agenda ou votre Drive.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Vos données ne sont ni vendues ni utilisées pour la publicité. " +
                        "Vous pouvez révoquer cet accès à tout moment depuis votre compte Google " +
                        "(Sécurité → Applications tierces).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Une fois que vous aurez continué, cet écran ne s'affichera plus.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onContinue) {
                Text("Continuer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        },
    )
}
