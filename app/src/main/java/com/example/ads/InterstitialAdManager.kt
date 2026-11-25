package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.example.domain.model.RemoteAdConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Manages Shyaam Interstitial ads:
 *  - Global 5-minute cooldown
 *  - ~1 in 10 eligible tab switches or ordinary non-sensitive settings changes
 *  - Never queued if not ready, never interrupts protected flows
 */
class InterstitialAdManager(
    private val context: Context,
    private val frequencyController: AdFrequencyController,
    private val scope: CoroutineScope
) {
    private var interstitialAd: InterstitialAd? = null
    private var isLoading = false

    fun preload(config: RemoteAdConfig, canRequestAds: Boolean) {
        if (!canRequestAds || !config.interstitialEnabled || isLoading || interstitialAd != null) return
        isLoading = true
        val unitId = AdConfig.interstitialUnitId(config)
        InterstitialAd.load(
            context,
            unitId,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    isLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    isLoading = false
                    Log.d("InterstitialAdManager", "Interstitial preload skipped/failed: ${error.message}")
                }
            }
        )
    }

    fun showIfReady(activity: Activity, config: RemoteAdConfig, canRequestAds: Boolean) {
        if (!canRequestAds) return
        val ad = interstitialAd
        if (ad == null) {
            preload(config, canRequestAds)
            return
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                interstitialAd = null
                preload(config, canRequestAds)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                interstitialAd = null
            }

            override fun onAdShowedFullScreenContent() {
                scope.launch { frequencyController.persistInterstitialShown() }
            }
        }
        ad.show(activity)
    }
}
