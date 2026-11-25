package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.example.domain.model.RemoteAdConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.rewarded.ServerSideVerificationOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Manages Shyaam Rewarded Urgency Boost ads with mandatory AdMob Server-Side Verification (SSV).
 * Never trusts client-only reward callbacks to activate boosts — attaches `userId` and `requestId`
 * to SSV options and asks the caller to re-fetch authoritative boost state from the backend.
 */
class RewardedAdManager(
    private val context: Context,
    private val frequencyController: AdFrequencyController,
    private val scope: CoroutineScope
) {
    private var rewardedAd: RewardedAd? = null
    private var isLoading = false

    fun isReady(): Boolean = rewardedAd != null

    fun preload(config: RemoteAdConfig, canRequestAds: Boolean) {
        if (!canRequestAds || !config.rewardedUrgencyBoostEnabled || isLoading || rewardedAd != null) return
        isLoading = true
        val unitId = AdConfig.rewardedUnitId(config)
        RewardedAd.load(
            context,
            unitId,
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    rewardedAd = ad
                    isLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    rewardedAd = null
                    isLoading = false
                    Log.d("RewardedAdManager", "Rewarded preload skipped/failed: ${error.message}")
                }
            }
        )
    }

    fun showForUrgencyBoost(
        activity: Activity,
        userId: String,
        requestId: String,
        config: RemoteAdConfig,
        canRequestAds: Boolean,
        onAdCompletedAwaitingServerVerification: () -> Unit,
        onUnavailableOrFailed: (String) -> Unit
    ) {
        if (!config.rewardedUrgencyBoostEnabled) {
            onUnavailableOrFailed("Urgency boost is currently disabled.")
            return
        }
        if (!canRequestAds) {
            onUnavailableOrFailed("Ad consent is required before viewing a rewarded ad.")
            return
        }
        val ad = rewardedAd
        if (ad == null) {
            preload(config, canRequestAds)
            onUnavailableOrFailed("Rewarded ad is still loading. Your request remains fairly ranked by urgency.")
            return
        }

        val ssvOptions = ServerSideVerificationOptions.Builder()
            .setUserId(userId)
            .setCustomData(requestId)
            .build()
        ad.setServerSideVerificationOptions(ssvOptions)

        var rewardEarned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                rewardedAd = null
                preload(config, canRequestAds)
                if (rewardEarned) {
                    scope.launch { frequencyController.persistRewardedShown() }
                    onAdCompletedAwaitingServerVerification()
                }
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                rewardedAd = null
                onUnavailableOrFailed("Ad could not be displayed right now. Your request remains ranked normally.")
            }

            override fun onAdShowedFullScreenContent() {
                // Cooldown is only persisted upon completed reward so early dismissals do not penalize the user.
            }
        }

        ad.show(activity) {
            rewardEarned = true
        }
    }
}
