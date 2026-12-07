package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysMenuButton
import com.axonys.ai.ui.components.AxonysRadio
import com.axonys.ai.ui.components.AxonysSegment
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysSwitch
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/** Refonte — Suivis fusionné + composants signature, thème sombre.
 *  Références sous snapshots/, toute dérive échoue en CI. */
class RefontePaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)


    @Test
    fun suivis_fusion() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    SuivisHeader(
                        activeMonitors = 2, activeWatches = 1, loading = false,
                        segment = 0, onSegment = {}, onDismiss = {}
                    )
                    MonitorRow(
                        item = MonitorItem(
                            id = "m1", kind = "gmail", status = "active",
                            spec = MonitorSpec(from_contains = "banque", interval_minutes = 120)
                        ),
                        busy = false, onResume = {}, onPause = {}, onDelete = {}
                    )
                    MonitorRow(
                        item = MonitorItem(
                            id = "m2", kind = "drive", status = "paused",
                            spec = MonitorSpec(name_contains = "facture", interval_minutes = 60)
                        ),
                        busy = true, onResume = {}, onPause = {}, onDelete = {}
                    )
                    WebWatchCard(
                        watch = WebWatch(
                            id = "w1", topic = "IA",
                            urls = listOf("https://example.com/a", "https://example.com/b"),
                            status = "active", hour = 8, minute = 0,
                            next_run_at = "2026-12-01T12:00:00Z"
                        ),
                        busy = false,
                        latestBody = "Comparatif : trois lancements cette semaine.",
                        latestStatus = "awaiting_confirmation",
                        latestProposalId = "proposal-web-1",
                        initialReportOpen = true,
                        onActivate = {}, onPause = {}, onDelete = {},
                        nowMillis = java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli()
                    )
                }
            }
        }
    }

    @Test
    fun composants_signature() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.md)) {
                        AxonysSwitch(checked = true, onCheckedChange = {})
                        AxonysSwitch(checked = false, onCheckedChange = {})
                        AxonysSwitch(checked = false, onCheckedChange = {}, enabled = false)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.md)) {
                        AxonysRadio(selected = true, onClick = {})
                        AxonysRadio(selected = false, onClick = {})
                        AxonysMenuButton(onClick = {})
                    }
                    AxonysSegment(
                        options = listOf("Moniteurs", "Veilles"),
                        selected = 1, onSelect = {}
                    )
                }
            }
        }
    }

    @Test
    fun veilleEnPauseNePresentePasDeProchainPassage() {
        paparazzi.snapshot(name = "veille_en_pause") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    WebWatchCard(
                        watch = WebWatch(
                            id = "w-paused",
                            topic = "Comparatif",
                            urls = listOf("https://example.com"),
                            status = "paused",
                            hour = 8,
                            minute = 0,
                            next_run_at = "2026-12-01T12:00:00Z",
                            last_run_at = "2026-11-30T12:00:00Z"
                        ),
                        busy = false,
                        onActivate = {},
                        onPause = {},
                        onDelete = {},
                        nowMillis = java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli()
                    )
                }
            }
        }
    }

    @Test
    fun nouvelleVeille_afficheUnRythmeSimpleParDefaut() {
        paparazzi.snapshot(name = "nouvelle_veille_rythme_replie") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    WebWatchCreateForm(busy = false, onCancel = {}, onCreate = {})
                }
            }
        }
    }
}
