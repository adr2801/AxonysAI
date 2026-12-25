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
import com.axonys.ai.ui.components.IdentityChoiceCard
import org.junit.Rule
import org.junit.Test

/** Carte de choix d'identité dans le chat (Phase 1) : six prédéfinis, nom, thème assorti. */
class IdentityChoiceCardPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @androidx.compose.runtime.Composable
    private fun cardColumn(dark: Boolean) {
        AxonysTheme(dark = dark) {
            Column(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(16.dp)
            ) {
                IdentityChoiceCard(onChoose = { _, _, _ -> }, onLater = {})
            }
        }
    }

    @Test
    fun carte_identite_sombre() {
        paparazzi.snapshot { cardColumn(dark = true) }
    }

    @Test
    fun carte_identite_clair() {
        paparazzi.snapshot { cardColumn(dark = false) }
    }
}
