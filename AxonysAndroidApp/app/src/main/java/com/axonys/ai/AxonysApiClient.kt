package com.axonys.ai

import okhttp3.ConnectionPool
import okhttp3.MultipartBody
import retrofit2.http.Multipart
import retrofit2.http.Part
import android.net.Uri
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Header
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit


// Interfaces Retrofit
interface GithubApiService {
    @GET("repos/adr2801/AxonysAI/releases/latest")
    suspend fun getLatestRelease(): GithubRelease
}

// Les autres modèles (ThreadResponse, NotificationResponse) sont dans Models.kt

interface AxonysApiService {
    @GET("v1/agent/readiness")
    suspend fun getAgentReadiness(@Header("Authorization") authorization: String): AgentReadinessResponse
    @GET("v1/agent/activity")
    suspend fun getAgentActivity(@Header("Authorization") authorization: String): AgentActivityResponse
    @GET("v1/agent/responsibilities")
    suspend fun getAgentResponsibilities(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 30
    ): AgentResponsibilitiesResponse

    @POST("v1/agent/responsibilities/{responsibilityId}/answer")
    suspend fun answerAgentResponsibility(
        @Header("Authorization") authorization: String,
        @Path("responsibilityId") responsibilityId: String,
        @Body request: ResponsibilityAnswerRequest
    ): AgentResponsibilityResponse

    @POST("v1/agent/responsibilities")
    suspend fun createAgentResponsibility(
        @Header("Authorization") authorization: String,
        @Body request: CreateResponsibilityRequest
    ): AgentResponsibilityResponse

    @POST("v1/agent/responsibilities/{responsibilityId}/pause")
    suspend fun pauseAgentResponsibility(
        @Header("Authorization") authorization: String,
        @Path("responsibilityId") responsibilityId: String
    ): AgentResponsibilityResponse

    @POST("v1/agent/responsibilities/{responsibilityId}/resume")
    suspend fun resumeAgentResponsibility(
        @Header("Authorization") authorization: String,
        @Path("responsibilityId") responsibilityId: String
    ): AgentResponsibilityResponse

    @POST("v1/agent/responsibilities/{responsibilityId}/cancel")
    suspend fun cancelAgentResponsibility(
        @Header("Authorization") authorization: String,
        @Path("responsibilityId") responsibilityId: String
    ): AgentResponsibilityResponse

    @PATCH("v1/agent/responsibilities/{responsibilityId}/steps/{stepId}")
    suspend fun updateAgentResponsibilityStep(
        @Header("Authorization") authorization: String,
        @Path("responsibilityId") responsibilityId: String,
        @Path("stepId") stepId: String,
        @Body request: ResponsibilityStepUpdateRequest
    ): AgentResponsibilityResponse

    @POST("v1/agent/jobs/{jobId}/retry")
    suspend fun retryAgentJob(@Header("Authorization") authorization: String, @Path("jobId") jobId: String): GenericResponse

    @HTTP(method = "DELETE", path = "v1/agent/data")
    suspend fun deleteAgentData(@Header("Authorization") authorization: String): retrofit2.Response<Void>
    @PATCH("v1/tasks/{taskId}/deadline")
    suspend fun setTaskDeadline(@Header("Authorization") authorization: String,
        @Path("taskId") taskId: Int, @Body request: TaskDeadlineRequest): GenericResponse

    @HTTP(method = "DELETE", path = "v1/tasks/{taskId}/deadline")
    suspend fun clearTaskDeadline(@Header("Authorization") authorization: String,
        @Path("taskId") taskId: Int): GenericResponse

    @PATCH("v1/tasks/{taskId}/reminder")
    suspend fun setTaskReminderRepeat(@Header("Authorization") authorization: String,
        @Path("taskId") taskId: Int, @Body request: com.google.gson.JsonObject): GenericResponse

    @POST("v1/oauth/google/start")
    suspend fun startGoogleOAuth(
        @Header("Authorization") authorization: String,
        @Query("with_drive") withDrive: Boolean = false,
        @Query("with_write") withWrite: Boolean = true
    ): GoogleOAuthStartResponse

    @GET("v1/oauth/google/status")
    suspend fun getGoogleOAuthStatus(
        @Header("Authorization") authorization: String
    ): GoogleOAuthStatusResponse

    // Sonde publique d'une machine (Réglages → Machines) : aucun jeton
    // exigé côté serveur ; réponse minimale, aucun secret.
    @GET("v1/public/status")
    suspend fun getPublicStatus(): PublicStatusResponse

    // PC distant (phase 5) : appareils desktop appairés + ordres
    // chiffrés. L'exécution a lieu sur le PC après confirmation locale.
    @GET("v1/agent/devices")
    suspend fun getDesktopDevices(
        @Header("Authorization") authorization: String
    ): DesktopDevicesResponse

    @POST("v1/agent/devices/pair")
    suspend fun pairDesktopDevice(
        @Header("Authorization") authorization: String,
        @Body request: DesktopPairCodeRequest
    ): DesktopDevice

    @POST("v1/agent/devices/{deviceId}/revoke")
    suspend fun revokeDesktopDevice(
        @Header("Authorization") authorization: String,
        @Path("deviceId") deviceId: String
    ): GenericResponse

    @POST("v1/agent/device-orders")
    suspend fun createDesktopOrder(
        @Header("Authorization") authorization: String,
        @Body request: DesktopOrderCreateRequest
    ): DesktopOrderResponse

    @GET("v1/agent/device-orders/{orderId}")
    suspend fun getDesktopOrder(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: String
    ): DesktopOrderResponse

    @retrofit2.http.DELETE("v1/oauth/google/connection")
    suspend fun disconnectGoogleOAuth(
        @Header("Authorization") authorization: String
    ): GenericResponse

    @retrofit2.http.DELETE("v1/agent/connectors/google-drive/data")
    suspend fun purgeDriveData(
        @Header("Authorization") authorization: String
    ): GenericResponse

    @POST("v1/devices/push-token")
    suspend fun registerAgentPushToken(
        @Header("Authorization") authorization: String,
        @Body request: PushTokenRequest
    )

    @HTTP(method = "DELETE", path = "v1/devices/push-token", hasBody = true)
    suspend fun revokeAgentPushToken(
        @Header("Authorization") authorization: String,
        @Body request: PushTokenRequest
    )

    @GET("v1/agent/notifications")
    suspend fun getAgentNotifications(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 50
    ): AgentNotificationsResponse

    @POST("v1/agent/notifications/{notification_id}/ack")
    suspend fun acknowledgeAgentNotification(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("notification_id") notificationId: String
    ): GenericResponse

    @GET("v1/agent/proposals")
    suspend fun getAgentProposals(@Header("Authorization") authorization: String): AgentProposalsResponse

    // ─── AXON Framework ───
    @GET("v1/axon/proposals")
    suspend fun getAxonProposals(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 30,
        @Query("status_filter") statusFilter: String? = null
    ): AxonProposalsResponse

    @GET("v1/axon/proposals/{proposalId}")
    suspend fun getAxonProposal(
        @Header("Authorization") authorization: String,
        @Path("proposalId") proposalId: String
    ): AxonProposal

    @GET("v1/axon/types")
    suspend fun getAxonTypes(
        @Header("Authorization") authorization: String
    ): AxonTypesResponse

    @GET("v1/axon/types/{actionTypeId}/ui-schema")
    suspend fun getAxonUiSchema(
        @Header("Authorization") authorization: String,
        @Path("actionTypeId") actionTypeId: String
    ): AxonUiSchemaResponse

    @POST("v1/axon/proposals/{proposalId}/confirm")
    suspend fun confirmAxonProposal(
        @Header("Authorization") authorization: String,
        @Path("proposalId") proposalId: String,
        @Body request: AxonConfirmRequest
    ): AxonExecutionResult

    @POST("v1/axon/proposals/{proposalId}/dismiss")
    suspend fun dismissAxonProposal(
        @Header("Authorization") authorization: String,
        @Path("proposalId") proposalId: String
    ): GenericResponse

    @POST("v1/axon/proposals/{proposalId}/snooze")
    suspend fun snoozeAxonProposal(
        @Header("Authorization") authorization: String,
        @Path("proposalId") proposalId: String,
        @Body request: AxonSnoozeRequest
    ): GenericResponse

    @POST("v1/axon/proposals/{proposalId}/feedback")
    suspend fun feedbackAxonProposal(
        @Header("Authorization") authorization: String,
        @Path("proposalId") proposalId: String,
        @Body request: AxonFeedbackRequest
    ): GenericResponse

    @POST("v1/agent/proposals/{proposalId}/dismiss")
    suspend fun dismissAgentProposal(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String
    ): GenericResponse

    @POST("v1/agent/proposals/dismiss-all")
    suspend fun dismissAllAgentProposals(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Query("proposal_type") proposalType: String? = null
    ): DismissAllProposalsResponse

    @POST("v1/agent/proposals/{proposalId}/snooze")
    suspend fun snoozeAgentProposal(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String,
        @Body request: SnoozeProposalRequest
    ): GenericResponse

    @POST("v1/agent/proposals/{proposalId}/feedback")
    suspend fun feedbackAgentProposal(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String,
        @Body request: AgentProposalFeedbackRequest
    ): GenericResponse

    @POST("v1/agent/proposals/{proposalId}/local-triage")
    suspend fun recordLocalTriage(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String,
        @Body request: LocalTriageDecisionRequest
    ): GenericResponse

    @GET("v1/agent/email-candidates")
    suspend fun getEmailCandidates(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 20
    ): EmailCandidatesResponse

    @POST("v1/agent/email-candidates/{factId}/decision")
    suspend fun decideEmailCandidate(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("factId") factId: String,
        @Body request: EmailCandidateDecisionRequest
    ): GenericResponse

    @GET("v1/agent/metrics")
    suspend fun getAccountMetrics(
        @Header("Authorization") authorization: String,
        @Query("period_days") periodDays: Int = 30
    ): AccountMetricsResponse

    @GET("v1/agent/attention")
    suspend fun getAttentionSummary(
        @Header("Authorization") authorization: String,
        @Query("days") days: Int = 7
    ): AttentionSummaryResponse

    @POST("v1/agent/proposals/{proposalId}/actions")
    suspend fun applyProposalAction(
        @Header("Authorization") authorization: String,
        @Path("proposalId") proposalId: String,
        @Body request: ProposalActionRequest
    ): ProposalActionResult

    @GET("v1/agent/autonomy-report")
    suspend fun getAutonomyReport(
        @Header("Authorization") authorization: String
    ): AutonomyReportResponse

    @POST("v1/agent/notifications/{notificationId}/swipe")
    suspend fun recordNotificationSwipe(
        @Header("Authorization") authorization: String,
        @Path("notificationId") notificationId: String
    ): ProposalActionResult

    @GET("v1/agent/journal")
    suspend fun getAgentJournal(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 50
    ): AgentJournalResponse

    @GET("v1/agent/runs")
    suspend fun getAgentRuns(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 20
    ): AgentRunsResponse

    @POST("v1/agent/runs/{runId}/cancel")
    suspend fun cancelAgentRun(
        @Header("Authorization") authorization: String,
        @Path("runId") runId: String
    ): AgentRunCancelResponse

    @GET("v1/agent/email-intake/quarantine")
    suspend fun getEmailQuarantine(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 20
    ): EmailQuarantineResponse

    @POST("v1/agent/email-intake/quarantine/{quarantineId}/release")
    suspend fun releaseEmailQuarantine(
        @Header("Authorization") authorization: String,
        @Path("quarantineId") quarantineId: String
    ): Map<String, Any?>

    @DELETE("v1/agent/email-intake/quarantine/{quarantineId}")
    suspend fun discardEmailQuarantine(
        @Header("Authorization") authorization: String,
        @Path("quarantineId") quarantineId: String
    ): retrofit2.Response<Unit>

    @GET("v1/agent/soul")
    suspend fun getSoul(
        @Header("Authorization") authorization: String
    ): SoulResponse

    @PUT("v1/agent/soul")
    suspend fun updateSoul(
        @Header("Authorization") authorization: String,
        @Body request: SoulUpdateRequest
    ): SoulResponse

    @GET("v1/agent/identity")
    suspend fun getIdentity(
        @Header("Authorization") authorization: String
    ): IdentityResponse

    @PUT("v1/agent/identity")
    suspend fun updateIdentity(
        @Header("Authorization") authorization: String,
        @Body request: IdentityUpdateRequest
    ): IdentityResponse

    @PUT("v1/agent/identity/voice-catalog")
    suspend fun updateVoiceCatalog(
        @Header("Authorization") authorization: String,
        @Body request: VoiceCatalogUpdateRequest
    ): VoiceCatalogResponse

    @GET("v1/agent/provider-keys")
    suspend fun getProviderKeys(
        @Header("Authorization") authorization: String
    ): ProviderKeysResponse

    @PUT("v1/agent/provider-keys")
    suspend fun putProviderKey(
        @Header("Authorization") authorization: String,
        @Body request: ProviderKeyCreateRequest
    ): ProviderKeyCreateResponse

    @POST("v1/agent/provider-keys/test")
    suspend fun testProviderKey(
        @Header("Authorization") authorization: String,
        @Body request: ProviderKeyTestRequest
    ): ProviderKeyTestResponse

    @DELETE("v1/agent/provider-keys/{keyId}")
    suspend fun revokeProviderKey(
        @Header("Authorization") authorization: String,
        @Path("keyId") keyId: String
    )

    @GET("v1/agent/provider-keys/usage")
    suspend fun getByokUsage(
        @Header("Authorization") authorization: String
    ): ByokUsageSummary

    @GET("v1/agent/provider-keys/routing")
    suspend fun getByokRouting(
        @Header("Authorization") authorization: String
    ): ByokRoutingResponse

    @PUT("v1/agent/provider-keys/routing")
    suspend fun updateByokRouting(
        @Header("Authorization") authorization: String,
        @Body request: ByokRoutingUpdateRequest
    ): ByokRoutingResponse

    @GET("v1/agent/provider-keys/thread-provider")
    suspend fun getThreadProvider(
        @Header("Authorization") authorization: String,
        @Query("thread_id") threadId: String
    ): ThreadProviderResponse

    @PUT("v1/agent/provider-keys/thread-provider")
    suspend fun updateThreadProvider(
        @Header("Authorization") authorization: String,
        @Body request: ThreadProviderUpdateRequest
    ): ThreadProviderResponse

    @DELETE("v1/agent/provider-keys/thread-provider")
    suspend fun clearThreadProvider(
        @Header("Authorization") authorization: String,
        @Query("thread_id") threadId: String
    ): ThreadProviderResponse

    @POST("v1/agent/avatar/generate")
    suspend fun generateAvatar(
        @Header("Authorization") authorization: String,
        @Body request: AvatarGenerateRequest
    ): AvatarGenerateResponse

    @POST("v1/agent/avatar/variants")
    suspend fun generateAvatarVariants(
        @Header("Authorization") authorization: String,
        @Body request: AvatarVariantsRequest
    ): AvatarVariantsResponse

    @GET("v1/agent/avatar/content/{artifactId}")
    suspend fun getAvatarContent(
        @Header("Authorization") authorization: String,
        @Path("artifactId") artifactId: String
    ): AvatarContentResponse

    @GET("v1/agent/profile")
    suspend fun getWorkingProfile(
        @Header("Authorization") authorization: String
    ): WorkingProfileResponse

    @GET("v1/agent/feedback/summary")
    suspend fun getAgentFeedbackSummary(
        @Header("Authorization") authorization: String,
        @Query("period_days") periodDays: Int = 30
    ): AgentProposalFeedbackSummaryResponse

    @retrofit2.http.DELETE("v1/agent/feedback/summary")
    suspend fun clearAgentFeedbackSummary(@Header("Authorization") authorization: String): GenericResponse

    @POST("v1/agent/proposals/{proposalId}/confirm")
    suspend fun confirmAgentProposal(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String
    ): AgentActionConfirmResponse

    @POST("v1/agent/proposals/{proposalId}/undo")
    suspend fun undoAgentProposal(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String
    ): GenericResponse

    @POST("v1/agent/proposals/{proposalId}/prepare-event")
    suspend fun prepareCalendarEvent(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String,
        @Body request: PrepareCalendarEventRequest
    ): PrepareCalendarEventResponse

    @POST("v1/agent/proposals/{proposalId}/confirm-calendar")
    suspend fun confirmCalendarEvent(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("proposalId") proposalId: String
    ): AgentActionConfirmResponse

    @POST("v1/agent/proposals/prepare")
    suspend fun generateTaskSteps(
        @Header("Authorization") authorization: String,
        @Body request: GenerateTaskStepsRequest
    ): GenerateTaskStepsResponse

    @GET("v1/agent/situation-facts")
    suspend fun getSituationFacts(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 20
    ): SituationFactsResponse

    @GET("v1/agent/capture")
    suspend fun getCaptureItems(
        @Header("Authorization") authorization: String,
        @Query("status") status: String = "inbox",
        @Query("limit") limit: Int = 30
    ): CaptureItemsResponse

    @POST("v1/agent/capture")
    suspend fun createCaptureItem(
        @Header("Authorization") authorization: String,
        @Body request: CaptureCreateRequest
    ): CaptureCreateResponse

    @POST("v1/agent/capture/{itemId}/discard")
    suspend fun discardCaptureItem(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("itemId") itemId: String
    ): GenericResponse

    @POST("v1/agent/situation-facts")
    suspend fun createSituationFact(
        @Header("Authorization") authorization: String,
        @Body request: SituationFactCreateRequest
    ): Map<String, String>

    @HTTP(method = "DELETE", path = "v1/agent/situation-facts/{factId}")
    suspend fun deleteSituationFact(
        @Header("Authorization") authorization: String,
        @Path("factId") factId: String
    ): retrofit2.Response<Void>

    @POST("v1/agent/situation-facts/{factId}/confirm")
    suspend fun confirmSituationFact(
        @Header("Authorization") authorization: String,
        @Path("factId") factId: String
    ): GenericResponse

    @PATCH("v1/agent/situation-facts/{factId}")
    suspend fun updateSituationFact(
        @Header("Authorization") authorization: String,
        @Path("factId") factId: String,
        @Body request: SituationFactUpdateRequest
    ): GenericResponse

    @GET("v1/agent/drafts")
    suspend fun getWorkspaceDrafts(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 20
    ): WorkspaceDraftsResponse

    @GET("v1/agent/project-status")
    suspend fun getProjectStatus(
        @Header("Authorization") authorization: String,
        @Query("q") query: String
    ): ProjectStatusResponse

    @PATCH("v1/agent/drafts/{draftId}")
    suspend fun updateWorkspaceDraft(
        @Header("Authorization") authorization: String,
        @Path("draftId") draftId: String,
        @Body request: WorkspaceDraftUpdateRequest
    ): WorkspaceDraftResponse

    @Multipart
    @POST("v1/agent/artifacts")
    suspend fun uploadArtifact(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part
    ): ArtifactUploadResponse

    @GET("v1/agent/legal-acceptance")
    suspend fun getLegalAcceptance(
        @Header("Authorization") authorization: String
    ): LegalAcceptanceResponse

    @POST("v1/agent/legal-acceptance")
    suspend fun recordLegalAcceptance(
        @Header("Authorization") authorization: String,
        @Body request: LegalAcceptanceRequest
    ): LegalAcceptanceResponse

    @POST("chat/{requestId}/cancel")
    suspend fun cancelChatGeneration(
        @Header("Authorization") authorization: String,
        @Path("requestId") requestId: String
    ): CancelGenerationResponse

    @POST("v1/agent/drafts/{draftId}/confirm")
    suspend fun confirmWorkspaceDraft(
        @Header("Authorization") authorization: String,
        @Path("draftId") draftId: String
    ): GenericResponse

    @POST("v1/agent/drafts/{draftId}/discard")
    suspend fun discardWorkspaceDraft(
        @Header("Authorization") authorization: String,
        @Path("draftId") draftId: String
    ): GenericResponse

    @POST("v1/agent/drafts/{draftId}/create-gmail")
    suspend fun createGmailDraft(
        @Header("Authorization") authorization: String,
        @Path("draftId") draftId: String
    ): AgentActionConfirmResponse

    @POST("v1/agent/drafts/{draftId}/send")
    suspend fun sendGmailDraft(
        @Header("Authorization") authorization: String,
        @Path("draftId") draftId: String
    ): AgentActionConfirmResponse

    @GET("v1/agent/skills")
    suspend fun getUserSkills(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 30
    ): UserSkillsResponse

    @POST("v1/agent/skills")
    suspend fun createUserSkill(
        @Header("Authorization") authorization: String,
        @Body request: CreateSkillRequest
    ): UserSkillResponse

    @POST("v1/agent/skills/{skillId}/dry-run")
    suspend fun dryRunUserSkill(
        @Header("Authorization") authorization: String,
        @Path("skillId") skillId: String
    ): SkillDryRunResponse

    @POST("v1/agent/skills/{skillId}/status")
    suspend fun setUserSkillStatus(
        @Header("Authorization") authorization: String,
        @Path("skillId") skillId: String,
        @Body request: SkillStatusRequest
    ): UserSkillResponse

    @GET("v1/agent/skills/{skillId}/runs")
    suspend fun getUserSkillRuns(
        @Header("Authorization") authorization: String,
        @Path("skillId") skillId: String
    ): SkillRunsResponse

    @POST("v1/agent/skills/stop-all")
    suspend fun stopAllUserSkills(
        @Header("Authorization") authorization: String
    ): StopAllSkillsResponse

    @GET("v1/agent/web-watches")
    suspend fun getWebWatches(
        @Header("Authorization") authorization: String
    ): WebWatchesResponse

    @POST("v1/agent/web-watches")
    suspend fun createWebWatch(
        @Header("Authorization") authorization: String,
        @Body request: WebWatchCreateRequest
    ): WebWatchCreateResponse

    @PATCH("v1/agent/web-watches/{watchId}")
    suspend fun setWebWatchStatus(
        @Header("Authorization") authorization: String,
        @Path("watchId") watchId: String,
        @Body request: WebWatchStatusRequest
    ): WebWatchStatusResponse

    @DELETE("v1/agent/web-watches/{watchId}")
    suspend fun deleteWebWatch(
        @Header("Authorization") authorization: String,
        @Path("watchId") watchId: String
    ): GenericResponse

    @GET("v1/agent/monitors")
    suspend fun getMonitors(
        @Header("Authorization") authorization: String
    ): MonitorsResponse

    @POST("v1/agent/monitors")
    suspend fun createMonitor(
        @Header("Authorization") authorization: String,
        @Body request: MonitorCreateRequest
    ): MonitorResponse

    @PATCH("v1/agent/monitors/{monitorId}")
    suspend fun setMonitorStatus(
        @Header("Authorization") authorization: String,
        @Path("monitorId") monitorId: String,
        @Body request: MonitorStatusRequest
    ): GenericResponse

    @DELETE("v1/agent/monitors/{monitorId}")
    suspend fun deleteMonitor(
        @Header("Authorization") authorization: String,
        @Path("monitorId") monitorId: String
    ): GenericResponse

    @GET("v1/agent/follow-runs")
    suspend fun getFollowRuns(
        @Header("Authorization") authorization: String,
        @Query("kind") kind: String? = null,
        @Query("ref_id") refId: String? = null,
        @Query("limit") limit: Int = 50
    ): FollowRunsResponse

    @POST("v1/agent/history/claim")
    suspend fun claimHistory(
        @Header("Authorization") authorization: String,
        @Body request: HistoryClaimRequest
    ): HistoryClaimResponse

    @POST("v1/agent/follow-runs/run")
    suspend fun triggerFollowRun(
        @Header("Authorization") authorization: String,
        @Body request: FollowRunTriggerRequest
    ): FollowRunTriggerResponse

    @GET("v1/admin/status")
    suspend fun getAdminStatus(
        @Header("Authorization") authorization: String
    ): AdminStatusResponse

    @GET("v1/agent/mcp-servers")
    suspend fun listMcpServers(
        @Header("Authorization") authorization: String
    ): McpServersResponse

    @POST("v1/agent/mcp-servers/discover")
    suspend fun discoverMcpServer(
        @Header("Authorization") authorization: String,
        @Body request: Map<String, String?>
    ): McpDiscoverResponse

    @POST("v1/agent/mcp-servers")
    suspend fun registerMcpServer(
        @Header("Authorization") authorization: String,
        @Body request: McpRegisterRequest
    ): McpRegisterResponse

    @PATCH("v1/agent/mcp-servers/{serverId}")
    suspend fun setMcpServerStatus(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String,
        @Body request: McpStatusRequest
    ): GenericResponse

    @DELETE("v1/agent/mcp-servers/{serverId}")
    suspend fun deleteMcpServer(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String
    ): GenericResponse

    @PUT("v1/agent/mcp-servers/{serverId}/auth")
    suspend fun setMcpServerAuth(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String,
        @Body request: McpAuthRequest
    ): McpAuthResponse

    @DELETE("v1/agent/mcp-servers/{serverId}/auth")
    suspend fun clearMcpServerAuth(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String
    ): GenericResponse

    @POST("v1/agent/mcp-servers/{serverId}/oauth/start")
    suspend fun startMcpOAuth(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String
    ): McpOAuthStartResponse

    // Passerelle : capacités et vue agrégée des intégrations (P1/P4).
    @GET("v1/agent/capabilities")
    suspend fun getCapabilities(
        @Header("Authorization") authorization: String
    ): CapabilitiesResponse

    @GET("v1/agent/integrations")
    suspend fun getIntegrations(
        @Header("Authorization") authorization: String
    ): IntegrationsResponse

    @GET("v1/agent/integrations/catalog")
    suspend fun getIntegrationCatalog(
        @Header("Authorization") authorization: String
    ): IntegrationCatalogResponse

    // Consentement worker lecture seule par serveur (P4/P6). Idempotent.
    @PUT("v1/agent/mcp-servers/{serverId}/worker")
    suspend fun setMcpWorkerConsent(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String,
        @Body request: WorkerConsentRequest
    ): WorkerConsentResponse

    @DELETE("v1/agent/mcp-servers/{serverId}/worker")
    suspend fun revokeMcpWorkerConsent(
        @Header("Authorization") authorization: String,
        @Path("serverId") serverId: String
    ): GenericResponse

    @POST("v1/agent/day-plan/rebuild")
    suspend fun rebuildDayPlan(
        @Header("Authorization") authorization: String,
        @Body request: DayPlanRebuildRequest
    ): DayPlanRebuildResponse

    @POST("v1/agent/browse/open")
    suspend fun browseOpen(
        @Header("Authorization") authorization: String,
        @Body request: BrowseOpenRequest
    ): BrowserSnapshotResponse

    @POST("v1/agent/browse/act")
    suspend fun browseAct(
        @Header("Authorization") authorization: String,
        @Body request: BrowseActRequest
    ): BrowseActResponse

    @POST("v1/agent/browse/run")
    suspend fun browseRun(
        @Header("Authorization") authorization: String,
        @Body request: BrowseRunRequest
    ): BrowseRunResponse

    @POST("v1/agent/browse/mission")
    suspend fun browseMission(
        @Header("Authorization") authorization: String,
        @Body request: BrowseMissionRequest
    ): BrowseMissionResponse

    @GET("v1/agent/sandbox-domains")
    suspend fun getReadableSandboxDomains(
        @Header("Authorization") authorization: String
    ): SandboxDomainsResponse

    @POST("v1/agent/browse/assisted/open")
    suspend fun assistedOpen(
        @Header("Authorization") authorization: String,
        @Body request: AssistedOpenRequest
    ): BrowserSnapshotResponse

    @POST("v1/agent/browse/assisted/act")
    suspend fun assistedAct(
        @Header("Authorization") authorization: String,
        @Body request: AssistedActRequest
    ): BrowseActResponse

    @POST("v1/agent/browse/assisted/close")
    suspend fun assistedClose(
        @Header("Authorization") authorization: String
    ): GenericResponse

    @POST("v1/agent/browse/shot")
    suspend fun browseShot(
        @Header("Authorization") authorization: String,
        @Body request: BrowseShotRequest
    ): BrowseShotResponse

    @POST("v1/agent/browse/assisted/shot")
    suspend fun assistedShot(
        @Header("Authorization") authorization: String
    ): BrowseShotResponse

    @POST("v1/agent/browse/assisted/tap")
    suspend fun assistedTap(
        @Header("Authorization") authorization: String,
        @Body request: AssistedTapRequest
    ): AssistedTapResponse

    @POST("v1/agent/sandbox-check")
    suspend fun probeSandboxDomain(
        @Header("Authorization") authorization: String,
        @Body request: SandboxCheckRequest
    ): SandboxCheckResponse

    @POST("v1/admin/sandbox-domains")
    suspend fun addSandboxDomain(
        @Header("Authorization") authorization: String,
        @Body request: Map<String, String>
    ): AddSandboxDomainResponse

    @POST("v1/agent/threads/suggest-title")
    suspend fun suggestThreadTitle(
        @Header("Authorization") authorization: String,
        @Body request: SuggestThreadTitleRequest
    ): SuggestThreadTitleResponse

    @POST("v1/agent/responsibilities/suggest")
    suspend fun suggestResponsibility(
        @Header("Authorization") authorization: String,
        @Body request: SuggestResponsibilityRequest
    ): SuggestResponsibilityResponse

    @GET("v1/agent/settings")
    suspend fun getAgentSettings(
        @Header("Authorization") authorization: String
    ): AgentSettingsResponse

    @POST("v1/agent/feedback/rules/apply")
    suspend fun applyFeedbackRule(
        @Header("Authorization") authorization: String,
        @Body request: FeedbackRuleApplyRequest
    ): FeedbackRuleApplyResponse

    @POST("v1/agent/feedback/suggest-rule")
    suspend fun suggestFeedbackRule(
        @Header("Authorization") authorization: String
    ): FeedbackRuleSuggestResponse

    @GET("v1/account/usage")
    suspend fun getAccountUsage(
        @Header("Authorization") authorization: String
    ): UsageBudgetResponse

    @POST("v1/account/usage/ad-reward/nonce")
    suspend fun issueAdRewardNonce(
        @Header("Authorization") authorization: String
    ): AdRewardNonceResponse

    @POST("v1/account/usage/ad-reward/consume")
    suspend fun consumeAdReward(
        @Header("Authorization") authorization: String,
        @Body request: Map<String, String>
    ): AdRewardConsumeResponse

    @POST("v1/billing/google/verify")
    suspend fun verifyGooglePurchase(
        @Header("Authorization") authorization: String,
        @Body request: GooglePlayPurchaseRequest
    ): GooglePlayPurchaseResponse

    @PATCH("v1/agent/settings")
    suspend fun patchAgentSettings(
        @Header("Authorization") authorization: String,
        @Body request: AgentSettingsPatch
    ): AgentSettingsResponse

    // ──────────────────────────────────────────────────────────────────────
    // Rêve agent (Projet Abysses)
    // ──────────────────────────────────────────────────────────────────────

    @GET("v1/agent/dream/candidates")
    suspend fun getDreamCandidates(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 50,
        @Query("job_type") jobType: String? = null,
        @Query("cursor") cursor: String? = null
    ): DreamCandidatesResponse

    @GET("v1/agent/dream/compressions")
    suspend fun getDreamCompressions(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 20,
        @Query("cursor") cursor: String? = null
    ): DreamCompressionsResponse

    @GET("v1/agent/dream/hypotheses")
    suspend fun getDreamHypotheses(
        @Header("Authorization") authorization: String,
        @Query("status") status: String? = null,
        @Query("limit") limit: Int = 50,
        @Query("cursor") cursor: String? = null
    ): DreamHypothesesResponse

    @POST("v1/agent/dream/hypotheses/{hypothesis_id}/test")
    suspend fun testDreamHypothesis(
        @Header("Authorization") authorization: String,
        @Path("hypothesis_id") hypothesisId: String
    ): DreamHypothesis

    @POST("v1/agent/dream/hypotheses/{hypothesis_id}/adopt")
    suspend fun adoptDreamHypothesis(
        @Header("Authorization") authorization: String,
        @Path("hypothesis_id") hypothesisId: String
    ): DreamHypothesis

    @POST("v1/agent/dream/hypotheses/{hypothesis_id}/dismiss")
    suspend fun dismissDreamHypothesis(
        @Header("Authorization") authorization: String,
        @Path("hypothesis_id") hypothesisId: String
    ): DreamHypothesis

    @GET("v1/agent/dream/diary")
    suspend fun getDreamDiary(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 30,
        @Query("phase") phase: String? = null,
        @Query("cursor") cursor: String? = null
    ): DreamDiaryResponse

    @GET("v1/agent/dream/settings")
    suspend fun getDreamSettings(
        @Header("Authorization") authorization: String
    ): DreamSettingsResponse

    @PATCH("v1/agent/dream/settings")
    suspend fun patchDreamSettings(
        @Header("Authorization") authorization: String,
        @Body request: DreamSettingsPatch
    ): DreamSettingsResponse

    @POST("tools/execute")
    suspend fun executeBackendTool(@Body request: BackendToolRequest): BackendToolResponse

    @POST("chat")
    suspend fun sendMessage(@Body request: ChatRequest): ChatResponse

    @POST("anticipate")
    suspend fun anticipate(@Body request: ChatRequest): AnticipateResponse

    @GET("modes/{user_id}")
    suspend fun getModes(@Path("user_id") userId: String): ModeResponse

    @POST("modes/{user_id}")
    suspend fun createMode(@Path("user_id") userId: String, @Body mode: ModeRequest): ChatResponse

    @POST("modes/{user_id}/delete")
    suspend fun deleteMode(@Path("user_id") userId: String, @Body body: Map<String, String>): ChatResponse





    @GET("threads")
    suspend fun getThreads(@Query("user_id") userId: String): ThreadResponse

    @GET("v1/history/threads")
    suspend fun getOwnThreads(@Header("Authorization") authorization: String): ThreadResponse

    @DELETE("v1/history/{thread_id}")
    suspend fun deleteOwnThread(
        @Header("Authorization") authorization: String,
        @Path("thread_id") threadId: String
    ): GenericResponse

    @POST("v1/history/{thread_id}/restore")
    suspend fun restoreOwnThread(
        @Header("Authorization") authorization: String,
        @Path("thread_id") threadId: String
    ): GenericResponse

    @GET("notifications")
    suspend fun getNotifications(
        @Query("user_id") userId: String,
        @Query("timezone") timezone: String? = TimeZone.getDefault().id,
        @Query("local_time") localTime: String? = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(
            Date()
        )
    ): NotificationResponse

    @POST("notifications/clear")
    suspend fun clearNotifications(@Query("user_id") userId: String): GenericResponse



    @GET("history/{thread_id}")
    suspend fun getHistory(
        @Path("thread_id") threadId: String,
        @Query("user_id") userId: String,
        @Query("timezone") timezone: String? = TimeZone.getDefault().id
    ): HistoryResponse

    @GET("v1/history/{thread_id}")
    suspend fun getOwnHistory(
        @Header("Authorization") authorization: String,
        @Path("thread_id") threadId: String,
        @Query("limit") limit: Int = 200
    ): HistoryResponse

    @POST("v1/agent/proactive-messages/{proactive_id}/read")
    suspend fun markOwnProactiveMessageRead(
        @Header("Authorization") authorization: String,
        @Path("proactive_id") proactiveId: String,
        @Body body: Map<String, String>
    ): GenericResponse

    @GET("memory/{user_id}")
    suspend fun getMemory(@Path("user_id") userId: String): MemoryResponse


    @POST("memory/delete")
    suspend fun deleteMemoryFact(@Body request: DeleteMemoryRequest): GenericResponse

    @POST("memory/{fact_id}/update")
    suspend fun updateMemoryFact(
        @Header("Authorization") authorization: String,
        @Path("fact_id") factId: String,
        @Body request: UpdateMemoryRequest
    ): GenericResponse


    @GET("preferences/{user_id}")
    suspend fun getPreferences(@Path("user_id") userId: String): PreferencesResponse

    @POST("preferences/{user_id}")
    suspend fun setPreference(
        @Path("user_id") userId: String,
        @Body request: SetPreferenceRequest
    ): GenericResponse

    @GET("tasks/{user_id}")
    suspend fun getTasks(@Path("user_id") userId: String): TaskResponse

    @POST("tasks/{user_id}")
    suspend fun addTask(@Path("user_id") userId: String, @Body task: TaskRequest): GenericResponse

    @POST("tasks/{user_id}/delete")
    suspend fun deleteTask(@Path("user_id") userId: String, @Body body: TaskIdRequest): GenericResponse

    @retrofit2.http.DELETE("v1/tasks/{taskId}")
    suspend fun deleteOwnedTask(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("taskId") taskId: Int
    ): GenericResponse

    @POST("tasks/{user_id}/complete")
    suspend fun completeTask(@Path("user_id") userId: String, @Body body: TaskIdRequest): GenericResponse

    @POST("tasks/{user_id}/reopen")
    suspend fun reopenTask(@Path("user_id") userId: String, @Body body: TaskIdRequest): GenericResponse

    @POST("chat/stream")
    @retrofit2.http.Streaming
    suspend fun streamMessage(@Body request: ChatRequest): okhttp3.ResponseBody

    @POST("chat/{user_id}/delete")
    suspend fun deleteMessage(@Path("user_id") userId: String, @Body body: Map<String, String?>): GenericResponse

    @POST("chat/{user_id}/restore")
    suspend fun restoreMessage(@Path("user_id") userId: String, @Body body: Map<String, String?>): GenericResponse

    @POST("chat/{user_id}/clear")
    suspend fun clearThread(@Path("user_id") userId: String, @Body body: Map<String, String>): GenericResponse
}

// ------------------------------------------------------------------
// Projet Board : onboarding + fiche declaree (B9).
// Toutes les routes sont owner-scopes : le user_id est derive du jeton
// cote serveur, jamais envoye par le client.
// ------------------------------------------------------------------

data class OnboardingAnswerRequest(
    val question_id: String,
    val question_version: Int,
    val answer: Any
)

data class OnboardingCompleteRequest(
    val revision: Int? = null
)

data class OnboardingPermissionRequest(
    val permission_id: String,
    val status: String
)

/** Statut d'une permission tel que renvoye par `/v1/onboarding/permissions`. */
data class OnboardingPermissionState(
    val permission_id: String,
    val status: String,
    val granted_at: String? = null,
    val updated_at: String? = null,
)

data class OnboardingPermissionsResponse(
    val permissions: List<OnboardingPermissionState>
)

data class DeclaredProfilePatch(
    val profile: Map<String, Any>
)

interface AxonysOnboardingApi {
    @GET("v1/onboarding")
    suspend fun getOnboardingState(@Header("Authorization") authorization: String): Map<String, Any?>

    @PUT("v1/onboarding/answers/{questionId}")
    suspend fun putOnboardingAnswer(
        @Header("Authorization") authorization: String,
        @Path("questionId") questionId: String,
        @Body request: OnboardingAnswerRequest
    ): Map<String, Any?>

    @POST("v1/onboarding/complete")
    suspend fun completeOnboarding(
        @Header("Authorization") authorization: String,
        @Body request: OnboardingCompleteRequest
    ): Map<String, Any?>

    @POST("v1/onboarding/skip")
    suspend fun skipOnboarding(@Header("Authorization") authorization: String): Map<String, Any?>

    @POST("v1/onboarding/reset")
    suspend fun resetOnboarding(@Header("Authorization") authorization: String): Map<String, Any?>

    @GET("v1/profile")
    suspend fun getDeclaredProfile(@Header("Authorization") authorization: String): Map<String, Any?>

    @PATCH("v1/profile")
    suspend fun patchDeclaredProfile(
        @Header("Authorization") authorization: String,
        @Body request: DeclaredProfilePatch
    ): Map<String, Any?>

    @retrofit2.http.DELETE("v1/profile")
    suspend fun deleteDeclaredProfile(@Header("Authorization") authorization: String): retrofit2.Response<Void>

    @GET("v1/onboarding/permissions")
    suspend fun getOnboardingPermissions(@Header("Authorization") authorization: String): OnboardingPermissionsResponse

    @POST("v1/onboarding/permissions")
    suspend fun putOnboardingPermission(
        @Header("Authorization") authorization: String,
        @Body request: OnboardingPermissionRequest
    ): Map<String, Any?>
}


// Singleton pour fournir l'API
object AxonysApiClient {
    private const val FALLBACK_SERVER_URL = "https://axonysai.duckdns.org/"

    /**
     * The FastAPI service is mounted at the host root. Retrofit requires a
     * trailing slash, while older settings sometimes contained `/api`.
     */
    fun normalizeBaseUrl(value: String): String {
        val raw = value.trim().ifBlank { FALLBACK_SERVER_URL }
        val withoutApi = raw.removeSuffix("/api/").removeSuffix("/api")
        val parsed = Uri.parse(withoutApi)
        if (parsed.scheme !in setOf("http", "https") || parsed.host.isNullOrBlank()) {
            return FALLBACK_SERVER_URL
        }
        return if (withoutApi.endsWith("/")) withoutApi else "$withoutApi/"
    }

    private var dynamicBaseUrl: String = normalizeBaseUrl(BuildConfig.DEFAULT_SERVER_URL)

    fun initialize(context: android.content.Context) {
        // Kept for API compatibility; interceptors now use cached token (non-blocking)
    }

    fun setBaseUrl(newUrl: String) {
        val cleanUrl = normalizeBaseUrl(newUrl)
        dynamicBaseUrl = cleanUrl
        _apiService = createService(cleanUrl)
    }

    private fun streamingClient(): okhttp3.OkHttpClient = okhttp3.OkHttpClient.Builder()
        .addInterceptor(AxonysAuthInterceptor {
            AuthManager.getCachedIdentityToken()
        })
        .connectTimeout(300, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    // Appels courts (listes, fils, préférences, tâches) : 30 s max au lieu
    // de 300 s — fini l'interface pendue plusieurs minutes sur serveur bloqué.
    // Le flux SSE/chat garde le client long ; sans callTimeout global qui
    // tuerait un stream légitime au bout de 600 s.
    private val shortClient: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .addInterceptor(AxonysAuthInterceptor {
                AuthManager.getCachedIdentityToken()
            })
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .build()
    }

    private val okHttpClient = streamingClient()

    fun newShortLivedService(url: String = dynamicBaseUrl): AxonysApiService {
        return Retrofit.Builder()
            .baseUrl(url)
            .client(shortClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(AxonysApiService::class.java)
    }

    private fun createService(url: String): AxonysApiService {
        return Retrofit.Builder()
            .baseUrl(url)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(AxonysApiService::class.java)
    }

    /** Crée un service Retrofit pour n'importe quelle interface (utilisé par le module axon). */
    fun <T> createService(serviceClass: Class<T>): T {
        return Retrofit.Builder()
            .baseUrl(dynamicBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(serviceClass)
    }

    private var _apiService: AxonysApiService? = null
    val apiService: AxonysApiService
        get() {
            if (_apiService == null) {
                _apiService = createService(dynamicBaseUrl)
            }
            return _apiService!!
        }

    private var _onboardingService: AxonysOnboardingApi? = null
    val onboardingService: AxonysOnboardingApi
        get() {
            if (_onboardingService == null) {
                _onboardingService = Retrofit.Builder()
                    .baseUrl(dynamicBaseUrl)
                    .client(shortClient)
                    .addConverterFactory(GsonConverterFactory.create())
                    .build()
                    .create(AxonysOnboardingApi::class.java)
            }
            return _onboardingService!!
        }

    val githubService: GithubApiService by lazy {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(GithubApiService::class.java)
    }
}
