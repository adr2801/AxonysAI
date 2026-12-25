package com.axonys.ai.macrobenchmark

import android.os.SystemClock
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Génère le baseline profile d'Axonys (décision opérateur du 13/12/2026) :
 * démarrage à froid puis parcours des pages principales (Aujourd'hui,
 * Discussion, Priorités, Décisions, retour accueil + défilement) — seulement
 * si l'accueil est réellement devant (sinon l'onboarding d'une installation
 * fraîche capterait les taps coordonnées, ex. bouton caméra).
 *
 * Lancement (appareil branché) :
 * `./gradlew :app:generateReleaseBaselineProfile \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.axonys.ai.macrobenchmark.BaselineProfileGenerator`
 *
 * Le profil généré atterrit dans `app/src/main/baseline-prof/release/`
 * et est installé à l'installation par androidx.profileinstaller.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineRule = BaselineProfileRule()

    @Test
    fun generate() {
        baselineRule.collect(packageName = "com.axonys.ai") {
            pressHome()
            val launchIntent = InstrumentationRegistry
                .getInstrumentation().targetContext.packageManager
                .getLaunchIntentForPackage("com.axonys.ai")
            checkNotNull(launchIntent) { "Intent de lancement Axonys introuvable" }
            startActivityAndWait(launchIntent)
            val device = this.device
            device.waitForIdle()

            val onHome = device.wait(Until.findObject(By.textContains("signaux actifs")), 4000) != null
            if (onHome) {
                fun tapBar(fractionX: Float) {
                    val x = (device.displayWidth * fractionX).toInt()
                    val y = (device.displayHeight * 0.90f).toInt()
                    device.click(x, y)
                    device.waitForIdle()
                }

                // Barre basse flottante : Aujourd'hui · Axonys · Priorités · Décisions.
                tapBar(0.39f)
                tapBar(0.61f)
                tapBar(0.83f)
                device.pressBack()
                tapBar(0.17f)
                device.swipe(
                    device.displayWidth / 2,
                    (device.displayHeight * 0.70f).toInt(),
                    device.displayWidth / 2,
                    (device.displayHeight * 0.35f).toInt(),
                    12,
                )
                device.waitForIdle()
            }
            // Laisse l'ART enregistrer les chemins chauds avant le kill
            // (seul killProcess vide le profil dans le fichier collecté).
            SystemClock.sleep(2000)
            killProcess()
        }
    }
}
