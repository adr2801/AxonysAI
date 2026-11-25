package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TriageModelTest {

    private fun features(title: String, source: String = "gmail") =
        TriageModel.featurize(title, source, "", 9, 2)

    @Test
    fun featuresAreDeterministicAndBounded() {
        val first = features("Relire le contrat de prestation")
        val second = features("Relire le contrat de prestation")
        assertEquals(TriageModel.DIM, first.size)
        assertTrue(first.contentEquals(second))
    }

    @Test
    fun labelsSeparateUsefulFromNoiseAndSkipTiming() {
        assertEquals(1, TriageModel.labelOf("useful"))
        assertEquals(0, TriageModel.labelOf("irrelevant"))
        assertEquals(0, TriageModel.labelOf("wrong_urgency"))
        assertNull(TriageModel.labelOf("too_early"))
        assertNull(TriageModel.labelOf("unknown_label"))
    }

    @Test
    fun trainingSeparatesUsefulFromNewsletters() {
        val samples = mutableListOf<Pair<FloatArray, Int>>()
        repeat(12) {
            samples += features("Relire le contrat client $it") to 1
            samples += features("Préparer la réunion d'équipe $it") to 1
            samples += features("Newsletter promo du jour $it") to 0
            samples += features("Bon plan shopping privé $it") to 0
        }
        val weights = TriageModel.train(samples)
        assertTrue("accuracy=${weights.accuracy}", weights.accuracy >= 0.9f)
        val useful = TriageModel.predict(weights, features("Relire le dossier"))
        val noise = TriageModel.predict(weights, features("Promo newsletter"))
        assertTrue("useful=$useful noise=$noise", useful > noise)
    }

    @Test
    fun weightsRoundTripThroughJson() {
        val samples = listOf(features("Contrat à relire") to 1, features("Promo du jour") to 0)
        val weights = TriageModel.train(samples, epochs = 10)
        val restored = TriageModel.fromJson(TriageModel.toJson(weights))
        assertNotNull(restored)
        assertEquals(weights.w, requireNotNull(restored).w)
        assertNull(TriageModel.fromJson(null))
        assertNull(TriageModel.fromJson("pas du json"))
        assertNull(TriageModel.fromJson("""{"w":[1.0],"b":0.0}"""))
    }
}
