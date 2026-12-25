package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/** Mémoire : fait observé (à vérifier) — couverture ajoutée (audit UI v14). */
class MemoryPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun fait_observe_a_verifier_sombre() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                ) {
                    MemoryFactRow(
                        item = MemoryFact(
                            fact = "Le rapport mensuel part chaque vendredi à Marie Lambert.",
                            source = "gmail",
                            confidence = 0.72,
                            status = "active"
                        ),
                        deleting = false,
                        deleteEnabled = true,
                        onDelete = {},
                        onCorrect = {}
                    )
                }
            }
        }
    }

    @Test
    fun fait_confirme_clair() {
        paparazzi.snapshot {
            AxonysTheme(dark = false) {
                Column(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                ) {
                    MemoryFactRow(
                        item = MemoryFact(
                            fact = "Tu préfères des réponses courtes et directes.",
                            source = "user_input",
                            confidence = 1.0,
                            status = "active"
                        ),
                        deleting = false,
                        deleteEnabled = true,
                        onDelete = {},
                        onCorrect = {}
                    )
                }
            }
        }
    }
}
