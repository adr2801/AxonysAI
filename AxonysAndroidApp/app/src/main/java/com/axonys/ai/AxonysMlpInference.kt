package com.axonys.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.exp

data class AxonysMlpOutput(
    val shouldAnticipate: Boolean,
    val anticipateProbability: Float,
    val xrMode: Int,
    val isComplex: Boolean,
    val complexProbability: Float,
    val pulseRate: Float,
    val glowIntensity: Float
)

class AxonysMlpInference(context: Context, private val jsonFileName: String = "mlp_weights.json") {

    private val appContext = context.applicationContext
    private val weights = mutableListOf<Array<FloatArray>>()
    private val biases = mutableListOf<FloatArray>()
    private var mean: FloatArray? = null
    private var std: FloatArray? = null
    
    @Volatile
    private var isLoaded = false
    @Volatile
    private var isLoading = false
    private val loadScope = CoroutineScope(Dispatchers.IO)

    fun loadModelSync(ctx: Context = appContext) {
        if (isLoaded || isLoading) return
        synchronized(this) {
            if (isLoaded || isLoading) return
            isLoading = true
            try {
                val jsonString = ctx.assets.open(jsonFileName).bufferedReader().use { it.readText() }
                val json = JSONObject(jsonString)

                val meanJson = json.getJSONArray("mean")
                val stdJson = json.getJSONArray("std")
                mean = FloatArray(meanJson.length()) { meanJson.getDouble(it).toFloat() }
                std = FloatArray(stdJson.length()) { stdJson.getDouble(it).toFloat() }

                weights.clear()
                biases.clear()
                var layerIndex = 0
                while (json.has("W$layerIndex")) {
                    val wJson = json.getJSONArray("W$layerIndex")
                    val bJson = json.getJSONArray("B$layerIndex")
                    val rows = wJson.length()
                    val cols = wJson.getJSONArray(0).length()
                    val wMatrix = Array(rows) { r ->
                        val rowArray = wJson.getJSONArray(r)
                        FloatArray(cols) { c -> rowArray.getDouble(c).toFloat() }
                    }
                    val bArray = FloatArray(bJson.length()) { bJson.getDouble(it).toFloat() }
                    weights.add(wMatrix)
                    biases.add(bArray)
                    layerIndex++
                }
                validateModel()
                isLoaded = true
                Log.d("AxonysMlp", "Modèle MLP chargé avec succès ($layerIndex couches).")
            } catch (e: Exception) {
                Log.e("AxonysMlp", "Erreur chargement modèle MLP: ${e.message}")
                isLoading = false
            }
        }
    }

    suspend fun loadModel(ctx: Context = appContext) = withContext(Dispatchers.IO) {
        loadModelSync(ctx)
    }

    fun isReady(): Boolean = isLoaded && mean != null && std != null

    fun predict(rawFeatures: FloatArray, threshold: Float = 0.55f): AxonysMlpOutput {
        if (!isLoaded) {
            if (!isLoading) {
                loadScope.launch { loadModel(appContext) }
            }
            return AxonysMlpOutput(false, 0f, 0, false, 0f, 1f, 0.5f)
        }
        if (!isLoaded || mean == null || std == null) {
            return AxonysMlpOutput(false, 0f, 0, false, 0f, 1f, 0.5f)
        }

        require(rawFeatures.size == mean!!.size) {
            "Dimension invalide : ${rawFeatures.size} reçues, ${mean!!.size} attendues."
        }

        var current = FloatArray(rawFeatures.size) { i ->
            val feature = rawFeatures[i].takeIf(Float::isFinite) ?: 0f
            (feature - mean!![i]) / (std!![i] + 1e-8f)
        }

        for (i in 0 until weights.size - 1) {
            current = denseRelu(current, weights[i], biases[i])
        }

        val zOut = denseLinear(current, weights.last(), biases.last())
        val anticipateProb = sigmoid(zOut[0])
        val xrProbs = softmax(floatArrayOf(zOut[1], zOut[2], zOut[3]))
        val xrMode = xrProbs.indices.maxByOrNull { xrProbs[it] } ?: 0
        val complexProb = sigmoid(zOut[4])
        val pulseRate = 0.5f + (anticipateProb * 1.5f) 
        val glowIntensity = (anticipateProb * 0.7f + complexProb * 0.3f).coerceIn(0f, 1f)

        return AxonysMlpOutput(
            shouldAnticipate = anticipateProb >= threshold,
            anticipateProbability = anticipateProb,
            xrMode = xrMode,
            isComplex = complexProb >= 0.5f,
            complexProbability = complexProb,
            pulseRate = pulseRate,
            glowIntensity = glowIntensity
        )
    }

    private fun denseRelu(input: FloatArray, W: Array<FloatArray>, B: FloatArray): FloatArray {
        val cols = W[0].size
        val output = FloatArray(cols)
        for (c in 0 until cols) {
            var sum = B[c]
            for (r in input.indices) {
                sum += input[r] * W[r][c]
            }
            output[c] = if (sum > 0f) sum else 0f
        }
        return output
    }

    private fun denseLinear(input: FloatArray, W: Array<FloatArray>, B: FloatArray): FloatArray {
        val cols = W[0].size
        val output = FloatArray(cols)
        for (c in 0 until cols) {
            var sum = B[c]
            for (r in input.indices) {
                sum += input[r] * W[r][c]
            }
            output[c] = sum
        }
        return output
    }

    private fun validateModel() {
        val inputSize = mean?.size ?: error("Normalisation absente")
        require(std?.size == inputSize && inputSize > 0) { "Normalisation MLP invalide" }
        require(weights.size >= 2 && weights.size == biases.size) { "Couches MLP invalides" }
        var expectedRows = inputSize
        weights.forEachIndexed { index, matrix ->
            require(matrix.isNotEmpty() && matrix.all { it.size == matrix[0].size }) { "Matrice MLP invalide à la couche $index" }
            require(matrix.size == expectedRows && biases[index].size == matrix[0].size) { "Dimensions MLP incompatibles à la couche $index" }
            require(matrix.all { row -> row.all(Float::isFinite) } && biases[index].all(Float::isFinite)) { "Valeur MLP non finie" }
            expectedRows = matrix[0].size
        }
        require(expectedRows >= 5) { "Sorties MLP insuffisantes" }
    }

    private fun sigmoid(z: Float): Float {
        val clampedZ = z.coerceIn(-15f, 15f)
        return 1f / (1f + exp(-clampedZ))
    }

    private fun softmax(z: FloatArray): FloatArray {
        val maxZ = z.maxOrNull() ?: 0f
        val exps = FloatArray(z.size) { exp((z[it] - maxZ).coerceIn(-15f, 15f)) }
        val sumExps = exps.sum()
        return FloatArray(z.size) { exps[it] / sumExps }
    }
}
