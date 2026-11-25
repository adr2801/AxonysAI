package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SituationFactConfirmationTest {

    @Test
    fun legacyFactWithoutStatusDefaultsToActive() {
        val json = """{"id":"f1","entity_type":"person","title":"Marc","content":"Contact","source":"user_input"}"""
        val fact = Gson().fromJson(json, SituationFactItem::class.java)
        assertNull(fact.status)
        assertEquals("active", fact.effectiveStatus())
        assertNull(fact.confirmed_at)
    }

    @Test
    fun confirmedFactKeepsStatusAndTimestamp() {
        val json = """{"id":"f2","entity_type":"commitment","title":"Promesse","content":"Détails",
            "source":"gmail","status":"confirmed","confirmed_at":"2026-10-03T10:00:00Z"}"""
        val fact = Gson().fromJson(json, SituationFactItem::class.java)
        assertEquals("confirmed", fact.effectiveStatus())
        assertEquals(true, fact.isConfirmed())
        assertEquals("2026-10-03T10:00:00Z", fact.confirmed_at)
    }
}
