package com.axonys.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/**
 * Vue projet « où en est… ? » : vérifie que le rendu montre bien le contenu
 * lié par source (et pas seulement le compte) + l'état vide avec lacunes.
 */
class ProjectStatusPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    private fun rempli() = ProjectStatusResponse(
        query = "lancement produit",
        tasks = listOf(
            mapOf("id" to "t1", "name" to "Préparer la fiche presse",
                "urgency" to 8.0, "due_at" to "2026-10-20T09:00:00Z")
        ),
        facts = listOf(
            mapOf("id" to "f1", "title" to "Budget campagne",
                "content" to "Budget validé à 12 000 € pour la campagne d'automne.",
                "source" to "note")
        ),
        calendar = listOf(
            mapOf("summary" to "Comité lancement", "start" to "2026-10-21T14:00:00Z")
        ),
        gmail = listOf(
            mapOf("id" to "m1", "subject" to "Re: Prototype v2", "from" to "lea@studio.fr",
                "date" to "2026-10-15", "snippet" to "Le prototype est prêt pour vendredi.")
        ),
        drive = listOf(
            mapOf("id" to "d1", "name" to "Keynote lancement.pdf",
                "mime_type" to "application/pdf", "link" to "https://drive/d1")
        ),
        gaps = listOf("gmail non connecté")
    )

    @Test
    fun resultats_remplis_sombre() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.DARK, systemDark = true) {
                Surface {
                    Column(Modifier.padding(AxonysSpacing.lg)) {
                        ProjectStatusResults(rempli())
                    }
                }
            }
        }
    }

    @Test
    fun resultats_vides_avec_lacune() {
        paparazzi.snapshot {
            AxonysTheme(theme = ThemeMode.DARK, systemDark = true) {
                Surface {
                    Column(Modifier.padding(AxonysSpacing.lg)) {
                        ProjectStatusResults(ProjectStatusResponse(
                            query = "sujet inconnu",
                            gaps = listOf("gmail non connecté")
                        ))
                    }
                }
            }
        }
    }
}
