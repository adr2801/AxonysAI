package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysRow
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Vague UI — Réglages migrés au système : sections pures, thème sombre,
 *  données factices. Références sous snapshots/, toute dérive échoue en CI. */
class SettingsPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    @Test
    fun ligneBriefingRelieLeChoixHoraireAuClic() {
        val source = File("src/main/java/com/axonys/ai/SettingsScreen.kt")
            .readText()
        val briefingRow = Regex(
            "AxonysRow\\(\\s*title = \\\"Morning Briefing\\\"(?:(?!\\n\\s*\\)).)*?onClick = onPickBriefingTime",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        assert(briefingRow.containsMatchIn(source))
    }

    @Test
    fun actionsDeModeSontExplicites() {
        paparazzi.snapshot(name = "modes_reglages") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                ) {
                    SettingsModeButton(showAdvancedSettings = false, onToggle = {})
                    SettingsModeButton(showAdvancedSettings = true, onToggle = {})
                }
            }
        }
    }

    @Test
    fun reglages_sombre() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xl)
                ) {
                    SettingsCompteSection(
                        googleAccount = null,
                        axonysUserId = null,
                        isWorkspaceCloudConnected = false,
                        isWorkspaceDriveGranted = false,
                        onGoogleSignIn = {}, onGoogleSignOut = {},
                        onWorkspaceConnect = {}, onWorkspaceDisconnect = {},
                        onWorkspaceDriveConnect = {}, onWorkspaceDrivePurge = {}
                    )
                    SettingsAgentSection(
                        agentPanel = {
                            AxonysRow(title = "Scénarios actifs", subtitle = "3 sur 5")
                        },
                        isIslandEnabled = true, onIslandToggle = {},
                        isBriefingEnabled = true, onBriefingToggle = {},
                        taskRemindersEnabled = true,
                        calendarPreparationEnabled = false,
                        isWorkspaceCloudConnected = false,
                        onCloudScenarioToggle = { _, _ -> },
                        onRequestNotifPermission = {},
                        onPickBriefingTime = {},
                        briefingHour = 8, briefingMinute = 0,
                        anticipationBackgroundEnabled = true,
                        onAnticipationBackgroundToggle = {},
                        onRequestNotifAccess = {}
                    )
                    SettingsMemoireSection(
                        onExploreMemory = {}, onExportData = {}, dataExportPending = false
                    )
                    SettingsIntelligenceLocaleSection(
                        isModelInstalled = false,
                        isDownloadingModel = true,
                        modelDownloadProgress = 0.42f,
                        recommendedLocalModelName = "Axonys-3B",
                        canDownloadLocalModel = true,
                        modelDownloadError = null,
                        onDownloadRequest = {}, onDeleteRequest = {}
                    )
                    SettingsApparenceSection(themeMode = ThemeMode.DARK, onThemeChange = {})
                }
            }
        }
    }

    @Test
    fun mcp_admin_section() {
        // Section admin pure : 1 serveur actif avec clé + 1 en pause,
        // outils découverts, données factices (jamais de secret réel).
        paparazzi.snapshot(name = "mcp_admin") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xl)
                ) {
                    SettingsMcpAdminSection(
                        servers = listOf(
                            McpServerItem(
                                id = "srv-1", name = "sentry",
                                base_url = "https://mcp.sentry.dev/mcp",
                                allowed_tools = listOf("issue_lire", "projet_voir"),
                                status = "active", has_auth = true
                            ),
                            McpServerItem(
                                id = "srv-2", name = "context7",
                                base_url = "https://mcp.context7.com/mcp",
                                allowed_tools = listOf("resolve-library-id"),
                                status = "paused", has_auth = false
                            )
                        ),
                        discoveredTools = listOf(
                            McpToolInfo(name = "resolve-library-id", description = "Résout une librairie"),
                            McpToolInfo(name = "query-docs", description = "Lit la documentation")
                        ),
                        discovering = false,
                        error = null,
                        oauthStarting = false,
                        onDiscover = { _, _ -> }, onRegister = { _, _, _ -> },
                        onToggleStatus = { _, _ -> }, onDelete = {},
                        onSetAuth = { _, _ -> }, onClearAuth = {},
                        onOAuthConnect = { _ -> },
                        onRefresh = {}, onClearError = {}
                    )
                }
            }
        }
    }

    @Test
    fun thanos_snap_phases() {        // Scène pure : mains écartées → poussière (succès) / échec honnête.
        paparazzi.snapshot(name = "thanos_phase0") {
            AxonysTheme(dark = true) { ThanosSnapScene(phase = 0, success = true) }
        }
        paparazzi.snapshot(name = "thanos_phase2_succes") {
            AxonysTheme(dark = true) { ThanosSnapScene(phase = 2, success = true) }
        }
        paparazzi.snapshot(name = "thanos_phase2_echec") {
            AxonysTheme(dark = true) { ThanosSnapScene(phase = 2, success = false) }
        }
    }
}
