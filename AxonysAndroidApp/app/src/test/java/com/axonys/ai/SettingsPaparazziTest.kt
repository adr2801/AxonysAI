package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysRow
import com.axonys.ai.ui.components.AxonysSection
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
        // La ligne Morning Briefing a migré dans le centre de contrôle :
        // le choix d'horaire y est relié à updateBriefingTime.
        val source = File("src/main/java/com/axonys/ai/AgentControlPanel.kt")
            .readText()
        assert(source.contains("\"Morning Briefing\""))
        assert(source.contains("TimePickerDialog(context"))
        assert(source.contains("viewModel.updateBriefingTime(hour, minute)"))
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
                    AxonysSection(title = "Agent") {
                        AxonysCard {
                            AxonysRow(
                                title = "Centre de contrôle",
                                subtitle = "Pilotage complet de l’agent : état, attention, mémoire, Soul et arrêt d’urgence.",
                                onClick = {}
                            )
                        }
                    }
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
                    SettingsApparenceSection(themeMode = ThemeMode.DARK, onOpenIdentityTab = {})
                }
            }
        }
    }

    @Test
    fun byok_section() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                ) {
                    SettingsByokSection(
                        keys = listOf(
                            ProviderKeyItem(
                                id = "k1",
                                provider = "openrouter",
                                key_last4 = "1234",
                                last_tested_at = "2026-12-14T08:00:00+00:00"
                            )
                        ),
                        routing = ByokRouting(
                            preset = "equilibre",
                            functions = mapOf("chat" to "byok", "worker" to "local")
                        ),
                        enabled = true,
                        message = "Clé enregistrée (••••1234)."
                    )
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
    fun pc_distant_section() {
        // PC distant (phase 5) : un PC appairé actif, données factices.
        paparazzi.snapshot(name = "pc_distant") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xl)
                ) {
                    SettingsDevicesSection(
                        devices = listOf(
                            DesktopDevice(
                                id = "dev-1",
                                name = "Axonys Desktop (linux)",
                                platform = "linux",
                                status = "active",
                                last_seen_at = "2026-12-22T12:00:00Z"
                            )
                        ),
                        message = null,
                        orderStatus = "Ordre : Terminé",
                        onLoad = {}, onPair = {}, onRevoke = {},
                        onSendOrder = { _, _, _ -> }, onRefreshOrder = {}
                    )
                }
            }
        }
    }

    @Test
    fun machines_section() {
        // Machines : cloud actif joignable + PC jamais testé, données factices.
        paparazzi.snapshot(name = "machines") {
            AxonysTheme(dark = true) {
                Column(
                    modifier = androidx.compose.ui.Modifier.padding(AxonysSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xl)
                ) {
                    SettingsMachinesSection(
                        profiles = listOf(
                            ServerProfile(
                                ServerProfiles.DEFAULT_ID,
                                "Cloud (par défaut)",
                                "https://cloud.exemple.fr/"
                            ),
                            ServerProfile(
                                "id-pc",
                                "Mon PC",
                                "https://mon-pc.montail.ts.net/"
                            )
                        ),
                        currentServerUrl = "https://cloud.exemple.fr/",
                        probeStates = mapOf(
                            ServerProfiles.DEFAULT_ID to MachineProbeState.Reachable(true)
                        ),
                        switchingId = null,
                        onProbe = {}, onSwitch = { _ -> },
                        onAdd = { _, _ -> }, onRemove = { _ -> }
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
