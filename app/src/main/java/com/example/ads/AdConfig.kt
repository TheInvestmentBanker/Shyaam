package com.example.ads

import com.example.BuildConfig
import com.example.domain.model.RemoteAdConfig

/**
 * Centralized Google AdMob identifiers for Shyaam.
 * Strictly switches to Google's official test ad units during debug builds,
 * when BuildConfig.USE_TEST_ADS is true, or when remoteConfig.liveAdsEnabled is false.
 */
object AdConfig {
    const val ADMOB_APP_ID = "ca-app-pub-4484848805785455~1948722393"

    // Production Ad Unit IDs (Shyaam)
    const val PROD_APP_OPEN_ID = "ca-app-pub-4484848805785455/7398370521"        // Shyaam_App_Open
    const val PROD_NATIVE_FEED_ID = "ca-app-pub-4484848805785455/3613157852"     // Shyaam_Feed_Native
    const val PROD_INTERSTITIAL_ID = "ca-app-pub-4484848805785455/9412279440"    // Shyaam_Interstitial
    const val PROD_BANNER_ID = "ca-app-pub-4484848805785455/7913822957"          // Shyaam_Leaderboard_Banner
    const val PROD_REWARDED_ID = "ca-app-pub-4484848805785455/7846374342"        // Shyaam_Rewarded_Urgency

    // Official Google AdMob Test Unit IDs (never triggers invalid traffic in dev/testing)
    const val TEST_APP_OPEN_ID = "ca-app-pub-3940256099942544/9257395921"
    const val TEST_NATIVE_FEED_ID = "ca-app-pub-3940256099942544/2247696110"
    const val TEST_INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712"
    const val TEST_BANNER_ID = "ca-app-pub-3940256099942544/6300978111"
    const val TEST_REWARDED_ID = "ca-app-pub-3940256099942544/5224354917"

    fun shouldUseTestAds(remoteConfig: RemoteAdConfig): Boolean {
        return BuildConfig.DEBUG || BuildConfig.USE_TEST_ADS || !remoteConfig.liveAdsEnabled
    }

    fun appOpenUnitId(remoteConfig: RemoteAdConfig): String =
        if (shouldUseTestAds(remoteConfig)) TEST_APP_OPEN_ID else PROD_APP_OPEN_ID

    fun nativeFeedUnitId(remoteConfig: RemoteAdConfig): String =
        if (shouldUseTestAds(remoteConfig)) TEST_NATIVE_FEED_ID else PROD_NATIVE_FEED_ID

    fun interstitialUnitId(remoteConfig: RemoteAdConfig): String =
        if (shouldUseTestAds(remoteConfig)) TEST_INTERSTITIAL_ID else PROD_INTERSTITIAL_ID

    fun bannerUnitId(remoteConfig: RemoteAdConfig): String =
        if (shouldUseTestAds(remoteConfig)) TEST_BANNER_ID else PROD_BANNER_ID

    fun rewardedUnitId(remoteConfig: RemoteAdConfig): String =
        if (shouldUseTestAds(remoteConfig)) TEST_REWARDED_ID else PROD_REWARDED_ID
}
