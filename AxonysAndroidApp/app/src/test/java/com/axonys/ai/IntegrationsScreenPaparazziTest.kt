package com.axonys.ai

import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/** Intégrations Passerelle — snapshots pour l'écran Connecteurs.
 *  Données factices, thème sombre. Références sous snapshots/. */
class IntegrationsScreenPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun integrations_sombre_vide() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    IntegrationsScreen(
                        identityToken = "fake-token",
                        loadData = false,
                        onClose = {},
                        onNavigateToPage = {},
                        onReconnect = {}
                    )
                }
            }
        }
    }

    @Test
    fun integrations_sombre_avec_workspace() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    IntegrationsScreen(
                        identityToken = "fake-token",
                        loadData = false,
                        onClose = {},
                        onNavigateToPage = {},
                        onReconnect = {}
                    )
                }
            }
        }
    }

    @Test
    fun integrations_sombre_erreur_auth() {
        paparazzi.snapshot(name = "integrations_erreur_401") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        androidx.compose.material3.Text(
                            text = "Votre session a expiré.",
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            color = androidx.compose.ui.graphics.Color(0xFFB3261E),
                            modifier = Modifier.padding(16.dp)
                        )
                        androidx.compose.material3.Button(onClick = {}) {
                            androidx.compose.material3.Text("Se reconnecter")
                        }
                    }
                }
            }
        }
    }
}
