package com.axonys.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysBottomNavigation
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/** Barre basse flottante + ligne de passage de suivi : surfaces v10 nouvelles. */
class BottomBarPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun bottom_bar_toutes_selections_clair_sombre() {
        // Les 5 destinations du pager (17/12 : Réglages restauré en accès
        // direct en dernière position), libellés toujours visibles.
        val labels = listOf("aujourdhui", "discussion", "priorites", "decisions", "reglages")
        labels.indices.forEach { selection ->
            paparazzi.snapshot(name = "barre_${labels[selection]}_clair") {
                AxonysTheme(dark = false) {
                    Column(Modifier.padding(AxonysSpacing.lg)) {
                        AxonysBottomNavigation(
                            selectedDestination = selection,
                            onDestinationClick = {},
                            pendingProposalsCount = 2
                        )
                    }
                }
            }
            paparazzi.snapshot(name = "barre_${labels[selection]}_sombre") {
                AxonysTheme(dark = true) {
                    Column(Modifier.padding(AxonysSpacing.lg)) {
                        AxonysBottomNavigation(
                            selectedDestination = selection,
                            onDestinationClick = {},
                            pendingProposalsCount = 2
                        )
                    }
                }
            }
        }
        // Aucune sélection (overlay) : les libellés restent lisibles.
    }

    @Test
    fun follow_run_line_new_and_nothing() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.DARK, systemDark = true) {
                Column(Modifier.padding(AxonysSpacing.lg)) {
                    AxonysCard {
                        Column(Modifier.padding(AxonysSpacing.md)) {
                            FollowRunLine(
                                lastRun = FollowRunItem(
                                    id = "run-1", kind = "monitor", ref_id = "m1",
                                    status = "new", seen_count = 3, new_count = 1,
                                    summary = "1 nouveauté(s) détectée(s).",
                                    // Date future fixe : le libellé relatif reste
                                    // « à l'instant » et le snapshot ne dérive pas.
                                    finished_at = "2040-01-01T10:00:00Z"
                                ),
                                running = false,
                                onRunNow = {},
                                onHistory = {}
                            )
                        }
                    }
                }
            }
        }
    }
}
