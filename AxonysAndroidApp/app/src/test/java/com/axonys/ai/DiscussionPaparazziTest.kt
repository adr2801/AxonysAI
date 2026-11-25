package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysMessageList
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import com.axonys.ai.ui.components.AxonysThinkingIndicator
import org.junit.Rule
import org.junit.Test

/** Discussion : décisions inline, brouillon ancré, indicateur unique, sombre. */
class DiscussionPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    private fun fakeProposal() = AxonysChatMessage(
        isAgentProposal = true,
        agentProposalId = "prop-1",
        agentProposalType = "task_breakdown",
        agentProposalStatus = "awaiting_confirmation",
        agentProposalArguments = mapOf("task_title" to "Préparer la réunion de lundi"),
        agentProposalExpiresAt = "2026-10-12T18:00:00+02:00"
    )

    @Test
    fun brouillon_ancre() {
        // F4c : brouillon Gmail ancré (mêmes gestes que la boîte supprimée).
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    com.axonys.ai.ui.components.DraftCard(
                        draft = WorkspaceDraftItem(
                            id = "d1",
                            draft_type = "gmail_reply",
                            source_id = "prop-1",
                            recipient = "banque@exemple.fr",
                            subject = "Re: Rendez-vous lundi",
                            body = "Bonjour, je confirme notre rendez-vous de lundi 9h.",
                            status = "prepared"
                        ),
                        expanded = true,
                        busy = false,
                        onToggle = {},
                        onCopy = {},
                        onConfirm = {},
                        onDiscard = {},
                        onPushGmail = {},
                        onSendGmail = {}
                    )
                }
            }
        }
    }

    @Test
    fun chargement_unique() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                ) {
                    AxonysThinkingIndicator(status = null, color = Color(0xFF64B5F6))
                    AxonysThinkingIndicator(
                        status = "Brouillon Gmail en cours…",
                        color = Color(0xFF64B5F6)
                    )
                    AxonysThinkingIndicator(status = "Chargement du modèle…", color = Color(0xFF64B5F6))
                }
            }
        }
    }

    @Test
    fun decision_inline_dans_le_fil() {
        // F4c : en-attente ET traitée en cartes complètes dans le fil (boîte
        // supprimée) ; brouillon ancré sous sa proposition via source_id.
        val messages = listOf(
            AxonysChatMessage(text = "Prépare ma réunion de lundi", isUser = true),
            fakeProposal(),
            AxonysChatMessage(
                isAgentProposal = true,
                agentProposalId = "prop-2",
                agentProposalType = "commitment_follow_up",
                agentProposalStatus = "completed",
                agentProposalArguments = mapOf("title" to "Relire le contrat"),
                agentProposalResultSummary = "Clôturé hier."
            )
        )
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                AxonysMessageList(
                    messages = messages,
                    listState = rememberLazyListState(),
                    threadColor = Color(0xFF64B5F6),
                    isLoading = false,
                    isModelLoading = false,
                    isModelLaunching = false,
                    isOptimizing = false,
                    isToolRunning = false,
                    isListening = false,
                    isSpeaking = false,
                    runningToolName = null,
                    sentimentColor = Color.Transparent,
                    onDeleteMessage = {},
                    onPrepareProposal = {},
                    onConfirmProposal = {},
                    onDismissProposal = {},
                    onSnoozeProposal = { _, _ -> },
                    onFeedbackProposal = { _, _ -> },
                    proposalFeedbackPending = null,
                    proposalFeedbackRecorded = emptySet(),
                    onTypewriterComplete = {}
                )
            }
        }
    }
}
