package com.axonys.ai

import android.content.Context
import android.util.Log
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

class MlpPrioriseur(context: Context) {

    private data class Weights(
        val w1: Array<DoubleArray>,
        val w2: Array<DoubleArray>,
        val b1: DoubleArray,
        val b2: Double
    )

    private val weights = loadWeights(context)

    private fun loadWeights(context: Context): Weights {
        return try {
            val json = context.assets.open("mlp_prioritizer_weights.json").bufferedReader().use { JSONObject(it.readText()) }
            val w1 = json.getJSONArray("w1").let { matrix ->
                Array(matrix.length()) { row ->
                    val values = matrix.getJSONArray(row)
                    DoubleArray(values.length()) { column -> values.getDouble(column) }
                }
            }
            val w2 = json.getJSONArray("w2").let { matrix ->
                Array(matrix.length()) { row ->
                    val values = matrix.getJSONArray(row)
                    DoubleArray(values.length()) { column -> values.getDouble(column) }
                }
            }
            val b1Array = json.getJSONArray("b1")
            val b1 = DoubleArray(b1Array.length()) { index -> b1Array.getDouble(index) }
            val b2Array = json.getJSONArray("b2")
            require(w1.size == 5 && w1.all { it.size == 16 }) { "Invalid priorizer hidden-layer dimensions" }
            require(w2.size == 16 && w2.all { it.size == 1 }) { "Invalid priorizer output-layer dimensions" }
            require(b1.size == 16 && b2Array.length() == 1) { "Invalid priorizer bias dimensions" }
            Weights(w1, w2, b1, b2Array.getDouble(0))
        } catch (e: java.io.IOException) {
            Log.e("MlpPrioriseur", "Erreur lecture fichier poids MLP: ${e.message}")
            Weights(
                w1 = Array(5) { DoubleArray(16) },
                w2 = Array(16) { DoubleArray(1) },
                b1 = DoubleArray(16),
                b2 = 0.0
            )
        } catch (e: org.json.JSONException) {
            Log.e("MlpPrioriseur", "Erreur parsing JSON poids MLP: ${e.message}")
            Weights(
                w1 = Array(5) { DoubleArray(16) },
                w2 = Array(16) { DoubleArray(1) },
                b1 = DoubleArray(16),
                b2 = 0.0
            )
        } catch (e: Exception) {
            Log.e("MlpPrioriseur", "Erreur inattendue chargement poids MLP: ${e.message}")
            Weights(
                w1 = Array(5) { DoubleArray(16) },
                w2 = Array(16) { DoubleArray(1) },
                b1 = DoubleArray(16),
                b2 = 0.0
            )
        }
    }

    private fun sigmoid(x: Double): Double {
        val clipped = max(-500.0, min(500.0, x))
        return 1.0 / (1.0 + exp(-clipped))
    }

    fun forward(urgency: Double, importance: Double, duration: Double, envy: Double, energy: Double): Double {
        val rawInput = doubleArrayOf(urgency, importance, duration, envy, energy)
        if (!rawInput.all { it.isFinite() }) return 0.5
        val input = rawInput.map { it.coerceIn(0.0, 10.0) / 10.0 }.toDoubleArray()

        val hiddenLayerSize = weights.w1.getOrNull(0)?.size ?: 16
        val z1 = DoubleArray(hiddenLayerSize)
        val a1 = DoubleArray(hiddenLayerSize)

        for (j in 0 until hiddenLayerSize) {
            var sum = 0.0
            for (i in input.indices) {
                if (i < weights.w1.size && j < weights.w1[i].size) {
                    sum += input[i] * weights.w1[i][j]
                }
            }
            val b1Val = if (j < weights.b1.size) weights.b1[j] else 0.0
            z1[j] = sum + b1Val
            a1[j] = sigmoid(z1[j])
        }

        var z2 = 0.0
        for (j in 0 until hiddenLayerSize) {
            if (j < weights.w2.size && weights.w2[j].isNotEmpty()) {
                z2 += a1[j] * weights.w2[j][0]
            }
        }
        z2 += weights.b2

        return sigmoid(z2)
    }
}
