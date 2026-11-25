package com.axonys.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/**
 * Études de direction visuelle : on ne décrit pas, on montre. Ces écrans
 * sont des brouillons jetables (fichier de test uniquement) — la direction
 * retenue sera appliquée pour de vrai ensuite.
 */
class DirectionsPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun direction_edito() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                ) {
                    Text(
                        "AUJOURD’HUI",
                        style = MaterialTheme.typography.labelMedium,
                        letterSpacing = 3.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Mardi 12 octobre",
                        fontFamily = FontFamily.Serif,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    // Vedette : dégradé marque, titre serif, pastille.
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF4F46E5), Color(0xFF7C3AED))
                                    )
                                )
                                .padding(AxonysSpacing.lg)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Briefing",
                                    style = MaterialTheme.typography.labelMedium,
                                    letterSpacing = 2.sp,
                                    color = Color.White.copy(alpha = 0.8f)
                                )
                                Text(
                                    "3 rendez-vous, 2 décisions.",
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                    // Bento : deux tuiles inégales.
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.weight(1.4f)
                        ) {
                            Column(Modifier.padding(AxonysSpacing.lg)) {
                                Text("2", fontFamily = FontFamily.Serif, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                                Text("à décider", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(Modifier.padding(AxonysSpacing.lg)) {
                                Text("1", fontFamily = FontFamily.Serif, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                                Text("veille", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun direction_fil_couleur() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                val thread = Color(0xFF4ADE80)
                Column(
                    modifier = Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(14.dp)
                                .background(thread, androidx.compose.foundation.shape.CircleShape)
                        )
                        Spacer(Modifier.width(AxonysSpacing.sm))
                        Text(
                            "Projet NSI",
                            fontFamily = FontFamily.Serif,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    // Vedette à bordure dégradé (couleur du fil).
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(
                            1.5.dp,
                            Brush.linearGradient(listOf(thread, thread.copy(alpha = 0.2f)))
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.padding(AxonysSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("À décider", style = MaterialTheme.typography.labelMedium, letterSpacing = 2.sp, color = thread)
                            Text(
                                "Préparer la réunion de lundi",
                                fontFamily = FontFamily.Serif,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text("Expire ce soir.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // Capsule teintée du fil.
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = thread.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Écrire dans Projet NSI…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = thread,
                            modifier = Modifier.padding(horizontal = AxonysSpacing.lg, vertical = AxonysSpacing.md)
                        )
                    }
                }
            }
        }
    }

    @Test
    fun direction_tuiles() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    Tile(
                        icon = {
                            Icon(Icons.Filled.Chat, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                        },
                        label = "Discussion",
                        sub = "Projet NSI · à l’instant"
                    )
                    Tile(
                        icon = {
                            Icon(Icons.Filled.Notifications, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                        },
                        label = "2 décisions",
                        sub = "Briefing + relance banque"
                    )
                    Tile(
                        icon = {
                            Icon(Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                        },
                        label = "Focus",
                        sub = "Relire le contrat · 25 min"
                    )
                    Tile(
                        icon = {
                            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                        },
                        label = "1 veille",
                        sub = "IA · passage 08:00"
                    )
                }
            }
        }
    }
}

@Composable
private fun Tile(icon: @Composable () -> Unit, label: String, sub: String) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(AxonysSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) { icon() }
            }
            Spacer(Modifier.width(AxonysSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
