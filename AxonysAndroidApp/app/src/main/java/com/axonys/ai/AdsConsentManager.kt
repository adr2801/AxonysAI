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
            val testDeviceIds = listOf(
                "027E27C13A08A49B0D005E06B87A473E",
                AdRequest.DEVICE_ID_EMULATOR
            )
            val config = RequestConfiguration.Builder()
                .setTestDeviceIds(testDeviceIds)
                .build()
            MobileAds.setRequestConfiguration(config)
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
                        canRequestAds = information.canRequestAds() || BuildConfig.DEBUG
                        if (canRequestAds) {
                            initializeMobileAds(activity)
                        }
                    }
                },
                { error ->
                    Log.w("AdsConsent", "Consentement UMP indisponible (${error.errorCode}): ${error.message}")
                    canRequestAds = information.canRequestAds() || information.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED || BuildConfig.DEBUG
                    if (canRequestAds) {
                        initializeMobileAds(activity)
                    }
                }
            )
        } catch (e: Exception) {
            Log.e("AdsConsent", "Erreur initialisation consent: ${e.message}")
            canRequestAds = true
            initializeMobileAds(activity)
        }
    }
}
