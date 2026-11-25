package com.axonys.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysDivider
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/** Pilote vague UI : fige SidebarAgentRow et tiroirComplet sous Paparazzi. */
class SidebarAgentRowPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun ligneAgent() {
        paparazzi.snapshot {
            MaterialTheme {
                SidebarAgentRow(
                    label = "Responsabilités",
                    countText = "3 en cours",
                    accent = Color(0xFF2E7D32),
                    onClick = {},
                )
            }
        }
    }

    @Test
    fun tiroirComplet() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface(
                    modifier = Modifier.width(280.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(8.dp),
                                shape = RoundedCornerShape(4.dp),
                                color = Color(0xFF10B981)
                            ) {}
                            Text(
                                "AXONYS",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        AxonysDivider(modifier = Modifier.padding(vertical = 10.dp))
                        SidebarDestinationRow(
                            icon = Icons.AutoMirrored.Filled.Chat,
                            label = "Assistant",
                            selected = true,
                            badgeCount = 2,
                            accent = Color.White,
                            onClick = {}
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.CheckCircle,
                            label = "Priorités",
                            selected = false,
                            badgeCount = 0,
                            accent = Color.White,
                            onClick = {}
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Search,
                            label = "Suivis",
                            selected = false,
                            badgeCount = 3,
                            accent = Color.White,
                            onClick = {}
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Settings,
                            label = "Réglages",
                            selected = false,
                            badgeCount = 0,
                            accent = Color.White,
                            onClick = {}
                        )
                    }
                }
            }
        }
    }
}
