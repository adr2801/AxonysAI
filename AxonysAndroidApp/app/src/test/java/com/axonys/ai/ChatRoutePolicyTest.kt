package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRoutePolicyTest {
    @Test
    fun routesExplicitYearQuestionsToCloudEvenWhenMlpSaysSimple() {
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("La coupe du monde 2026", mlpDecision = false))
    }

    @Test
    fun routesVolatileTopicsToCloudEvenWhenMlpSaysSimple() {
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Qui est le pape actuellement ?", mlpDecision = false))
    }

    @Test
    fun routesExplicitAnalysisRequestsToCloudEvenWhenMlpSaysSimple() {
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Compare ces deux solutions en détail.", mlpDecision = false))
    }

    @Test
    fun keepsTimelessQuestionsOnTheLocalRouteWhenMlpSaysSimple() {
        assertFalse(ChatRoutePolicy.shouldRouteToCloud("Explique le principe de la gravité.", mlpDecision = false))
    }

    @Test
    fun preservesMlpCloudDecisionForOtherRequests() {
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Bonjour", mlpDecision = true))
    }

    @Test
    fun routesActionRequestsToCloudSoTheFullToolRegistryIsAvailable() {
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Ajoute une tâche pour appeler Paul demain.", mlpDecision = false))
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Envoie un mail à Marie pour confirmer.", mlpDecision = false))
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Quels sont mes rendez-vous cette semaine ?", mlpDecision = false))
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Cherche le document du projet dans Drive.", mlpDecision = false))
    }

    @Test
    fun routesAttachedImagesToCloudBecauseLocalModelIsTextOnly() {
        // Le modèle local ne reçoit pas l'image : sans ce routage, il répond
        // comme s'il la voyait. En ligne, l'image part au cloud.
        assertTrue(ChatRoutePolicy.shouldRouteToCloud("Dis-moi ce que c'est", mlpDecision = false, hasImage = true))
        assertFalse(ChatRoutePolicy.shouldRouteToCloud("Dis-moi ce que c'est", mlpDecision = false))
    }

    @Test
    fun keepsPlainConversationLocalWhenNoToolIsNeeded() {
        assertFalse(ChatRoutePolicy.shouldRouteToCloud("Je suis fatigué ce matin.", mlpDecision = false))
        assertFalse(ChatRoutePolicy.shouldRouteToCloud("Explique la différence entre un trou noir et une étoile.", mlpDecision = false))
    }
}