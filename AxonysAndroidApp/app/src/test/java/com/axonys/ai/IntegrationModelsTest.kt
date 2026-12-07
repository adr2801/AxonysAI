package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class IntegrationModelsTest {

    @Test
    fun integrationStatusLabels() {
        assertEquals("Connecté", integrationStatusLabel("connected"))
        assertEquals("À connecter", integrationStatusLabel("pending"))
        assertEquals("En pause", integrationStatusLabel("paused"))
        assertEquals("Erreur", integrationStatusLabel("error"))
        assertEquals("Déconnecté", integrationStatusLabel("disconnected"))
        assertEquals("inconnu", integrationStatusLabel("inconnu"))
    }

    @Test
    fun integrationAuthTypeLabels() {
        assertEquals("OAuth navigateur", integrationAuthTypeLabel("oauth"))
        assertEquals("Clé Bearer", integrationAuthTypeLabel("bearer"))
        assertEquals("Aucune", integrationAuthTypeLabel("none"))
        assertEquals("autre", integrationAuthTypeLabel("autre"))
    }

    @Test
    fun integrationItemSerializesRoundTrip() {
        val item = IntegrationItem(
            id = "srv-1",
            kind = "mcp",
            name = "Sentry",
            status = "connected",
            auth_type = "bearer",
            tool_count = 2,
            connected = true,
            worker_enabled = true,
            last_call_at = "2026-10-28T10:00:00Z",
            last_error = null,
            action_required = false,
            catalog_entry = mapOf("tools" to listOf("list-issues", "get-event"))
        )
        val json = Gson().toJson(item)
        val restored = Gson().fromJson(json, IntegrationItem::class.java)
        assertEquals(item.id, restored.id)
        assertEquals(item.name, restored.name)
        assertEquals(item.status, restored.status)
        assertEquals(item.auth_type, restored.auth_type)
        assertEquals(item.tool_count, restored.tool_count)
        assertEquals(item.connected, restored.connected)
        assertEquals(item.worker_enabled, restored.worker_enabled)
        assertEquals(item.last_call_at, restored.last_call_at)
        assertEquals(item.action_required, restored.action_required)
    }

    @Test
    fun workerConsentRequestSerializesRoundTrip() {
        val req = WorkerConsentRequest(tools = listOf("list-issues", "get-event"))
        val json = Gson().toJson(req)
        val restored = Gson().fromJson(json, WorkerConsentRequest::class.java)
        assertEquals(listOf("list-issues", "get-event"), restored.tools)
    }

    @Test
    fun workerConsentResponseSerializesRoundTrip() {
        val resp = WorkerConsentResponse(
            serverId = "srv-1",
            status = "granted",
            tools = listOf("list-issues"),
            consentedAt = "2026-10-28T10:00:00Z"
        )
        val json = Gson().toJson(resp)
        val restored = Gson().fromJson(json, WorkerConsentResponse::class.java)
        assertEquals(resp.serverId, restored.serverId)
        assertEquals(resp.status, restored.status)
        assertEquals(resp.tools, restored.tools)
        assertEquals(resp.consentedAt, restored.consentedAt)
    }
}
