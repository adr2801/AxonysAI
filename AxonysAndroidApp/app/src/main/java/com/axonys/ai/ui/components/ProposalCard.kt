package com.axonys.ai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.axonys.ai.TaskDeadlineCodec

// TODO: TalkBack/sémantique — Discussion → décision → undo
// L'API `Modifier.semantics` (role = Role.Button, onClickLabel = ...) est instable
// sur Compose 1.12.0-alpha03 (BOM 2026.03.01) : le lambda `onClick` dans le bloc
// `semantics` ne compile pas (`Unresolved reference: onClick` / `role`).
// À réactiver lors de la prochaine mise à jour Compose stable (ex. 1.7+).
// Exemple attendu :
//   modifier = modifier
//       .fillMaxWidth()
//       .semantics(mergePolicy = MergePolicy.Add) {
//           role = Role.Button
//           onClick(label = "Ouvrir le détail de la proposition $title") { true }
//       }
import com.axonys.ai.agentFeedbackCounterLabel
import com.axonys.ai.formatRelativeTimestamp
import com.axonys.ai.proposalAttentionScoreLabel
import com.axonys.ai.triageFilterBadge
import java.time.Instant

/**
 * Carte de proposition UNIQUE : même rendu dans le fil du chat et dans l'écran
 * Décisions. Affiche un titre court, un texte rédigé (par l'IA pour les
 * propositions du chat, dérivé sinon), la raison « pourquoi maintenant »,
 * la provenance, l'échéance, le statut et les gestes.
 *
 * Le texte vient d'abord de `text` (arguments["proposal_text"]) ; à défaut on
 * retombe sur un résumé déterministe. Le titre est toujours fourni par
 * l'appelant (proposalDisplayTitle).
 *
 * `footer` sert aux compléments propres au chat (rapport de veille, formulaire
 * calendrier) sans dupliquer le style de la carte. Le feedback et l'annulation
 * sont portés par la carte elle-même pour être identiques partout.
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
    onAlreadyDone: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    resultSummary: String? = null,
    blockedReason: String? = null,
    resultTaskId: String? = null,
    onOpenPriorities: ((String) -> Unit)? = null,
    source: String? = null,
    createdAt: String? = null,
    expiresAt: String? = null,
    reversible: Boolean? = null,
    triageNote: String? = null,
    preparedPlan: List<String> = emptyList(),
    preparedDraft: String? = null,
    preparedScript: String? = null,
    preparedBilan: String? = null,
    preparedOutput: String? = null,
    feedbackRecorded: Boolean = false,
    feedbackPending: Boolean = false,
    onFeedback: ((String) -> Unit)? = null,
    // Phase 4 : rendre muet ce type de proposition (confirmation explicite).
    onMuteType: (() -> Unit)? = null,
    onUndo: (() -> Unit)? = null,
    confirmLabel: String? = null,
    prepareLabel: String? = null,
    onPrepare: (() -> Unit)? = null,
    preparing: Boolean = false,
    onRegenerate: (() -> Unit)? = null,
    regenerating: Boolean = false,
    // Arguments complets de la proposition : requis pour le badge de triage
    // (local_triage_decision/rejected) et le score local.
    arguments: Map<String, Any?> = emptyMap(),
    duplicateCount: Int? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    // Après décision, la grille reste accessible mais repliée : l'historique
    // ne doit pas être envahi de six boutons, et le retour reste possible.
    var feedbackExpanded by remember { mutableStateOf(false) }
    var showMuteConfirm by remember { mutableStateOf(false) }
    // Expiration par date (audit UI v14) : une carte encore marquée en attente
    // mais dont l'échéance est passée (cache non resynchronisé) ne doit plus
    // présenter de bouton actif trompeur.
    val expiredByDate = remember(expiresAt, pending) {
        pending && expiresAt?.let { raw ->
            runCatching { Instant.parse(raw) }.getOrNull()?.let { !it.isAfter(Instant.now()) }
        } ?: false
    }
    val effectivePending = pending && !expiredByDate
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

        // Badge « masquée par le triage » visible dès l'en-tête dans Décisions.
        // On le calcule à partir des arguments passés par l'appelant (le texte
        // est déjà disponible dans le modèle). Si l'appelant n'a pas les
        // arguments (ex. legacy), le badge ne s'affiche pas.
        arguments?.let { args ->
            triageFilterBadge(args)?.let { badge ->
                Spacer(Modifier.height(AxonysSpacing.xs))
                AxonysStatusChip(
                    text = badge,
                    tone = AxonysTone.Warning,
                )
            }
        }

        // Même idée déjà proposée plusieurs fois : le dire au lieu de
        // présenter chaque doublon comme une nouveauté.
        duplicateCount?.takeIf { it > 1 }?.let { count ->
            Spacer(Modifier.height(AxonysSpacing.xs))
            AxonysStatusChip(
                text = "Proposée $count fois",
                tone = AxonysTone.Warning,
            )
        }

        val provenance = buildList {
            source?.takeIf { it.isNotBlank() }?.let { add("Via $it") }
            createdAt?.let { formatRelativeTimestamp(it) }?.let { add(it) }
        }
        if (provenance.isNotEmpty()) {
            Spacer(Modifier.height(AxonysSpacing.xs))
            Text(
                text = provenance.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        proposalAttentionScoreLabel(arguments)?.let { scoreLabel ->
            Spacer(Modifier.height(AxonysSpacing.xs))
            Text(
                text = scoreLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (pending && !expiresAt.isNullOrBlank()) {
            Spacer(Modifier.height(AxonysSpacing.xs))
            Text(
                // Expiration relative honnête (audit v10) : « dans 2 h » plutôt
                // qu'une date absolue illisible dans la carte.
                text = TaskDeadlineCodec.expiryLabel(expiresAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

        triageNote?.takeIf { it.isNotBlank() }?.let { note ->
            Spacer(Modifier.height(AxonysSpacing.xs))
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        ProposalPreparedContent(
            plan = preparedPlan,
            draft = preparedDraft,
            script = preparedScript,
            bilan = preparedBilan,
            output = preparedOutput,
        )
        if (effectivePending && preparedPlan.isNotEmpty() && onRegenerate != null) {
            TextButton(
                onClick = onRegenerate,
                enabled = !regenerating && !confirming,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = AxonysSpacing.sm),
            ) {
                Text(if (regenerating) "Préparation…" else "Refaire le plan")
            }
        }

        if (effectivePending) {
            Spacer(Modifier.height(AxonysSpacing.md))
            val prepare = prepareLabel?.takeIf { it.isNotBlank() }?.let { label ->
                onPrepare?.let { action -> label to action }
            }
            when {
                prepare != null -> {
                    Button(
                        onClick = prepare.second,
                        enabled = !preparing && !confirming,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(
                            horizontal = AxonysSpacing.md,
                            vertical = AxonysSpacing.xs,
                        ),
                    ) {
                        Text(if (preparing) "Préparation…" else prepare.first)
                    }
                    Spacer(Modifier.height(AxonysSpacing.sm))
                }
                confirmable -> {
                    Button(
                        onClick = onConfirm,
                        enabled = confirmEnabled && !confirming,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(
                            horizontal = AxonysSpacing.md,
                            vertical = AxonysSpacing.xs,
                        ),
                    ) {
                        Text(
                            text = when {
                                confirming -> "Confirmation…"
                                !confirmLabel.isNullOrBlank() -> confirmLabel
                                isAxon -> "Remplir pour confirmer"
                                else -> "Confirmer"
                            }
                        )
                    }
                    Spacer(Modifier.height(AxonysSpacing.sm))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm),
            ) {
                OutlinedButton(
                    onClick = onSnooze,
                    enabled = !confirming,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.sm,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Reporter 1 h")
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !confirming,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.sm,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Ignorer")
                }
            }
            if (onAlreadyDone != null) {
                Spacer(Modifier.height(AxonysSpacing.sm))
                OutlinedButton(
                    onClick = onAlreadyDone,
                    enabled = !confirming,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.sm,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Déjà fait")
                }
            }
            if (onEdit != null) {
                Spacer(Modifier.height(AxonysSpacing.sm))
                OutlinedButton(
                    onClick = onEdit,
                    enabled = !confirming,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.sm,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Modifier")
                }
            }
            if (onMuteType != null) {
                Spacer(Modifier.height(AxonysSpacing.sm))
                TextButton(
                    onClick = { showMuteConfirm = true },
                    enabled = !confirming,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(
                        horizontal = AxonysSpacing.sm,
                        vertical = AxonysSpacing.xs,
                    ),
                ) {
                    Text("Ne plus proposer ce type")
                }
            }
            if (showMuteConfirm && onMuteType != null) {
                AlertDialog(
                    onDismissRequest = { showMuteConfirm = false },
                    title = { Text("Ne plus proposer ce type ?") },
                    text = {
                        Text(
                            "Axonys ne te proposera plus ce type de proposition. " +
                                "Tu pourras réactiver depuis les Réglages, section Agent."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showMuteConfirm = false
                                onMuteType.invoke()
                            }
                        ) { Text("Rendre muet") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMuteConfirm = false }) { Text("Annuler") }
                    }
                )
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
            // Feedback après action uniquement (audit v10 P1) : sept options
            // avant la décision occupaient la moitié de la carte. En attente,
            // la carte reste centrée sur confirmer/modifier/reporter/refuser.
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
            if (reversible == true && status != null &&
                status in setOf("completed", "executed", "accepted")) {
                Spacer(Modifier.height(AxonysSpacing.xs))
                Text(
                    text = "Action réversible.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (reversible == false && status != null &&
                status in setOf("completed", "executed", "accepted")) {
                Spacer(Modifier.height(AxonysSpacing.xs))
                Text(
                    text = "Action non réversible.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            onUndo?.let { undo ->
                TextButton(
                    onClick = undo,
                    enabled = !confirming,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = AxonysSpacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(AxonysSpacing.xs))
                    Text("Annuler l'action")
                }
            }
            if (onFeedback != null) {
                if (feedbackRecorded || feedbackExpanded) {
                    ProposalFeedbackGrid(
                        recorded = feedbackRecorded,
                        pending = feedbackPending,
                        onFeedback = onFeedback,
                    )
                } else {
                    TextButton(
                        onClick = { feedbackExpanded = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = AxonysSpacing.sm),
                    ) {
                        Text("Donner un retour")
                    }
                }
            }
        }

        val taskId = resultTaskId?.takeIf { it.isNotBlank() }
        if (taskId != null && onOpenPriorities != null) {
            TextButton(
                onClick = { onOpenPriorities(taskId) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Voir dans Priorités")
            }
        }

        if (footer != null) {
            Spacer(Modifier.height(AxonysSpacing.xs))
            footer()
        }
    }
}

/**
 * Plan préparé et brouillon relu : le même contenu dans le fil et dans
 * Décisions. Aucun envoi n'est déclenché par cet affichage.
 */
@Composable
internal fun ProposalPreparedContent(
    plan: List<String>,
    draft: String?,
    script: String? = null,
    bilan: String? = null,
    output: String? = null,
) {
    val steps = plan.filter { it.isNotBlank() }
    if (steps.isNotEmpty()) {
        Spacer(Modifier.height(AxonysSpacing.sm))
        HorizontalDivider()
        Spacer(Modifier.height(AxonysSpacing.xs))
        Text(
            text = "Plan préparé",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        steps.forEachIndexed { index, step ->
            Text(
                text = "${index + 1}. $step",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    val body = draft?.takeIf { it.isNotBlank() }
    if (body != null) {
        Spacer(Modifier.height(AxonysSpacing.sm))
        HorizontalDivider()
        Spacer(Modifier.height(AxonysSpacing.xs))
        Text(
            text = "Brouillon (non envoyé)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    // Plan terminal (contrôle v13) : le script exact qui sera exécuté,
    // relu avant confirmation — jamais un aperçu différent de l'exécution.
    val scriptBody = script?.takeIf { it.isNotBlank() }
    if (scriptBody != null) {
        Spacer(Modifier.height(AxonysSpacing.sm))
        HorizontalDivider()
        Spacer(Modifier.height(AxonysSpacing.xs))
        Text(
            text = "Script du plan (relu avant exécution)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = scriptBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    // Sorties relues du terminal terminé (contrôle v14) : visibles sur la
    // carte décidée, à côté du verdict déjà porté par le résumé.
    val outputBody = output?.takeIf { it.isNotBlank() }
    if (outputBody != null) {
        Spacer(Modifier.height(AxonysSpacing.sm))
        HorizontalDivider()
        Spacer(Modifier.height(AxonysSpacing.xs))
        Text(
            text = "Sorties du terminal",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = outputBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    // Bilan IA complet d'un suivi (contrôle v13), distinct des extraits bruts.
    val bilanBody = bilan?.takeIf { it.isNotBlank() }
    if (bilanBody != null) {
        Spacer(Modifier.height(AxonysSpacing.sm))
        HorizontalDivider()
        Spacer(Modifier.height(AxonysSpacing.xs))
        Text(
            text = "Bilan IA",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = bilanBody,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Grille uniforme des 6 retours, identique dans le fil et dans Décisions. */
@Composable
internal fun ProposalFeedbackGrid(
    recorded: Boolean,
    pending: Boolean,
    onFeedback: ((String) -> Unit)?,
) {
    if (onFeedback == null) return
    Spacer(Modifier.height(AxonysSpacing.sm))
    if (recorded) {
        Text(
            text = "Merci, ton retour aidera à mieux classer les prochaines propositions.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Text(
        text = "Cette suggestion est-elle pertinente ?",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
    listOf("useful", "too_early", "irrelevant", "already_done", "wrong_source", "wrong_urgency", "not_actionable")
        .chunked(2)
        .forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs),
            ) {
                row.forEach { key ->
                    TextButton(
                        onClick = { onFeedback(key) },
                        enabled = !pending,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = AxonysSpacing.xs, vertical = 0.dp),
                    ) {
                        Text(
                            text = agentFeedbackCounterLabel(key),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
}
/** Édition préremplie du brouillon d'une proposition e-mail (action `edit` typée). */
@Composable
fun EmailDraftEditDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draftText by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier le brouillon") },
        text = {
            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it.take(1500) },
                label = { Text("Message") },
                minLines = 4,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draftText.trim()) },
                enabled = draftText.trim().length >= 20
            ) { Text("Enregistrer") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}
