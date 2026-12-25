package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysAvatar
import com.axonys.ai.ui.components.AxonysTheme
import com.axonys.ai.ui.components.ChoiceAvatar
import com.axonys.ai.ui.components.AvatarPresenceState
import org.junit.Rule
import org.junit.Test

/** Avatars prédéfinis du plan ambitieux : 6 personnages, états de présence. */
class AvatarPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @androidx.compose.runtime.Composable
    private fun presetsRow(dark: Boolean, presence: AvatarPresenceState) {
        AxonysTheme(dark = dark) {
            Column(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(16.dp)
            ) {
                listOf("nova", "bibo", "zephyr", "miette", "felix", "brume")
                    .chunked(3).forEach { rowPresets ->
                        Row {
                            rowPresets.forEach { preset ->
                                AxonysAvatar(
                                    identity = IdentityProfileItem(avatar_preset = preset),
                                    presence = presence,
                                    size = 72.dp
                                )
                                Spacer(Modifier.padding(horizontal = 6.dp))
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
            }
        }
    }

    @Test
    fun avatars_predfinis_repos_sombre() {
        paparazzi.snapshot { presetsRow(dark = true, presence = AvatarPresenceState.IDLE) }
    }

    @Test
    fun avatars_predfinis_repos_clair() {
        paparazzi.snapshot { presetsRow(dark = false, presence = AvatarPresenceState.IDLE) }
    }

    @Test
    fun avatar_reflexion_sombre() {
        paparazzi.snapshot { presetsRow(dark = true, presence = AvatarPresenceState.THINKING) }
    }

    @Test
    fun choix_avatars_animes_cercle() {
        // Avatars proposés au choix : même cercle que l'en-tête, états vivants.
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                ) {
                    listOf("nova", "bibo", "zephyr", "miette", "felix", "brume")
                        .chunked(3).forEach { rowPresets ->
                            Row {
                                rowPresets.forEach { preset ->
                                    ChoiceAvatar(
                                        preset = preset,
                                        selected = preset == "nova",
                                        size = 72.dp
                                    )
                                    Spacer(Modifier.padding(horizontal = 6.dp))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                }
            }
        }
    }
}
