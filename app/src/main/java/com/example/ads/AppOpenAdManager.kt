package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.example.domain.model.RemoteAdConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.appopen.AppOpenAd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Manages Shyaam App Open ads (1 impression per 240 minutes, never interrupting protected flows).
 */
class AppOpenAdManager(
    private val context: Context,
    private val frequencyController: AdFrequencyController,
    private val scope: CoroutineScope
) {
    private var appOpenAd: AppOpenAd? = null
    private var isLoading = false
    private var isShowing = false
    private var loadedAtMs: Long = 0L

    private fun isAdFresh(): Boolean {
        val fourHoursMs = 4 * 60 * 60 * 1000L
        return appOpenAd != null && (System.currentTimeMillis() - loadedAtMs) < fourHoursMs
    }

    fun preload(config: RemoteAdConfig, canRequestAds: Boolean) {
        if (!canRequestAds || !config.appOpenEnabled || isLoading || isAdFresh()) return
        isLoading = true
        val unitId = AdConfig.appOpenUnitId(config)
        AppOpenAd.load(
            context,
            unitId,
            AdRequest.Builder().build(),
            object : AppOpenAd.AppOpenAdLoadCallback() {
                override fun onAdLoaded(ad: AppOpenAd) {
                    appOpenAd = ad
                    loadedAtMs = System.currentTimeMillis()
                    isLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    isLoading = false
                    appOpenAd = null
                    Log.d("AppOpenAdManager", "AppOpen preload skipped/failed: ${error.message}")
                }
            }
        )
    }

    fun showIfEligible(activity: Activity, config: RemoteAdConfig, canRequestAds: Boolean) {
        if (!canRequestAds || isShowing) return
        if (!frequencyController.policy.canShowAppOpen(config)) return
        if (!isAdFresh()) {
            preload(config, canRequestAds)
            return
        }

        val ad = appOpenAd ?: return
        isShowing = true
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                appOpenAd = null
                isShowing = false
                preload(config, canRequestAds)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                appOpenAd = null
                isShowing = false
            }

            override fun onAdShowedFullScreenContent() {
                scope.launch { frequencyController.persistAppOpenShown() }
            }
        }
        ad.show(activity)
    }
}
