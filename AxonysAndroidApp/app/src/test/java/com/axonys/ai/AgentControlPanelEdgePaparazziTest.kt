package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysTheme
import org.junit.Rule
import org.junit.Test

/** Rendus des états extrêmes réellement utilisés par le panneau Agent. */
class AgentControlPanelEdgePaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    private val consultativeAutonomy = mapOf(
        AgentAutonomyDomain.TASKS.key to "consultative",
        AgentAutonomyDomain.DAY_PLANNING.key to "consultative"
    )
    private val boundedAutonomy = mapOf(
        AgentAutonomyDomain.TASKS.key to "bounded",
        AgentAutonomyDomain.DAY_PLANNING.key to "bounded"
    )

    private fun render(state: AgentPanelOverviewState, name: String? = null) {
        paparazzi.snapshot(name = name) {
            AxonysTheme(dark = true) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelOverviewContent(
                            state = state,
                            onEnabledChange = {},
                            onAutonomyDomainChange = { _, _ -> }
                        )
                    }
                }
            }
        }
    }

    private fun renderDisclosures(expanded: Boolean) {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelDisclosure("Options de livraison", expanded) {}
                        AgentPanelDisclosure("Retours et mesures", expanded) {}
                        AgentPanelDisclosure("Responsabilités confiées", expanded) {}
                        AgentPanelDisclosure("Attention, mémoire et connecteurs", expanded) {}
                        AgentPanelDisclosure("Personnalité (Soul)", expanded) {}
                        AgentPanelDisclosure("Mode local et activité récente", expanded) {}
                    }
                }
            }
        }
    }

    private fun renderAttentionState(state: AgentAttentionLoadState, name: String) {
        paparazzi.snapshot(name = name) {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelAttentionMemoryContent(
                            attentionState = state,
                            facts = emptyList(),
                            googleConnected = false,
                            mcpServers = emptyList()
                        )
                    }
                }
            }
        }
    }

    @Test
    fun compteDeconnecteEtEtatServeurInconnu() {
        render(AgentPanelOverviewState(
            status = "État serveur non confirmé",
            enabled = false,
            autonomyByDomain = consultativeAutonomy,
            signedIn = false,
            statusMessage = "Connecte ton compte avant de modifier l’agent cloud."
        ))
    }

    @Test
    fun changementsEnAttenteEtModeAutonome() {
        render(AgentPanelOverviewState(
            status = "Modification locale en attente",
            enabled = true,
            autonomyByDomain = boundedAutonomy,
            signedIn = true,
            pending = true
        ))
    }

    @Test
    fun observationShadowSansNotification() {
        render(AgentPanelOverviewState(
            status = "Observation cloud · aucune notification envoyée",
            enabled = true,
            autonomyByDomain = consultativeAutonomy,
            signedIn = true
        ))
    }

    @Test
    fun erreurServeurLongueEtEtatPause() {
        render(AgentPanelOverviewState(
            status = "Serveur en pause globale",
            enabled = false,
            autonomyByDomain = boundedAutonomy,
            signedIn = true,
            statusMessage = "État cloud indisponible après plusieurs tentatives. Réessaie après reconnexion au réseau."
        ))
    }

    @Test
    fun agentActifAvecModeConsultatif() {
        render(AgentPanelOverviewState(
            status = "Actif même lorsque l’app est fermée",
            enabled = true,
            autonomyByDomain = consultativeAutonomy,
            signedIn = true
        ))
    }

    @Test
    fun agentEnPauseAvecServeurPret() {
        render(AgentPanelOverviewState(
            status = "Agent en pause",
            enabled = false,
            autonomyByDomain = consultativeAutonomy,
            signedIn = true
        ))
    }

    @Test
    fun attentionMemoireEtConnecteurs() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelAttentionMemoryContent(
                            attentionState = AgentAttentionLoadState.Available(
                                AttentionSummaryResponse(
                                    period_days = 7,
                                    entries = 6,
                                    attention_cost = 6,
                                    average_score = 0.62,
                                    daily_units = 2,
                                    domains = mapOf(
                                        "commitment_follow_up" to AttentionDecisionCount(count = 4, cost = 4),
                                        "web_digest" to AttentionDecisionCount(count = 2, cost = 2)
                                    ),
                                    feedback = mapOf("useful" to 3, "too_early" to 1)
                                )
                            ),
                            facts = listOf(
                                SituationFactItem(
                                    id = "fact-1", entity_type = "commitment",
                                    title = "Promesse de devis",
                                    content = "Je t'envoie le devis demain.",
                                    source = "user_input", status = "confirmed"
                                )
                            ),
                            googleConnected = true,
                            mcpServers = listOf(McpServerItem(id = "m1", name = "Serveur local", status = "active"))
                        )
                    }
                }
            }
        }
    }

    @Test
    fun autonomieParDomaineEtAutresDomainesConsultatifs() {
        render(AgentPanelOverviewState(
            status = "Actif même lorsque l’app est fermée",
            enabled = true,
            autonomyByDomain = mapOf(
                AgentAutonomyDomain.TASKS.key to "bounded",
                AgentAutonomyDomain.DAY_PLANNING.key to "consultative"
            ),
            signedIn = true
        ))
    }

    @Test
    fun autonomieManuelleParDomaine() {
        render(AgentPanelOverviewState(
            status = "Actif même lorsque l’app est fermée",
            enabled = true,
            autonomyByDomain = mapOf(
                AgentAutonomyDomain.TASKS.key to "manual",
                AgentAutonomyDomain.DAY_PLANNING.key to "consultative"
            ),
            signedIn = true
        ))
    }

    @Test
    fun etatsDeChargementDesMesuresDattention() {
        renderAttentionState(AgentAttentionLoadState.NotLoaded, "attention_non_chargee")
        renderAttentionState(AgentAttentionLoadState.Loading, "attention_en_chargement")
        renderAttentionState(AgentAttentionLoadState.Unavailable, "attention_indisponible")
    }

    @Test
    fun personnaliteSoul() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelSoulContent(
                            soul = SoulProfileItem(tone = "sobre", verbosity = "courte"),
                            signedIn = true,
                            onChange = {}
                        )
                    }
                }
            }
        }
    }

    @Test
    fun personnaliteSoulInstructionsLibres() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelFreeInstructionsSection(
                            soul = SoulProfileItem(
                                tone = "sobre",
                                verbosity = "courte",
                                free_instructions = "Humour sec, jamais de listes sauf demande.",
                                free_instructions_updated_at = "2026-12-14T08:00:00+00:00"
                            ),
                            signedIn = true,
                            conflicts = listOf("tone_sobre_vs_humour"),
                            onChange = {}
                        )
                    }
                }
            }
        }
    }

    @Test
    fun journalRecentCorrelation() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelAttentionMemoryContent(
                            attentionState = AgentAttentionLoadState.Unavailable,
                            facts = emptyList(),
                            googleConnected = true,
                            mcpServers = emptyList(),
                            journalEntries = listOf(
                                AgentJournalItem(
                                    kind = "proposal", ref_id = "p1",
                                    label = "commitment_follow_up", status = "accepted",
                                    at = "2026-12-09T10:00:00Z"
                                ),
                                AgentJournalItem(
                                    kind = "run_event", ref_id = "r1",
                                    label = "completed_verified", status = "completed_verified",
                                    at = "2026-12-09T11:00:00Z"
                                )
                            )
                        )
                    }
                }
            }
        }
    }

    @Test
    fun autonomieParDomaine() {
        paparazzi.snapshot {
            AxonysTheme(dark = true) {
                Surface {
                    Column(
                        modifier = Modifier.padding(AxonysSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)
                    ) {
                        AgentPanelAutonomyContent(
                            levels = mapOf(
                                "email" to 5, "calendar" to 3,
                                "tasks" to 3, "day_planning" to 1
                            ),
                            signedIn = true,
                            onLevelChange = { _, _ -> }
                        )
                    }
                }
            }
        }
    }

    @Test
    fun sectionsReplieesParDefaut() = renderDisclosures(expanded = false)

    @Test
    fun libellesDeSectionsQuandEllesSontOuvertes() = renderDisclosures(expanded = true)

    /** 80 combinaisons d'état + 20 textes hostiles pour le layout et le wrapping. */
    @Test
    fun matriceCentCasLimitesDeterministes() {
        val statuses = listOf(
            "État serveur non confirmé",
            "Réglages chargés, exécution serveur non confirmée",
            "Serveur en pause globale",
            "Observation cloud · aucune notification envoyée",
            "Agent en pause"
        )
        var caseIndex = 0
        for (signedIn in listOf(false, true)) {
            for (enabled in listOf(false, true)) {
                for (autonomy in listOf(false, true)) {
                    for (pending in listOf(false, true)) {
                        for (status in statuses) {
                            render(
                                AgentPanelOverviewState(
                                    status = status,
                                    enabled = enabled,
                                    autonomyByDomain = if (autonomy) boundedAutonomy else consultativeAutonomy,
                                    signedIn = signedIn,
                                    pending = pending,
                                    statusMessage = if (pending) "Synchronisation en attente" else null
                                ),
                                name = "matrix_${caseIndex.toString().padStart(3, '0')}"
                            )
                            caseIndex++
                        }
                    }
                }
            }
        }

        val hostileTexts = listOf(
            "", " ", "\n", "\t", "Échec réseau. Réessaie.",
            "Erreur : <script>alert('x')</script>",
            "État serveur\nDeuxième ligne\nTroisième ligne",
            "État très long : " + "réseau indisponible · ".repeat(90),
            "🚨🔁📡👩🏽‍💻✅❌".repeat(12),
            "e\u0301 a\u0308 o\u0302".repeat(30),
            "العربية: تعذر الاتصال بالخادم، حاول مرة أخرى لاحقًا.",
            "עברית: השרת אינו זמין כרגע",
            "日本語の長い状態メッセージです。".repeat(14),
            "한국어 상태 메시지 · 서버 연결을 확인하세요".repeat(8),
            "URL: https://example.invalid/path?query=a%20b&retry=1",
            "JSON: {\"status\":\"offline\",\"retry\":3}",
            "Combinaison bidi: ABC אבג 123 مرحبا XYZ",
            "Zéro largeur: A\u200BB\u200DC\uFEFFD",
            "Ponctuation !!! ??? … — – / \\ | [] {} () <>",
            "Dernière valeur : " + "x".repeat(2048)
        )
        hostileTexts.forEachIndexed { index, text ->
            render(
                AgentPanelOverviewState(
                    status = if (index % 2 == 0) text else "État serveur non confirmé",
                    enabled = index % 2 == 0,
                    autonomyByDomain = if (index % 3 == 0) boundedAutonomy else consultativeAutonomy,
                    signedIn = index % 4 != 0,
                    pending = index % 5 == 0,
                    statusMessage = if (index % 2 == 0) "Détail : $text" else text
                ),
                name = "matrix_${caseIndex.toString().padStart(3, '0')}"
            )
            caseIndex++
        }
        check(caseIndex == 100) { "La matrice UI doit rendre exactement 100 cas." }
    }
}
