package com.axonys.ai.macrobenchmark

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Mesure de démarrage à froid (Phase 8 du plan directeur, API benchmark
 * 1.4.1 vérifiée dans le jar local) : temps de démarrage (percentiles dont
 * p90 dans les rapports du framework) et mémoire maximale du process.
 * La couverture DEX reste lue via le baseline profile (22 629 lignes,
 * BaselineProfileGenerator) — CompilationMetric n'existe plus en 1.4.
 *
 * Code seul en session : l'exécution exige un appareil réel ou un
 * émulateur (jamais lancé depuis Paparazzi/CI unitaire) — échéance
 * Play 2027, avant laquelle ces chiffres devront être relevés.
 *
 * Lancement (appareil branché) :
 * `./gradlew :macrobenchmark:connectedBenchmarkReleaseAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.axonys.ai.macrobenchmark.StartupBenchmark`
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    @OptIn(ExperimentalMetricApi::class)
    fun startupColdMemory() {
        benchmarkRule.measureRepeated(
            packageName = "com.axonys.ai",
            metrics = listOf(
                StartupTimingMetric(),
                MemoryUsageMetric(MemoryUsageMetric.Mode.Max),
            ),
            startupMode = StartupMode.COLD,
            iterations = 10,
            setupBlock = { pressHome() },
        ) {
            val launchIntent = InstrumentationRegistry
                .getInstrumentation().targetContext.packageManager
                .getLaunchIntentForPackage("com.axonys.ai")
            checkNotNull(launchIntent) { "Intent de lancement Axonys introuvable" }
            startActivityAndWait(launchIntent)
        }
    }
}
