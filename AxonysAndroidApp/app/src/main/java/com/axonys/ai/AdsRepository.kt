package com.axonys.ai

import android.app.Activity
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardItem
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/**
 * Contrat publicitaire isolé de l'interface et du quota.
 *
 * Le SDK AdMob sera branché derrière cette abstraction après publication de
 * l'application. En attendant, le debug peut simuler une récompense sans
 * créditer le serveur.
 */
interface AdsRepository {
    val canShowSettingsAds: Boolean
    suspend fun showRewardedBudgetAd(): Boolean
}

class DebugAdsRepository : AdsRepository {
    override val canShowSettingsAds: Boolean = BuildConfig.DEBUG

    override suspend fun showRewardedBudgetAd(): Boolean {
        // Simulation explicite : aucun crédit serveur n'est accordé.
        return BuildConfig.DEBUG
    }
}

class AdMobAdsRepository : AdsRepository {
    override val canShowSettingsAds: Boolean
        get() = AdsConsentManager.canRequestAds

    override suspend fun showRewardedBudgetAd(): Boolean = false

    fun showRewardedBudgetAd(activity: Activity, onFinished: (Boolean) -> Unit) {
        if (!AdsConsentManager.canRequestAds) {
            Log.w("AdMob", "Impression pub récompensée ignorée: consentement non accordé.")
            onFinished(false)
            return
        }
        // Identifiant de test Google uniquement en debug : en release, un
        // identifiant absent signifie « non configuré », jamais une pub de
        // test servie aux utilisateurs (audit v9).
        val adUnitId = BuildConfig.ADMOB_REWARDED_ID.ifBlank {
            if (BuildConfig.DEBUG) "ca-app-pub-3940256099942544/5224354917" else ""
        }
        if (adUnitId.isBlank()) {
            Log.w("AdMob", "Pub récompensée non configurée : aucun identifiant en release.")
            onFinished(false)
            return
        }
        RewardedAd.load(
            activity,
            adUnitId,
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    Log.w("AdMob", "Échec chargement pub récompensée (${error.code}): ${error.message}")
                    onFinished(false)
                }

                override fun onAdLoaded(ad: RewardedAd) {
                    var userEarnedReward = false
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdFailedToShowFullScreenContent(error: AdError) {
                            Log.w("AdMob", "Échec affichage pub récompensée (${error.code}): ${error.message}")
                            onFinished(false)
                        }

                        override fun onAdDismissedFullScreenContent() {
                            Log.d("AdMob", "Pub récompensée fermée (récompense accordée: $userEarnedReward)")
                            onFinished(userEarnedReward)
                        }
                    }
                    ad.show(activity) { _: RewardItem ->
                        userEarnedReward = true
                    }
                }
            }
        )
    }
}

@Composable
fun SettingsBannerAd(modifier: Modifier = Modifier) {
    val unitId = BuildConfig.ADMOB_SETTINGS_BANNER_ID.ifBlank {
        if (BuildConfig.DEBUG) "ca-app-pub-3940256099942544/6300978111" else ""
    }
    if (unitId.isBlank()) return
    if (!AdsConsentManager.canRequestAds) return

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp),
        factory = { context ->
            AdView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                val displayMetrics = context.resources.displayMetrics
                val adWidth = (displayMetrics.widthPixels / displayMetrics.density).toInt()
                @Suppress("DEPRECATION")
                val adaptiveSize = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, adWidth)
                setAdSize(adaptiveSize)
                adUnitId = unitId
                adListener = object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("AdMobBanner", "Échec chargement bannière (${error.code}): ${error.message}")
                    }
                    override fun onAdLoaded() {
                        Log.d("AdMobBanner", "Bannière chargée avec succès !")
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
        },
        update = { it.resume() }
    )
}
