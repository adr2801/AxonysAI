package com.axonys.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import android.util.Log
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import com.google.gson.Gson
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class AxonysRepository() {

    private val gson = Gson()
    private val apiService get() = AxonysApiClient.apiService

    suspend fun registerAgentPushToken(identityToken: String, pushToken: String) = safeApiCall(retryCount = 1) {
        apiService.registerAgentPushToken(
            authorization = "Bearer $identityToken",
            request = PushTokenRequest(token = pushToken)
        )
    }

    suspend fun revokeAgentPushToken(identityToken: String, pushToken: String) = safeApiCall(retryCount = 1) {
        apiService.revokeAgentPushToken(
            authorization = "Bearer $identityToken",
            request = PushTokenRequest(token = pushToken)
        )
    }

    suspend fun getAgentNotifications(identityToken: String) = safeApiCall {
        apiService.getAgentNotifications("Bearer $identityToken")
    }

    suspend fun acknowledgeAgentNotification(identityToken: String, notificationId: String) = safeApiCall(retryCount = 1) {
        apiService.acknowledgeAgentNotification("Bearer $identityToken", notificationId)
    }

    suspend fun getAgentProposals(identityToken: String) = safeApiCall {
        apiService.getAgentProposals("Bearer $identityToken")
    }

    suspend fun dismissAgentProposal(identityToken: String, proposalId: String) = safeApiCall(retryCount = 1) {
        apiService.dismissAgentProposal("Bearer $identityToken", proposalId)
    }

    suspend fun dismissAllAgentProposals(identityToken: String, proposalType: String? = null) = safeApiCall(retryCount = 1) {
        apiService.dismissAllAgentProposals("Bearer $identityToken", proposalType)
    }
    suspend fun snoozeAgentProposal(identityToken: String, proposalId: String, durationMinutes: Int) = safeApiCall(retryCount = 1) {
        apiService.snoozeAgentProposal("Bearer $identityToken", proposalId, SnoozeProposalRequest(durationMinutes))
    }

    suspend fun feedbackAgentProposal(identityToken: String, proposalId: String, label: String) = safeApiCall {
        apiService.feedbackAgentProposal("Bearer $identityToken", proposalId, AgentProposalFeedbackRequest(label))
    }

    // ─── AXON : actions inventées par le modèle ───
    // Mêmes routes authentifiées, même contrat de rétention : aucune mutation
    // n'est rejouée par le réseau (retryCount = 1, jamais de retry).
    suspend fun getAxonProposals(
        identityToken: String,
        limit: Int = 30,
        statusFilter: String? = null
    ) = safeApiCall {
        apiService.getAxonProposals("Bearer $identityToken", limit, statusFilter)
    }

    suspend fun getAxonProposal(identityToken: String, proposalId: String) = safeApiCall {
        apiService.getAxonProposal("Bearer $identityToken", proposalId)
    }

    suspend fun getAxonTypes(identityToken: String) = safeApiCall {
        apiService.getAxonTypes("Bearer $identityToken")
    }

    suspend fun getAxonUiSchema(identityToken: String, actionTypeId: String) = safeApiCall {
        apiService.getAxonUiSchema("Bearer $identityToken", actionTypeId)
    }

    suspend fun confirmAxonProposal(
        identityToken: String,
        proposalId: String,
        arguments: Map<String, Any?>
    ) = safeApiCall(retryCount = 1) {
        apiService.confirmAxonProposal("Bearer $identityToken", proposalId, AxonConfirmRequest(arguments))
    }

    suspend fun dismissAxonProposal(identityToken: String, proposalId: String) = safeApiCall(retryCount = 1) {
        apiService.dismissAxonProposal("Bearer $identityToken", proposalId)
    }

    suspend fun snoozeAxonProposal(
        identityToken: String,
        proposalId: String,
        durationMinutes: Int
    ) = safeApiCall(retryCount = 1) {
        apiService.snoozeAxonProposal("Bearer $identityToken", proposalId, AxonSnoozeRequest(duration_minutes = durationMinutes))
    }

    suspend fun feedbackAxonProposal(identityToken: String, proposalId: String, label: String) = safeApiCall(retryCount = 1) {
        apiService.feedbackAxonProposal("Bearer $identityToken", proposalId, AxonFeedbackRequest(label))
    }
    suspend fun recordLocalTriage(identityToken: String, proposalId: String, decision: String, score: Float) = safeApiCall {
        apiService.recordLocalTriage("Bearer $identityToken", proposalId, LocalTriageDecisionRequest(decision, score))
    }
    suspend fun getEmailCandidates(identityToken: String) = safeApiCall {
        apiService.getEmailCandidates("Bearer $identityToken")
    }
    suspend fun decideEmailCandidate(identityToken: String, factId: String, decision: String, score: Float) = safeApiCall {
        apiService.decideEmailCandidate("Bearer $identityToken", factId, EmailCandidateDecisionRequest(decision, score))
    }
    suspend fun getAgentFeedbackSummary(identityToken: String) = safeApiCall {
        apiService.getAgentFeedbackSummary("Bearer $identityToken")
    }

    suspend fun getAccountMetrics(identityToken: String, periodDays: Int = 30) = safeApiCall {
        apiService.getAccountMetrics("Bearer $identityToken", periodDays)
    }
    suspend fun getAttentionSummary(identityToken: String, days: Int = 7) = safeApiCall {
        apiService.getAttentionSummary("Bearer $identityToken", days)
    }
    suspend fun applyProposalAction(
        identityToken: String, proposalId: String, request: ProposalActionRequest
    ) = safeApiCall(retryCount = 1) {
        apiService.applyProposalAction("Bearer $identityToken", proposalId, request)
    }
    suspend fun recordNotificationSwipe(identityToken: String, notificationId: String) = safeApiCall {
        apiService.recordNotificationSwipe("Bearer $identityToken", notificationId)
    }
    suspend fun getAutonomyReport(identityToken: String) = safeApiCall {
        apiService.getAutonomyReport("Bearer $identityToken")
    }
    suspend fun getAgentJournal(identityToken: String, limit: Int = 50) = safeApiCall {
        apiService.getAgentJournal("Bearer $identityToken", limit)
    }
    suspend fun getAgentRuns(identityToken: String, limit: Int = 20) = safeApiCall {
        apiService.getAgentRuns("Bearer $identityToken", limit)
    }
    suspend fun cancelAgentRun(identityToken: String, runId: String) = safeApiCall(retryCount = 1) {
        apiService.cancelAgentRun("Bearer $identityToken", runId)
    }
    suspend fun getEmailQuarantine(identityToken: String, limit: Int = 20) = safeApiCall {
        apiService.getEmailQuarantine("Bearer $identityToken", limit)
    }
    suspend fun releaseEmailQuarantine(identityToken: String, quarantineId: String) =
        safeApiCall(retryCount = 1) {
            apiService.releaseEmailQuarantine("Bearer $identityToken", quarantineId)
        }
    suspend fun discardEmailQuarantine(identityToken: String, quarantineId: String) =
        safeApiCall(retryCount = 1) {
            apiService.discardEmailQuarantine("Bearer $identityToken", quarantineId).isSuccessful
        }
    suspend fun getSoul(identityToken: String) = safeApiCall {
        apiService.getSoul("Bearer $identityToken")
    }
    suspend fun updateSoul(identityToken: String, request: SoulUpdateRequest) = safeApiCall {
        apiService.updateSoul("Bearer $identityToken", request)
    }
    suspend fun getIdentity(identityToken: String) = safeApiCall {
        apiService.getIdentity("Bearer $identityToken")
    }
    suspend fun updateIdentity(identityToken: String, request: IdentityUpdateRequest) =
        safeApiCall(retryCount = 1) {
            apiService.updateIdentity("Bearer $identityToken", request)
        }
    suspend fun updateVoiceCatalog(identityToken: String, request: VoiceCatalogUpdateRequest) =
        safeApiCall(retryCount = 1) {
            apiService.updateVoiceCatalog("Bearer $identityToken", request)
        }
    suspend fun getProviderKeys(identityToken: String) = safeApiCall {
        apiService.getProviderKeys("Bearer $identityToken")
    }
    suspend fun putProviderKey(identityToken: String, request: ProviderKeyCreateRequest) =
        safeApiCall(retryCount = 1) {
            apiService.putProviderKey("Bearer $identityToken", request)
        }
    suspend fun testProviderKey(identityToken: String, request: ProviderKeyTestRequest) =
        safeApiCall(retryCount = 1) {
            apiService.testProviderKey("Bearer $identityToken", request)
        }
    suspend fun revokeProviderKey(identityToken: String, keyId: String) =
        safeApiCall(retryCount = 1) {
            apiService.revokeProviderKey("Bearer $identityToken", keyId)
        }
    suspend fun getByokRouting(identityToken: String) = safeApiCall {
        apiService.getByokRouting("Bearer $identityToken")
    }
    suspend fun getByokUsage(identityToken: String) = safeApiCall {
        apiService.getByokUsage("Bearer $identityToken")
    }
    suspend fun updateByokRouting(identityToken: String, request: ByokRoutingUpdateRequest) =
        safeApiCall(retryCount = 1) {
            apiService.updateByokRouting("Bearer $identityToken", request)
        }
    // Choix fournisseur d’une conversation : écritures idempotentes côté
    // serveur (préférence du fil), retry borné à une tentative.
    suspend fun getThreadProvider(identityToken: String, threadId: String) =
        safeApiCall(retryCount = 1) {
            apiService.getThreadProvider("Bearer $identityToken", threadId)
        }
    suspend fun updateThreadProvider(identityToken: String, request: ThreadProviderUpdateRequest) =
        safeApiCall(retryCount = 1) {
            apiService.updateThreadProvider("Bearer $identityToken", request)
        }
    suspend fun clearThreadProvider(identityToken: String, threadId: String) =
        safeApiCall(retryCount = 1) {
            apiService.clearThreadProvider("Bearer $identityToken", threadId)
        }
    suspend fun generateAvatar(identityToken: String, description: String) =
        safeApiCall(retryCount = 1) {
            apiService.generateAvatar("Bearer $identityToken", AvatarGenerateRequest(description))
        }
    suspend fun generateAvatarVariants(identityToken: String, description: String) =
        safeApiCall(retryCount = 1) {
            apiService.generateAvatarVariants("Bearer $identityToken", AvatarVariantsRequest(description))
        }
    suspend fun getAvatarContent(identityToken: String, artifactId: String) = safeApiCall {
        apiService.getAvatarContent("Bearer $identityToken", artifactId)
    }
    suspend fun getWorkingProfile(identityToken: String) = safeApiCall {
        apiService.getWorkingProfile("Bearer $identityToken")
    }
    suspend fun clearAgentFeedbackSummary(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.clearAgentFeedbackSummary("Bearer $identityToken")
    }

    suspend fun confirmAgentProposal(identityToken: String, proposalId: String) = safeApiCall(retryCount = 1) {
        apiService.confirmAgentProposal("Bearer $identityToken", proposalId)
    }

    suspend fun undoAgentProposal(identityToken: String, proposalId: String) = safeApiCall(retryCount = 1) {
        apiService.undoAgentProposal("Bearer $identityToken", proposalId)
    }

    // Palier 1 : aperçu relu (idempotent serveur) puis confirmation explicite.
    // retryCount = 1 : aucune mutation n'est rejouée par le réseau.
    suspend fun prepareCalendarEvent(
        identityToken: String,
        proposalId: String,
        summary: String,
        start: String,
        end: String,
        description: String = "",
        rescheduleEventId: String? = null
    ) = safeApiCall(retryCount = 1) {
        apiService.prepareCalendarEvent(
            "Bearer $identityToken", proposalId,
            PrepareCalendarEventRequest(summary, start, end, description, rescheduleEventId)
        )
    }

    suspend fun confirmCalendarEvent(identityToken: String, proposalId: String) = safeApiCall(retryCount = 1) {
        apiService.confirmCalendarEvent("Bearer $identityToken", proposalId)
    }

    suspend fun generateTaskSteps(identityToken: String, proposalId: String) = safeApiCall {
        apiService.generateTaskSteps("Bearer $identityToken", GenerateTaskStepsRequest(proposalId))
    }

    // Phase 8 : mémoire situationnelle (lecture/effacement explicites, owner-scoped serveur)
    suspend fun getSituationFacts(identityToken: String, limit: Int = 20) = safeApiCall {
        apiService.getSituationFacts("Bearer $identityToken", limit)
    }

    suspend fun deleteSituationFact(identityToken: String, factId: String) = safeApiCall(retryCount = 1) {
        val response = apiService.deleteSituationFact("Bearer $identityToken", factId)
        if (!response.isSuccessful) throw retrofit2.HttpException(response)
    }

    // Envoie les événements du calendrier local Android comme faits situationnels
    // (source android_calendar) pour que le backend puisse les utiliser sans Google.
    suspend fun sendLocalCalendarEvents(
        identityToken: String,
        events: List<LocalCalendarEvent>,
    ) = safeApiCall(retryCount = 1) {
        val now = java.time.Instant.now()
        for (event in events) {
            apiService.createSituationFact(
                "Bearer $identityToken",
                SituationFactCreateRequest(
                    entity_type = "calendar_event",
                    title = event.title,
                    content = "Rendez-vous ${event.title}" + (event.location?.let { " à $it" } ?: ""),
                    source = "android_calendar",
                    source_reference = event.id,
                    confidence = 1.0,
                    valid_until = java.time.Instant.ofEpochMilli(event.end).toString(),
                    related_refs = emptyList(),
                ),
            )
        }
    }

    // Crée un événement dans le calendrier local du téléphone, puis l'enregistre
    // comme fait situationnel pour que le backend cloud en ait connaissance.
    // `context` = contexte Android de l'app (nécessaire pour écrire le calendrier).
    suspend fun createLocalCalendarEvent(
        context: android.content.Context,
        identityToken: String,
        title: String,
        startMillis: Long,
        endMillis: Long,
        location: String? = null
    ): String? {
        val collector = AxonysContextCollector(context)
        val eventId = collector.createLocalCalendarEvent(title, startMillis, endMillis, location)
        if (eventId != null) {
            try {
                apiService.createSituationFact(
                    "Bearer $identityToken",
                    SituationFactCreateRequest(
                        entity_type = "calendar_event",
                        title = title,
                        content = "Rendez-vous $title" + (location?.let { " à $it" } ?: ""),
                        source = "android_calendar",
                        source_reference = eventId,
                        confidence = 1.0,
                        valid_until = java.time.Instant.ofEpochMilli(endMillis).toString(),
                        related_refs = emptyList(),
                    ),
                )
            } catch (e: Exception) {
                // L'événement est créé localement même si le stockage backend échoue.
            }
        }
        return eventId
    }

    // Idée Dots n°2 : confirmation explicite, idempotente côté serveur.
    suspend fun confirmSituationFact(identityToken: String, factId: String) = safeApiCall(retryCount = 1) {
        apiService.confirmSituationFact("Bearer $identityToken", factId)
    }

    suspend fun getCaptureItems(identityToken: String, limit: Int = 30) = safeApiCall {
        apiService.getCaptureItems("Bearer $identityToken", "inbox", limit)
    }

    // T11b : partage Android → boîte « à trier » (geste explicite, retry 1).
    suspend fun createCaptureItem(identityToken: String, text: String) = safeApiCall(retryCount = 1) {
        apiService.createCaptureItem("Bearer $identityToken", CaptureCreateRequest("note", text.take(2000)))
    }

    suspend fun discardCaptureItem(identityToken: String, itemId: String) = safeApiCall(retryCount = 1) {
        apiService.discardCaptureItem("Bearer $identityToken", itemId)
    }

    // Phase 8 : brouillons Workspace — validation 1-clic, jamais d'envoi automatique.
    // retryCount = 1 : la confirmation est idempotente côté serveur (prepared -> confirmé),
    // un second appel répond 404 sans dupliquer d'effet externe.
    suspend fun getWorkspaceDrafts(identityToken: String, limit: Int = 20) = safeApiCall {
        apiService.getWorkspaceDrafts("Bearer $identityToken", limit)
    }

    suspend fun getProjectStatus(identityToken: String, query: String) = safeApiCall {
        apiService.getProjectStatus("Bearer $identityToken", query)
    }

    suspend fun updateWorkspaceDraft(
        identityToken: String, draftId: String, request: WorkspaceDraftUpdateRequest
    ) = safeApiCall(retryCount = 1) {
        apiService.updateWorkspaceDraft("Bearer $identityToken", draftId, request)
    }

    suspend fun uploadArtifact(
        identityToken: String, bytes: ByteArray, filename: String, mime: String
    ) = safeApiCall(retryCount = 1) {
        val mediaType = mime.substringBefore(';').trim().lowercase().toMediaTypeOrNull()
            ?: "application/octet-stream".toMediaTypeOrNull()!!
        val body = bytes.toRequestBody(mediaType)
        val part = MultipartBody.Part.createFormData("file", filename, body)
        apiService.uploadArtifact("Bearer $identityToken", part)
    }

    suspend fun getLegalAcceptance(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.getLegalAcceptance("Bearer $identityToken")
    }

    suspend fun recordLegalAcceptance(
        identityToken: String, request: LegalAcceptanceRequest
    ) = safeApiCall(retryCount = 1) {
        apiService.recordLegalAcceptance("Bearer $identityToken", request)
    }

    suspend fun cancelChatGeneration(identityToken: String, requestId: String) =
        safeApiCall(retryCount = 1) {
            apiService.cancelChatGeneration("Bearer $identityToken", requestId)
        }

    suspend fun confirmWorkspaceDraft(identityToken: String, draftId: String) = safeApiCall(retryCount = 1) {
        apiService.confirmWorkspaceDraft("Bearer $identityToken", draftId)
    }

    suspend fun discardWorkspaceDraft(identityToken: String, draftId: String) = safeApiCall(retryCount = 1) {
        apiService.discardWorkspaceDraft("Bearer $identityToken", draftId)
    }

    // T3 : poussée d'un brouillon relu+validé vers Gmail (jamais d'envoi).
    // retryCount = 1 : idempotent côté serveur par brouillon (grace au job
    // durable), un second appel retrouve le job existant.
    suspend fun createGmailDraft(identityToken: String, draftId: String) = safeApiCall(retryCount = 1) {
        apiService.createGmailDraft("Bearer $identityToken", draftId)
    }

    // T8a : envoi d'un brouillon DEJA poussé vers Gmail (drafts.send).
    // Triple validation en amont (aperçu + Valider + Créer dans Gmail) ;
    // retryCount = 1, second appel = job existant, second envoi impossible.
    suspend fun sendGmailDraft(identityToken: String, draftId: String) = safeApiCall(retryCount = 1) {
        apiService.sendGmailDraft("Bearer $identityToken", draftId)
    }

    // Phase 9 : skills + planificateur vivant (dry-run obligatoire, kill-switch par skill et global)
    suspend fun getUserSkills(identityToken: String, limit: Int = 30) = safeApiCall {
        apiService.getUserSkills("Bearer $identityToken", limit)
    }

    suspend fun createUserSkill(identityToken: String, description: String) = safeApiCall(retryCount = 1) {
        apiService.createUserSkill("Bearer $identityToken", CreateSkillRequest(description = description))
    }

    suspend fun dryRunUserSkill(identityToken: String, skillId: String) = safeApiCall(retryCount = 1) {
        apiService.dryRunUserSkill("Bearer $identityToken", skillId)
    }

    suspend fun setUserSkillStatus(identityToken: String, skillId: String, status: String) = safeApiCall(retryCount = 1) {
        apiService.setUserSkillStatus("Bearer $identityToken", skillId, SkillStatusRequest(status))
    }

    suspend fun getUserSkillRuns(identityToken: String, skillId: String) = safeApiCall {
        apiService.getUserSkillRuns("Bearer $identityToken", skillId)
    }

    suspend fun stopAllUserSkills(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.stopAllUserSkills("Bearer $identityToken")
    }

    // Étape 1/2 : veilles web récurrentes (mutations non idempotentes par nature
    // côté création : retry nul ou strictement borné, comme les autres mutations).
    suspend fun getWebWatches(identityToken: String) = safeApiCall {
        apiService.getWebWatches("Bearer $identityToken")
    }

    suspend fun createWebWatch(identityToken: String, request: WebWatchCreateRequest) = safeApiCall(retryCount = 1) {
        apiService.createWebWatch("Bearer $identityToken", request)
    }

    suspend fun setWebWatchStatus(identityToken: String, watchId: String, status: String) = safeApiCall(retryCount = 1) {
        apiService.setWebWatchStatus("Bearer $identityToken", watchId, WebWatchStatusRequest(status))
    }

    suspend fun deleteWebWatch(identityToken: String, watchId: String) = safeApiCall(retryCount = 1) {
        apiService.deleteWebWatch("Bearer $identityToken", watchId)
    }

    // T7b : moniteurs personnels (filtres Gmail, veille Drive). Création
    // retry 1 (le serveur déduplique par créneau), pilotage idempotent.
    suspend fun getMonitors(identityToken: String) = safeApiCall {
        apiService.getMonitors("Bearer $identityToken")
    }

    suspend fun createMonitor(identityToken: String, request: MonitorCreateRequest) = safeApiCall(retryCount = 1) {
        apiService.createMonitor("Bearer $identityToken", request)
    }

    suspend fun setMonitorStatus(identityToken: String, monitorId: String, status: String) = safeApiCall(retryCount = 1) {
        apiService.setMonitorStatus("Bearer $identityToken", monitorId, MonitorStatusRequest(status))
    }

    suspend fun deleteMonitor(identityToken: String, monitorId: String) = safeApiCall(retryCount = 1) {
        apiService.deleteMonitor("Bearer $identityToken", monitorId)
    }

    // Journal de passages des suivis (migration 083) : lecture + lancement
    // immédiat borné par minute côté serveur. Filtre serveur par suivi
    // (brief mesurable) : l'historique d'un suivi ne dépend plus des 100
    // passages globaux les plus récents.
    suspend fun getFollowRuns(
        identityToken: String,
        kind: String? = null,
        refId: String? = null,
        limit: Int = 100
    ) = safeApiCall {
        apiService.getFollowRuns("Bearer $identityToken", kind = kind, refId = refId, limit = limit)
    }

    suspend fun triggerFollowRun(identityToken: String, kind: String, refId: String) = safeApiCall(retryCount = 1) {
        apiService.triggerFollowRun("Bearer $identityToken", FollowRunTriggerRequest(kind, refId))
    }

    /** Rattachement serveur borné d'un ancien identifiant local (best-effort). */
    suspend fun claimHistory(
        identityToken: String,
        legacyUserId: String,
        proofFingerprint: String
    ) = safeApiCall(retryCount = 1) {
        apiService.claimHistory(
            "Bearer $identityToken",
            HistoryClaimRequest(legacyUserId, proofFingerprint)
        )
    }

    // T13a/T13i admin : statut opérateur (200 admin / 403 sinon, jamais de fuite).
    suspend fun getAdminStatus(identityToken: String) = safeApiCall {
        apiService.getAdminStatus("Bearer $identityToken")
    }

    // Serveurs MCP déclarés : lectures sans retry, mutations idempotentes
    // (upsert par nom, PUT auth, PATCH/DELETE) avec retry 1 strict.
    suspend fun listMcpServers(identityToken: String) = safeApiCall {
        apiService.listMcpServers("Bearer $identityToken")
    }

    suspend fun discoverMcpServer(
        identityToken: String,
        baseUrl: String,
        token: String? = null,
        serverId: String? = null
    ) = safeApiCall {
        val body = mutableMapOf("base_url" to baseUrl)
        if (!token.isNullOrBlank()) body["token"] = token
        // T13k : serveur possédé déjà connecté en OAuth (le jeton reste côté
        // serveur, jamais transmis par l'app).
        if (!serverId.isNullOrBlank()) body["server_id"] = serverId
        apiService.discoverMcpServer("Bearer $identityToken", body)
    }

    suspend fun registerMcpServer(identityToken: String, name: String, baseUrl: String, tools: List<String>) =
        safeApiCall(retryCount = 1) {
            apiService.registerMcpServer("Bearer $identityToken", McpRegisterRequest(name, baseUrl, tools))
        }

    suspend fun setMcpServerStatus(identityToken: String, serverId: String, status: String) =
        safeApiCall(retryCount = 1) {
            apiService.setMcpServerStatus("Bearer $identityToken", serverId, McpStatusRequest(status))
        }

    suspend fun deleteMcpServer(identityToken: String, serverId: String) = safeApiCall(retryCount = 1) {
        apiService.deleteMcpServer("Bearer $identityToken", serverId)
    }

    suspend fun setMcpServerAuth(identityToken: String, serverId: String, token: String) =
        safeApiCall(retryCount = 1) {
            apiService.setMcpServerAuth("Bearer $identityToken", serverId, McpAuthRequest(token = token))
        }

    suspend fun clearMcpServerAuth(identityToken: String, serverId: String) = safeApiCall(retryCount = 1) {
        apiService.clearMcpServerAuth("Bearer $identityToken", serverId)
    }

    // T13k : prépare la connexion OAuth (renvoie l'URL de consentement à
    // ouvrir dans le navigateur). Aucun jeton ne transite par l'application.
    suspend fun startMcpOAuth(identityToken: String, serverId: String) = safeApiCall(retryCount = 0) {
        apiService.startMcpOAuth("Bearer $identityToken", serverId)
    }

    // Passerelle : capacités et vue agrégée des intégrations (lecture seule,
    // pas de retry : une tentative, l'affiche ou un état vide).
    suspend fun getCapabilities(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.getCapabilities("Bearer $identityToken")
    }

    suspend fun getIntegrations(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.getIntegrations("Bearer $identityToken")
    }

    suspend fun getIntegrationCatalog(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.getIntegrationCatalog("Bearer $identityToken")
    }

    // Consentement worker lecture seule par serveur (mutation, retry borné 1).
    suspend fun setMcpWorkerConsent(identityToken: String, serverId: String, tools: List<String>) =
        safeApiCall(retryCount = 1) {
            apiService.setMcpWorkerConsent("Bearer $identityToken", serverId, WorkerConsentRequest(tools))
        }

    suspend fun revokeMcpWorkerConsent(identityToken: String, serverId: String) = safeApiCall(retryCount = 1) {
        apiService.revokeMcpWorkerConsent("Bearer $identityToken", serverId)
    }

    // Sand : accueil agents (tout compte authentifié) + ajout opérateur
    // (sujet admin requis côté serveur, effet immédiat, retry borné).
    suspend fun probeSandboxDomain(identityToken: String, domain: String) = safeApiCall {
        apiService.probeSandboxDomain("Bearer $identityToken", SandboxCheckRequest(domain))
    }

    suspend fun addSandboxDomain(identityToken: String, domain: String, welcoming: Boolean = false) = safeApiCall(retryCount = 1) {
        apiService.addSandboxDomain(
            "Bearer $identityToken",
            mapOf("domain" to domain, "origin" to if (welcoming) "llms" else "manual")
        )
    }

    suspend fun rebuildDayPlan(identityToken: String, reason: String, freedStart: String? = null, freedMinutes: Int? = null) = safeApiCall(retryCount = 1) {
        apiService.rebuildDayPlan("Bearer $identityToken", DayPlanRebuildRequest(reason, freedStart, freedMinutes))
    }

    // Titre IA d'un nouveau canal : appel unique, borné, sans persistance serveur.
    suspend fun suggestThreadTitle(identityToken: String, text: String) = safeApiCall(retryCount = 1) {
        apiService.suggestThreadTitle("Bearer $identityToken", SuggestThreadTitleRequest(text))
    }

    // Navigation supervisée Sand : un tap = un appel audité, jamais de Mutation.
    // retryCount = 1 : aucune action rejouée par le réseau.
    suspend fun browseOpen(identityToken: String, url: String) = safeApiCall(retryCount = 1) {
        apiService.browseOpen("Bearer $identityToken", BrowseOpenRequest(url))
    }

    suspend fun browseAct(identityToken: String, url: String, ref: String, action: String) =
        safeApiCall(retryCount = 1) {
            apiService.browseAct("Bearer $identityToken", BrowseActRequest(url, ref, action))
        }

    // T5 : séquence de lecture supervisée (refs visibles, 1 à 5 pas).
    // retryCount = 1 : aucune séquence rejouée par le réseau.
    suspend fun browseRun(identityToken: String, url: String, refs: List<String>) =
        safeApiCall(retryCount = 1) {
            apiService.browseRun(
                "Bearer $identityToken",
                BrowseRunRequest(url, refs.take(5).map { BrowseRunStep("read", it) })
            )
        }

    // T10a/c : mission à intents modèle (jamais de saisie/login), restreinte
    // optionnellement à un sous-périmètre (vide = tout le périmètre lisible).
    suspend fun browseMission(
        identityToken: String,
        url: String,
        goal: String,
        domains: List<String> = emptyList()
    ) = safeApiCall(retryCount = 1) {
        apiService.browseMission("Bearer $identityToken", BrowseMissionRequest(url, goal, 3, domains))
    }

    // T10c : périmètre lisible du compte (l'agent choisit dedans, jamais dehors).
    suspend fun getReadableSandboxDomains(identityToken: String) = safeApiCall {
        apiService.getReadableSandboxDomains("Bearer $identityToken")
    }

    // T10b : session assistée (takeover, profil persistant par compte).
    // retryCount = 1 : aucun tap rejoué ; close = kill-switch (wipe profil).
    suspend fun assistedOpen(identityToken: String, url: String) = safeApiCall(retryCount = 1) {
        apiService.assistedOpen("Bearer $identityToken", AssistedOpenRequest(url))
    }

    suspend fun assistedAct(identityToken: String, ref: String, action: String) =
        safeApiCall(retryCount = 1) {
            apiService.assistedAct("Bearer $identityToken", AssistedActRequest(ref, action))
        }

    suspend fun assistedClose(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.assistedClose("Bearer $identityToken")
    }

    // T10d : capture à la demande (jamais stockée serveur, jamais au modèle).
    suspend fun browseShot(identityToken: String, url: String) = safeApiCall(retryCount = 1) {
        apiService.browseShot("Bearer $identityToken", BrowseShotRequest(url))
    }

    suspend fun assistedShot(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.assistedShot("Bearer $identityToken")
    }

    // T10e : tap visuel en session assistée (coordonnées page, résolues dans
    // le DOM frais côté serveur). retryCount = 1 : aucun tap rejoué.
    suspend fun assistedTap(identityToken: String, x: Int, y: Int) = safeApiCall(retryCount = 1) {
        apiService.assistedTap("Bearer $identityToken", AssistedTapRequest(x, y))
    }

    // Brouillon de responsabilité : sans persistance, la création reste séparée.
    suspend fun suggestResponsibility(identityToken: String, text: String) = safeApiCall(retryCount = 1) {
        apiService.suggestResponsibility("Bearer $identityToken", SuggestResponsibilityRequest(text))
    }

    suspend fun getAgentSettings(identityToken: String) = safeApiCall {
        apiService.getAgentSettings("Bearer $identityToken")
    }

    suspend fun applyFeedbackRule(identityToken: String, scope: String, decision: String) =
        safeApiCall(retryCount = 1) {
            apiService.applyFeedbackRule(
                "Bearer $identityToken", FeedbackRuleApplyRequest(scope, decision)
            )
        }

    suspend fun suggestFeedbackRule(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.suggestFeedbackRule("Bearer $identityToken")
    }

    suspend fun getAccountUsage(identityToken: String) = safeApiCall {
        apiService.getAccountUsage("Bearer $identityToken")
    }

    suspend fun issueAdRewardNonce(identityToken: String) = safeApiCall(retryCount = 0) {
        apiService.issueAdRewardNonce("Bearer $identityToken")
    }

    suspend fun consumeAdReward(identityToken: String, nonce: String) = safeApiCall(retryCount = 0) {
        apiService.consumeAdReward("Bearer $identityToken", mapOf("nonce" to nonce))
    }

    suspend fun verifyGooglePurchase(identityToken: String, productId: String, purchaseToken: String) =
        safeApiCall(retryCount = 0) {
            apiService.verifyGooglePurchase(
                "Bearer $identityToken",
                GooglePlayPurchaseRequest(productId, purchaseToken)
            )
        }

    suspend fun getAgentActivity(identityToken: String) = safeApiCall { apiService.getAgentActivity("Bearer $identityToken") }

    // PC distant (phase 5) : mutations en une seule tentative
    // (retryCount = 1 = un seul appel, jamais de rejeu) + clé
    // d'idempotence côté envoi d'ordre.
    suspend fun getDesktopDevices(identityToken: String) = safeApiCall {
        apiService.getDesktopDevices("Bearer $identityToken")
    }

    suspend fun pairDesktopDevice(identityToken: String, code: String) = safeApiCall(retryCount = 1) {
        apiService.pairDesktopDevice("Bearer $identityToken", DesktopPairCodeRequest(code))
    }

    suspend fun revokeDesktopDevice(identityToken: String, deviceId: String) = safeApiCall(retryCount = 1) {
        apiService.revokeDesktopDevice("Bearer $identityToken", deviceId)
    }

    suspend fun createDesktopOrder(identityToken: String, request: DesktopOrderCreateRequest) =
        safeApiCall(retryCount = 1) {
            apiService.createDesktopOrder("Bearer $identityToken", request)
        }

    suspend fun getDesktopOrder(identityToken: String, orderId: String) = safeApiCall {
        apiService.getDesktopOrder("Bearer $identityToken", orderId)
    }
    suspend fun getAgentResponsibilities(identityToken: String) = safeApiCall {
        apiService.getAgentResponsibilities("Bearer $identityToken")
    }
    suspend fun answerAgentResponsibility(
        identityToken: String,
        responsibilityId: String,
        answer: String
    ) = safeApiCall(retryCount = 0) {
        apiService.answerAgentResponsibility(
            "Bearer $identityToken", responsibilityId, ResponsibilityAnswerRequest(answer)
        )
    }
    suspend fun createAgentResponsibility(identityToken: String, request: CreateResponsibilityRequest) = safeApiCall(retryCount = 1) {
        apiService.createAgentResponsibility("Bearer $identityToken", request)
    }
    suspend fun transitionAgentResponsibility(identityToken: String, responsibilityId: String, action: String) = safeApiCall(retryCount = 1) {
        when (action) {
            "pause" -> apiService.pauseAgentResponsibility("Bearer $identityToken", responsibilityId)
            "resume" -> apiService.resumeAgentResponsibility("Bearer $identityToken", responsibilityId)
            "cancel" -> apiService.cancelAgentResponsibility("Bearer $identityToken", responsibilityId)
            else -> throw IllegalArgumentException("Transition de responsabilité invalide")
        }
    }
    suspend fun updateAgentResponsibilityStep(identityToken: String, responsibilityId: String,
                                              stepId: String, completed: Boolean) = safeApiCall(retryCount = 1) {
        apiService.updateAgentResponsibilityStep("Bearer $identityToken", responsibilityId, stepId,
            ResponsibilityStepUpdateRequest(completed))
    }
    suspend fun getAgentReadiness(identityToken: String) = safeApiCall(retryCount = 1) { apiService.getAgentReadiness("Bearer $identityToken") }

    suspend fun retryAgentJob(identityToken: String, jobId: String) = safeApiCall(retryCount = 1) {
        apiService.retryAgentJob("Bearer $identityToken", jobId)
    }

    suspend fun deleteAgentData(identityToken: String) = safeApiCall(retryCount = 1) {
        val response = apiService.deleteAgentData("Bearer $identityToken")
        if (!response.isSuccessful) throw retrofit2.HttpException(response)
    }

    suspend fun updateTaskDeadline(identityToken: String, taskId: Int, deadline: String?) = safeApiCall(retryCount = 1) {
        if (deadline == null) apiService.clearTaskDeadline("Bearer $identityToken", taskId)
        else apiService.setTaskDeadline("Bearer $identityToken", taskId, TaskDeadlineRequest(deadline))
    }

    // A2 : rappel J0 et/ou répétition (039). retryCount = 1 comme les
    // autres mutations. `repeatRule = null` + `clearRepeat = true`
    // envoie un null explicite (arrêt), sinon champ omis = conservé.
    suspend fun updateTaskReminderRepeat(
        identityToken: String, taskId: Int,
        reminderMinutes: Int? = null, repeatRule: String? = null,
        repeatUntil: String? = null, clearRepeat: Boolean = false
    ) = safeApiCall(retryCount = 1) {
        val body = com.google.gson.JsonObject()
        if (reminderMinutes != null) body.addProperty("reminder_minutes_before", reminderMinutes)
        if (clearRepeat) body.add("repeat_rule", com.google.gson.JsonNull.INSTANCE)
        else if (repeatRule != null) body.addProperty("repeat_rule", repeatRule)
        if (repeatUntil != null) body.addProperty("repeat_until", repeatUntil)
        apiService.setTaskReminderRepeat("Bearer $identityToken", taskId, body)
    }

    suspend fun patchAgentSettings(identityToken: String, request: AgentSettingsPatch) = safeApiCall(retryCount = 1) {
        apiService.patchAgentSettings("Bearer $identityToken", request)
    }

    suspend fun startGoogleOAuth(identityToken: String, withDrive: Boolean = false, withWrite: Boolean = true) = safeApiCall(retryCount = 1) {
        apiService.startGoogleOAuth("Bearer $identityToken", withDrive, withWrite)
    }

    suspend fun getGoogleOAuthStatus(identityToken: String) = safeApiCall {
        apiService.getGoogleOAuthStatus("Bearer $identityToken")
    }

    // T4 : oubli ciblé Drive (curseur + faits), sans couper Gmail/Calendar.
    suspend fun purgeDriveData(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.purgeDriveData("Bearer $identityToken")
    }

    suspend fun disconnectGoogleOAuth(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.disconnectGoogleOAuth("Bearer $identityToken")
    }

    // ------------------------------------------------------------------
    // Onboarding Board (B9) : lectures sans retry, mutations avec retryCount = 1.
    // Le user_id est derive du jeton cote serveur, jamais envoye par le client.
    // ------------------------------------------------------------------

    suspend fun getOnboardingState(identityToken: String) = safeApiCall {
        AxonysApiClient.onboardingService.getOnboardingState("Bearer $identityToken")
    }

    suspend fun putOnboardingAnswer(
        identityToken: String, questionId: String, questionVersion: Int, answer: Any
    ) = safeApiCall(retryCount = 1) {
        AxonysApiClient.onboardingService.putOnboardingAnswer(
            "Bearer $identityToken",
            questionId,
            OnboardingAnswerRequest(questionId, questionVersion, answer)
        )
    }

    suspend fun completeOnboarding(identityToken: String, revision: Int?) = safeApiCall(retryCount = 1) {
        AxonysApiClient.onboardingService.completeOnboarding("Bearer $identityToken", OnboardingCompleteRequest(revision))
    }

    suspend fun skipOnboarding(identityToken: String) = safeApiCall(retryCount = 1) {
        AxonysApiClient.onboardingService.skipOnboarding("Bearer $identityToken")
    }

    suspend fun resetOnboarding(identityToken: String) = safeApiCall(retryCount = 1) {
        AxonysApiClient.onboardingService.resetOnboarding("Bearer $identityToken")
    }

    suspend fun getDeclaredProfile(identityToken: String) = safeApiCall {
        AxonysApiClient.onboardingService.getDeclaredProfile("Bearer $identityToken")
    }

    suspend fun patchDeclaredProfile(identityToken: String, profile: Map<String, Any>) = safeApiCall(retryCount = 1) {
        AxonysApiClient.onboardingService.patchDeclaredProfile("Bearer $identityToken", DeclaredProfilePatch(profile))
    }

    suspend fun deleteDeclaredProfile(identityToken: String) = safeApiCall(retryCount = 1) {
        val response = AxonysApiClient.onboardingService.deleteDeclaredProfile("Bearer $identityToken")
        if (!response.isSuccessful) throw retrofit2.HttpException(response)
    }

    suspend fun getOnboardingPermissions(identityToken: String) = safeApiCall {
        AxonysApiClient.onboardingService.getOnboardingPermissions("Bearer $identityToken")
    }

    suspend fun putOnboardingPermission(
        identityToken: String, permissionId: String, status: String
    ) = safeApiCall(retryCount = 1) {
        AxonysApiClient.onboardingService.putOnboardingPermission(
            "Bearer $identityToken",
            OnboardingPermissionRequest(permissionId, status)
        )
    }

    suspend fun executeBackendTool(
        name: String,
        arguments: Map<String, Any?>,
        googleToken: String?
    ): String = apiService.executeBackendTool(
        BackendToolRequest(name = name, arguments = arguments, google_token = googleToken)
    ).result

    fun streamMessage(request: ChatRequest): Flow<StreamChunk> = flow {
        var doneEmitted = false
        try {
            apiService.streamMessage(request).use { response ->
                val source = response.source()
                
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (line.startsWith("data:")) {
                        val json = line.removePrefix("data:").trim()
                        if (json.isEmpty()) continue
                        
                        if (json == "[DONE]" || json == "DONE") {
                            // Marqueur de compatibilité sans statut moteur : fail-closed.
                            emit(StreamChunk(done = true, status = "interrupted"))
                            doneEmitted = true
                            break
                        }

                        try {
                            val chunk = gson.fromJson(json, StreamChunk::class.java)
                            emit(chunk)
                            if (chunk.error != null || chunk.done) {
                                // Une erreur est terminale même si le serveur
                                // ferme sans envoyer ensuite `done`; sinon le
                                // finally émettrait une seconde erreur.
                                doneEmitted = true
                                break
                            }
                        } catch (e: Exception) {
                            Log.e("AxonysRepository", "JSON Error: ${e.message} | Raw: $json")
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AxonysRepository", "Network/Stream error: ${e.message}")
            emit(StreamChunk(error = "Erreur de connexion : ${e.message}", done = true))
            doneEmitted = true
        } finally {
            if (!doneEmitted && currentCoroutineContext().isActive) {
                emit(StreamChunk(error = "Flux interrompu avant sa fin.", done = true))
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun <T> safeApiCall(
        retryCount: Int = 3,
        initialDelay: Long = 2000,
        call: suspend () -> T
    ): T {
        var currentDelay = initialDelay
        repeat(retryCount - 1) { attempt ->
            try {
                return call()
            } catch (e: Exception) {
                if (e is CancellationException ||
                    (e is retrofit2.HttpException && e.code() in setOf(401, 403))
                ) throw e
                Log.w("AxonysRepository", "Attempt ${attempt + 1} failed: ${e.javaClass.simpleName}. Retrying in $currentDelay ms...")
                delay(currentDelay)
                currentDelay *= 2 // Exponential backoff
            }
        }
        return call() // Final attempt
    }

    // Historique via identité vérifiée (v1) ; les routes legacy restent en repli.
    suspend fun getOwnThreads(identityToken: String) = safeApiCall(retryCount = 1) {
        apiService.getOwnThreads("Bearer $identityToken")
    }

    suspend fun getOwnHistory(identityToken: String, threadId: String, limit: Int = 200) = safeApiCall(retryCount = 1) {
        apiService.getOwnHistory("Bearer $identityToken", threadId, limit)
    }

    // Marquage consultatif après affichage effectif ; une seule tentative,
    // le tap suivant peut rejouer l'appel si le réseau était indisponible.
    suspend fun markProactiveMessageRead(identityToken: String, proactiveId: String) =
        safeApiCall(retryCount = 1) {
            apiService.markOwnProactiveMessageRead(
                "Bearer $identityToken", proactiveId, emptyMap()
            )
        }

    suspend fun deleteOwnThread(identityToken: String, threadId: String) = safeApiCall(retryCount = 1) {
        apiService.deleteOwnThread("Bearer $identityToken", threadId)
    }

    suspend fun restoreOwnThread(identityToken: String, threadId: String) = safeApiCall(retryCount = 1) {
        apiService.restoreOwnThread("Bearer $identityToken", threadId)
    }

    suspend fun getTasks(userId: String) = safeApiCall {
        apiService.getTasks(userId)
    }

    suspend fun addTask(userId: String, task: TaskRequest) = safeApiCall(retryCount = 1) {
        apiService.addTask(userId, task)
    }

    // retryCount = 1 comme les autres mutations : POST non prouvé
    // idempotent, jamais rejoué après réponse incertaine.
    suspend fun deleteTask(userId: String, body: TaskIdRequest) = safeApiCall(retryCount = 1) {
        apiService.deleteTask(userId, body)
    }

    suspend fun deleteOwnedTask(identityToken: String, taskId: Int) = safeApiCall(retryCount = 1) {
        apiService.deleteOwnedTask("Bearer $identityToken", taskId)
    }

    suspend fun completeTask(userId: String, body: TaskIdRequest) = safeApiCall(retryCount = 1) {
        apiService.completeTask(userId, body)
    }

    suspend fun restoreMessage(userId: String, body: Map<String, String?>) = safeApiCall(retryCount = 1) {
        apiService.restoreMessage(userId, body)
    }

    // Suppression d'un message du fil (route legacy, suppression douce par
    // message_id, idempotente côté serveur). retryCount = 1 : tentative
    // unique, jamais rejouée — l'Undo local reste la voie de réparation.
    suspend fun deleteChatMessage(userId: String, body: Map<String, String?>) = safeApiCall(retryCount = 1) {
        apiService.deleteMessage(userId, body)
    }

    suspend fun reopenTask(userId: String, body: TaskIdRequest) = safeApiCall(retryCount = 1) {
        apiService.reopenTask(userId, body)
    }

    suspend fun getNotifications(userId: String) = safeApiCall {
        apiService.getNotifications(
            userId = userId,
            timezone = TimeZone.getDefault().id,
            localTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        )
    }

    suspend fun clearNotifications(userId: String) = safeApiCall(retryCount = 1) {
        apiService.clearNotifications(userId)
    }

    suspend fun getMemory(userId: String) = safeApiCall {
        apiService.getMemory(userId)
    }

    suspend fun getPreferences(userId: String) = safeApiCall {
        apiService.getPreferences(userId)
    }

    suspend fun setPreference(userId: String, request: SetPreferenceRequest) = safeApiCall(retryCount = 1) {
        apiService.setPreference(userId, request)
    }

    suspend fun deleteMemoryFact(request: DeleteMemoryRequest) = safeApiCall(retryCount = 1) {
        apiService.deleteMemoryFact(request)
    }

    suspend fun updateMemoryFact(identityToken: String, factId: String, newContent: String) = safeApiCall(retryCount = 1) {
        apiService.updateMemoryFact("Bearer $identityToken", factId, UpdateMemoryRequest(newContent, ""))
    }

    suspend fun updateSituationFact(
        identityToken: String,
        factId: String,
        content: String,
        confidence: Double = 1.0,
        validUntil: String? = null
    ) = safeApiCall(retryCount = 1) {
        apiService.updateSituationFact(
            "Bearer $identityToken",
            factId,
            SituationFactUpdateRequest(content, confidence, validUntil)
        )
    }

    // ──────────────────────────────────────────────────────────────────────
    // Rêve agent (Projet Abysses)
    // ──────────────────────────────────────────────────────────────────────

    suspend fun getDreamCandidates(
        identityToken: String,
        limit: Int = 50,
        jobType: String? = null,
        cursor: String? = null
    ) = safeApiCall {
        apiService.getDreamCandidates("Bearer $identityToken", limit, jobType, cursor)
    }

    suspend fun getDreamCompressions(
        identityToken: String,
        limit: Int = 20,
        cursor: String? = null
    ) = safeApiCall {
        apiService.getDreamCompressions("Bearer $identityToken", limit, cursor)
    }

    suspend fun getDreamHypotheses(
        identityToken: String,
        status: String? = null,
        limit: Int = 50,
        cursor: String? = null
    ) = safeApiCall {
        apiService.getDreamHypotheses("Bearer $identityToken", status, limit, cursor)
    }

    suspend fun testDreamHypothesis(
        identityToken: String,
        hypothesisId: String
    ) = safeApiCall(retryCount = 1) {
        apiService.testDreamHypothesis("Bearer $identityToken", hypothesisId)
    }

    suspend fun adoptDreamHypothesis(
        identityToken: String,
        hypothesisId: String
    ) = safeApiCall(retryCount = 1) {
        apiService.adoptDreamHypothesis("Bearer $identityToken", hypothesisId)
    }

    suspend fun dismissDreamHypothesis(
        identityToken: String,
        hypothesisId: String
    ) = safeApiCall(retryCount = 1) {
        apiService.dismissDreamHypothesis("Bearer $identityToken", hypothesisId)
    }

    suspend fun getDreamDiary(
        identityToken: String,
        limit: Int = 30,
        phase: String? = null,
        cursor: String? = null
    ) = safeApiCall {
        apiService.getDreamDiary("Bearer $identityToken", limit, phase, cursor)
    }

    suspend fun getDreamSettings(
        identityToken: String
    ) = safeApiCall {
        apiService.getDreamSettings("Bearer $identityToken")
    }

    suspend fun patchDreamSettings(
        identityToken: String,
        request: DreamSettingsPatch
    ) = safeApiCall(retryCount = 1) {
        apiService.patchDreamSettings("Bearer $identityToken", request)
    }

    // Add other methods as needed for migration
}
