package com.axonys.ai

import com.google.gson.Gson
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Mini-modèle on-device urgent/utile (régression logistique, ~100 paramètres).
 *
 * - Entraîné UNIQUEMENT sur les retours de ce compte (jamais partagé, jamais envoyé).
 * - Ne bloque rien : il ne fait que trier les cartes de propositions.
 * - Cold start : moins de 30 échantillons (ou pas de modèle) = ordre serveur.
 * - Pur et déterministe (pas de shuffle) : testé en JVM, zéro dépendance Android.
 */
object TriageModel {
    const val WORD_BUCKETS = 64
    const val DOMAIN_BUCKETS = 16
    const val SOURCE_SLOTS = 8
    const val DIM = WORD_BUCKETS + SOURCE_SLOTS + DOMAIN_BUCKETS + 4 + 2 + 1
    const val MIN_SAMPLES = 30
    const val MIN_CLASS_SAMPLES = 5

    private val sourceKeywords = listOf(
        "gmail" to 0, "mail" to 0,
        "calendar" to 1,
        "task" to 2, "axonys" to 2,
        "drive" to 3,
        "skill" to 4,
        "brief" to 5, "morning" to 5
    )

    data class Weights(
        val w: List<Float> = List(DIM) { 0f },
        val b: Float = 0f,
        val accuracy: Float = 0f,
        val trainedAt: Long = 0L,
        val samples: Int = 0
    )

    /** 1 = utile, 0 = inutile. `too_early` (timing, pas pertinence) est exclu. */
    fun labelOf(feedbackLabel: String): Int? = when (feedbackLabel) {
        "useful" -> 1
        "irrelevant", "already_done", "wrong_source", "wrong_urgency" -> 0
        else -> null
    }

    fun featurize(
        title: String,
        source: String,
        senderDomain: String,
        hourOfDay: Int,
        dayOfWeek: Int
    ): FloatArray {
        val x = FloatArray(DIM)
        // Sac de mots haché (titre uniquement, jamais le corps).
        var wordCount = 0
        title.lowercase().split(Regex("[^a-zà-ÿ0-9]+")).forEach { token ->
            if (token.length >= 3) {
                val bucket = (token.hashCode() and 0x7fffffff) % WORD_BUCKETS
                x[bucket] += 1f
                wordCount++
            }
        }
        if (wordCount > 0) {
            val norm = sqrt(wordCount.toFloat())
            for (i in 0 until WORD_BUCKETS) x[i] /= norm
        }
        // Source : premier mot-clé trouvé, sinon slot 7 (« autre »).
        val loweredSource = source.lowercase()
        val slot = sourceKeywords.firstOrNull { loweredSource.contains(it.first) }?.second ?: 7
        x[WORD_BUCKETS + slot] = 1f
        // Domaine expéditeur haché.
        if (senderDomain.isNotBlank()) {
            val bucket = WORD_BUCKETS + SOURCE_SLOTS +
                ((senderDomain.lowercase().hashCode() and 0x7fffffff) % DOMAIN_BUCKETS)
            x[bucket] = 1f
        }
        // Moment : nuit/matin/après-midi/soir + semaine/week-end + longueur.
        val base = WORD_BUCKETS + SOURCE_SLOTS + DOMAIN_BUCKETS
        x[base + when (hourOfDay) {
            in 0..6 -> 0
            in 7..12 -> 1
            in 13..18 -> 2
            else -> 3
        }] = 1f
        x[base + 4 + if (dayOfWeek == 1 || dayOfWeek == 7) 1 else 0] = 1f
        x[base + 6] = (title.length.coerceAtMost(160) / 160f)
        return x
    }

    fun train(
        samples: List<Pair<FloatArray, Int>>,
        epochs: Int = 200,
        learningRate: Float = 0.5f,
        l2: Float = 0.001f
    ): Weights {
        require(samples.isNotEmpty())
        val w = FloatArray(DIM)
        var b = 0f
        val n = samples.size.toFloat()
        repeat(epochs) {
            val gradW = FloatArray(DIM)
            var gradB = 0f
            for ((x, y) in samples) {
                var z = b
                for (i in 0 until DIM) z += w[i] * x[i]
                val error = ((1f / (1f + exp(-z))) - y) / n
                for (i in 0 until DIM) gradW[i] += error * x[i]
                gradB += error
            }
            for (i in 0 until DIM) w[i] -= learningRate * (gradW[i] + l2 * w[i])
            b -= learningRate * gradB
        }
        var correct = 0
        for ((x, y) in samples) {
            var z = b
            for (i in 0 until DIM) z += w[i] * x[i]
            val predicted = (1f / (1f + exp(-z))) >= 0.5f
            if (predicted == (y == 1)) correct++
        }
        return Weights(
            w = w.toList(),
            b = b,
            accuracy = correct / n,
            trainedAt = System.currentTimeMillis(),
            samples = samples.size
        )
    }

    fun predict(weights: Weights, x: FloatArray): Float {
        require(x.size == DIM && weights.w.size == DIM)
        var z = weights.b
        for (i in 0 until DIM) z += weights.w[i] * x[i]
        return (1f / (1f + exp(-z))).coerceIn(0f, 1f)
    }

    fun toJson(weights: Weights): String = Gson().toJson(weights)

    fun fromJson(raw: String?): Weights? {
        if (raw.isNullOrBlank()) return null
        return try {
            val parsed = Gson().fromJson(raw, Weights::class.java)
            if (parsed.w.size == DIM) parsed else null
        } catch (_: Exception) {
            null
        }
    }
}
