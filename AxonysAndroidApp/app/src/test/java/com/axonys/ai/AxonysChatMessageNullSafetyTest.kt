package com.axonys.ai

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AxonysChatMessageNullSafetyTest {

    @Test
    fun legacyJsonWithoutNewFieldsDoesNotThrowOnHashCodeOrEquals() {
        val legacyJson = """[{"text":"Bonjour","isUser":true}]"""
        val type = object : TypeToken<List<AxonysChatMessage>>() {}.type
        val messages: List<AxonysChatMessage> = Gson().fromJson(legacyJson, type)

        assertNotNull(messages)
        assertEquals(1, messages.size)

        val msg = messages.first()

        val hash = msg.hashCode()
        assertTrue(hash != 0)

        assertTrue(msg == msg)

        val cleanMsg = msg.sanitize()
        assertEquals("Bonjour", cleanMsg.text)
        assertNotNull(cleanMsg.agentProposalArguments)
        assertNotNull(cleanMsg.id)
        assertTrue(cleanMsg.hashCode() != 0)
    }

    @Test
    fun legacyTaskItemWithoutLocalIdDoesNotThrowOnHashCode() {
        val json = """[{"name":"Faire les courses","urgency":5,"importance":5}]"""
        val type = object : TypeToken<List<TaskItem>>() {}.type
        val tasks: List<TaskItem> = Gson().fromJson(json, type)

        assertNotNull(tasks)
        val task = tasks.first()

        val hash = task.hashCode()
        assertTrue(hash != 0)

        val cleanTask = task.sanitize()
        assertNotNull(cleanTask.localId)
        assertEquals("Faire les courses", cleanTask.name)
    }
}
