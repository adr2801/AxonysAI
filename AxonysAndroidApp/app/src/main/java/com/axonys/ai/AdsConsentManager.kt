package com.axonys.ai

import android.app.Activity
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

object AdsConsentManager {
    var canRequestAds: Boolean by mutableStateOf(false)
        private set

    private fun initializeMobileAds(activity: Activity) {
        runCatching {
            val config = RequestConfiguration.Builder()
            // Aucun appareil de test forcé (v12) : ni release ni debug ne
            // déguisent les identifiants publicitaires réels.
            MobileAds.setRequestConfiguration(config.build())
            MobileAds.initialize(activity)
        }
    }

    fun request(activity: Activity) {
        try {
            val information = UserMessagingPlatform.getConsentInformation(activity)
            val parameters = ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent(false)
                .build()
            information.requestConsentInfoUpdate(
                activity,
                parameters,
                {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                        // Aucun contournement DEBUG (v12) : seul le consentement
                        // UMP réel autorise les publicités, en debug comme en release.
                        canRequestAds = information.canRequestAds()
                        if (canRequestAds) {
                            initializeMobileAds(activity)
                        }
                    }
                },
                { error ->
                    Log.w("AdsConsent", "Consentement UMP indisponible (${error.errorCode}): ${error.message}")
                    canRequestAds = information.canRequestAds() || information.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED
                    if (canRequestAds) {
                        initializeMobileAds(activity)
                    }
                }
            )
        } catch (e: Exception) {
            Log.e("AdsConsent", "Erreur initialisation consent: ${e.message}")
            // Fail-closed (audits v9/v12) : sans consentement UMP certain,
            // aucune publicité — y compris en debug (plus de bypass DEBUG).
            canRequestAds = false
            if (canRequestAds) {
                initializeMobileAds(activity)
            }
        }
    }
}
