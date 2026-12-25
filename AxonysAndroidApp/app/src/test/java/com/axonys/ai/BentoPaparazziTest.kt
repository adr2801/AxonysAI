package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import com.axonys.ai.ui.components.AxonysTone
import org.junit.Rule
import org.junit.Test

/** Bento Bonjour + thèmes bleu/violet : données factices, sombre et bleu. */
class BentoPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    private fun bento(
        calendarState: LocalCalendarReadState = LocalCalendarReadState.READY,
        event: LocalCalendarEvent? = LocalCalendarEvent(
            id = "sample-event",
            title = "Point équipe",
            start = java.time.Instant.parse("2040-05-04T13:00:00Z").toEpochMilli(),
            end = java.time.Instant.parse("2040-05-04T13:30:00Z").toEpochMilli()
        )
    ) = @Composable {
        BonjourBento(
            briefingText = "3 rendez-vous ce matin, dont un à 9h avec la banque. Rien d'urgent hier soir.",
            urgentTasks = listOf(
                TaskItem(name = "Relire le contrat", score = 82.0, urgency = 9, status = "pending")
            ),
            awaitingProposals = 2,
            activeFollowUps = 1,
            activeWatches = 1,
            upcomingEvent = event,
            calendarReadState = calendarState,
            onOpenBriefing = {},
            onOpenPriorities = { _ -> },
            onOpenDecisions = {},
            onOpenFollowUps = {},
            onOpenSuivis = {}
        )
    }

    @Test
    fun bento_sombre() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.DARK, systemDark = true) {
                Column(Modifier.padding(AxonysSpacing.lg)) { bento()() }
            }
        }
    }

    @Test
    fun bento_bleu() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.BLUE, systemDark = true) {
                Column(Modifier.padding(AxonysSpacing.lg)) { bento()() }
            }
        }
    }

    @Test
    fun bento_agenda_indisponible() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.DARK, systemDark = true) {
                Column(Modifier.padding(AxonysSpacing.lg)) {
                    bento(
                        calendarState = LocalCalendarReadState.UNAVAILABLE,
                        event = null
                    )()
                }
            }
        }
    }

    @Test
    fun theme_violet_apercu() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.VIOLET, systemDark = true) {
                Column(
                    Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    SettingsApparenceSection(themeMode = ThemeMode.VIOLET, onOpenIdentityTab = {})
                }
            }
        }
    }


    @Composable
    private fun galerie(modes: List<ThemeMode>) {
        AxonysTheme(theme = ThemeMode.DARK, systemDark = true) {
            Column(
                Modifier.padding(AxonysSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
            ) {
                modes.forEach { mode ->
                    AxonysTheme(theme = mode, systemDark = true) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            shape = RoundedCornerShape(AxonysSpacing.md),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                Modifier.padding(AxonysSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                                ) {
                                    Box(
                                        modifier = Modifier.size(AxonysSpacing.md)
                                            .background(
                                                MaterialTheme.colorScheme.primary,
                                                CircleShape
                                            )
                                    )
                                    Text(
                                        mode.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                BentoTile(
                                    number = "2",
                                    label = "décisions",
                                    tone = AxonysTone.Warning,
                                    onClick = {},
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun galerie_themes_sombres() {
        paparazzi.snapshot {
            galerie(listOf(ThemeMode.SYSTEM, ThemeMode.DARK, ThemeMode.BLUE, ThemeMode.VIOLET))
        }
    }

    @Test
    fun galerie_themes_couleur() {
        paparazzi.snapshot {
            galerie(listOf(ThemeMode.LIGHT, ThemeMode.GREEN, ThemeMode.TURQUOISE, ThemeMode.ROSE))
        }
    }
}
