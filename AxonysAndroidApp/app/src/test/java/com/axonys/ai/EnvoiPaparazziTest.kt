package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysMenuButton
import com.axonys.ai.ui.components.AxonysPendingCaption
import com.axonys.ai.ui.components.AxonysRadio
import com.axonys.ai.ui.components.AxonysRow
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.AxonysSwitch
import com.axonys.ai.ui.components.AxonysTheme
import com.axonys.ai.ui.components.AxonysTone
import org.junit.Rule
import org.junit.Test

/** Refonte tranche 4 : file d'envoi, cible de saisie, tiroir au système. */
class EnvoiPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun file_et_cible() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                ) {
                    // Tiroir : ligne état + destination avec pastille.
                    SidebarAgentRow(
                        label = "Propositions",
                        countText = "2 à décider",
                        accent = Color(0xFF64B5F6),
                        onClick = {}
                    )
                    SidebarDestinationRow(
                        icon = Icons.Filled.Chat,
                        label = "Discussion",
                        selected = true,
                        badgeCount = 3,
                        accent = Color(0xFF64B5F6),
                        onClick = {}
                    )
                    AxonysPendingCaption(text = "En attente de connexion — toucher pour réessayer")
                    AxonysRow(
                        title = "Morning Briefing",
                        subtitle = "Axonys résume ta journée à 08:00",
                        trailing = { AxonysSwitch(checked = true, onCheckedChange = {}) }
                    )
                    AxonysRow(
                        title = "Mode Sombre",
                        trailing = { AxonysRadio(selected = true, onClick = {}) }
                    )
                    AxonysMenuButton(onClick = {})
                    AxonysStatusChip(text = "Briefing", tone = AxonysTone.Neutral)
                    TaskCard(
                        task = TaskItem(
                            name = "Relire le contrat",
                            score = 82.0,
                            urgency = 9,
                            due_at = "2026-10-12T18:00:00+02:00"
                        ),
                        onDeadlineChange = { _, _ -> },
                        onComplete = {},
                        onDelete = {}
                    )
                }
            }
        }
    }

    @Test
    fun projecteur() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                SpotlightContent(
                    query = "con",
                    onQuery = {},
                    onGo = {},
                    tasks = listOf(
                        TaskItem(name = "Relire le contrat", urgency = 9, status = "pending")
                    ),
                    proposals = listOf(
                        AgentProposalItem(
                            id = "p1",
                            type = "commitment_follow_up",
                            arguments = mapOf("title" to "Confirmer le devis"),
                            status = "awaiting_confirmation"
                        )
                    ),
                    onDismiss = {},
                    onOpenPriorities = {},
                    onOpenChat = {}
                )
            }
        }
    }
}
