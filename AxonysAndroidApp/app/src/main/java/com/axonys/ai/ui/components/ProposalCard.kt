package com.axonys.ai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight

/**
 * Carte de proposition UNIQUE : même rendu dans le fil du chat et dans l'écran
 * Décisions. Affiche un titre court, un texte rédigé (par l'IA pour les
 * propositions du chat, dérivé sinon), la raison « pourquoi maintenant »,
 * le statut et les gestes.
 *
 * Le texte vient d'abord de `text` (arguments["proposal_text"]) ; à défaut on
 * retombe sur un résumé déterministe. Le titre est toujours fourni par
 * l'appelant (proposalDisplayTitle).
 *
 * `footer` sert aux compléments propres au chat (rapport de veille, formulaire
 * calendrier, feedback/annulation) sans dupliquer le style de la carte.
 */
@Composable
fun ProposalCard(
    title: String,
    text: String?,
    reason: String?,
    status: String?,
    pending: Boolean,
    confirmable: Boolean,
    isAxon: Boolean,
    confirmEnabled: Boolean,
    confirming: Boolean,
    onConfirm: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    resultSummary: String? = null,
    blockedReason: String? = null,
    resultTaskId: String? = null,
    onOpenPriorities: ((String) -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    AxonysCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(AxonysSpacing.sm))
            status?.takeIf { it.isNotBlank() }?.let { chip ->
                AxonysStatusChip(
                    text = proposalStatusLabel(chip),
                    tone = proposalStatusTone(chip),
                )
            }
        }

        val body = text?.takeIf { it.isNotBlank() }
        if (body != null) {
            Spacer(Modifier.height(AxonysSpacing.sm))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        val why = reason?.takeIf { it.isNotBlank() }
        if (why != null) {
            Spacer(Modifier.height(AxonysSpacing.xs))
            Text(
                text = "Pourquoi maintenant : $why",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (pending) {
            Spacer(Modifier.height(AxonysSpacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                if (confirmable) {
                    Button(
                        onClick = onConfirm,
                        enabled = confirmEnabled && !confirming,
                        contentPadding = PaddingValues(
                            horizontal = AxonysSpacing.md,
                            vertical = AxonysSpacing.xs,
                        ),
                    ) {
                        Text(if (confirming) "Confirmation…" else if (isAxon) "Voir les détails" else "Confirmer")
                    }
                }
                OutlinedButton(
                    onClick = onSnooze,
                    enabled = !confirming,
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.md,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Plus tard (1 h)")
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !confirming,
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.sm,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Ignorer")
                }
            }
            val blocked = blockedReason?.takeIf { it.isNotBlank() }
            if (blocked != null) {
                Spacer(Modifier.height(AxonysSpacing.xs))
                Text(
                    text = blocked,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else {
            val done = resultSummary?.takeIf { it.isNotBlank() }
            if (done != null) {
                Spacer(Modifier.height(AxonysSpacing.xs))
                Text(
                    text = done,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val taskId = resultTaskId?.takeIf { it.isNotBlank() }
        if (taskId != null && onOpenPriorities != null) {
            TextButton(onClick = { onOpenPriorities(taskId) }) {
                Text("Voir dans Priorités")
            }
        }

        if (footer != null) {
            Spacer(Modifier.height(AxonysSpacing.xs))
            footer()
        }
    }
}