package com.example

import com.example.ads.AdConfig
import com.example.ads.AdFrequencyPolicy
import com.example.ads.FeedAdPlacer
import com.example.ads.FeedSlot
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.RemoteAdConfig
import com.example.domain.model.UrgencyTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductionTransformationTest {

    private fun sampleRequest(idx: Int): AssistanceRequest = AssistanceRequest(
        id = "req-$idx",
        beneficiaryId = "user-$idx",
        beneficiaryDisplayName = "Member $idx",
        category = AssistanceCategory.EDUCATION,
        institutionName = "Institution $idx",
        billReference = "REF-$idx",
        billAmount = 5000.0,
        outstandingAmount = 5000.0,
        dueDate = 2_000_000_000_000L,
        description = "Genuine educational fee bill requiring direct settlement.",
        city = "Chandigarh",
        state = "Punjab",
        urgencyTier = UrgencyTier.NORMAL,
        urgencyScore = 100.0
    )

    @Test
    fun feedAdPlacer_insertsNativeAdStrictlyAfterEvery7OrganicCards() {
        // 0 to 6 organic cards -> 0 native ads
        for (count in 0..6) {
            val reqs = (1..count).map(::sampleRequest)
            val slots = FeedAdPlacer.buildFeedSlots(reqs, nativeAdsEnabled = true, everyNOrganicCards = 7)
            assertEquals(count, slots.size)
            assertTrue(slots.none { it is FeedSlot.NativeAdSlot })
        }

        // Exactly 7 organic cards -> 1 native ad at index 7 (after 7th card)
        val sevenReqs = (1..7).map(::sampleRequest)
        val sevenSlots = FeedAdPlacer.buildFeedSlots(sevenReqs, nativeAdsEnabled = true, everyNOrganicCards = 7)
        assertEquals(8, sevenSlots.size)
        assertTrue(sevenSlots[7] is FeedSlot.NativeAdSlot)

        // 14 organic cards -> 2 native ads at indices 7 and 15
        val fourteenReqs = (1..14).map(::sampleRequest)
        val fourteenSlots = FeedAdPlacer.buildFeedSlots(fourteenReqs, nativeAdsEnabled = true, everyNOrganicCards = 7)
        assertEquals(16, fourteenSlots.size)
        assertTrue(fourteenSlots[7] is FeedSlot.NativeAdSlot)
        assertTrue(fourteenSlots[15] is FeedSlot.NativeAdSlot)
        assertEquals(2, fourteenSlots.count { it is FeedSlot.NativeAdSlot })

        // Disabled flag -> 0 native ads even with 14 cards
        val disabledSlots = FeedAdPlacer.buildFeedSlots(fourteenReqs, nativeAdsEnabled = false, everyNOrganicCards = 7)
        assertEquals(14, disabledSlots.size)
        assertTrue(disabledSlots.none { it is FeedSlot.NativeAdSlot })
    }

    @Test
    fun adFrequencyPolicy_enforcesAppOpen240MinuteCapAndProtectedFlow() {
        var nowMs = 1_000_000_000L
        val policy = AdFrequencyPolicy(clockMs = { nowMs })
        val cfg = RemoteAdConfig()

        assertTrue(policy.canShowAppOpen(cfg))
        policy.recordAppOpenShown()

        // Immediately after and at 239 minutes -> blocked
        assertFalse(policy.canShowAppOpen(cfg))
        nowMs += 239L * 60_000L
        assertFalse(policy.canShowAppOpen(cfg))

        // At 240 minutes -> allowed unless protected flow is active
        nowMs += 1L * 60_000L
        policy.isProtectedFlowActive = true
        assertFalse(policy.canShowAppOpen(cfg))
        policy.isProtectedFlowActive = false
        assertTrue(policy.canShowAppOpen(cfg))
    }

    @Test
    fun adFrequencyPolicy_interstitialEvery10TabSwitchesWith5MinCooldownAndNoQueuing() {
        var nowMs = 10_000_000L
        val policy = AdFrequencyPolicy(clockMs = { nowMs })
        val cfg = RemoteAdConfig()

        // First 9 eligible tab switches -> never trigger
        repeat(9) {
            assertFalse("Switch ${it + 1} should not trigger", policy.shouldShowInterstitialOnTabSwitch(cfg))
        }
        // 10th eligible tab switch -> triggers
        assertTrue(policy.shouldShowInterstitialOnTabSwitch(cfg))
        policy.recordInterstitialShown()

        // Even after another 10 switches inside 5-minute cooldown -> blocked and NOT queued
        nowMs += 60_000L // only 1 minute elapsed
        repeat(10) {
            assertFalse(policy.shouldShowInterstitialOnTabSwitch(cfg))
        }
        // Advancing past cooldown does NOT fire a queued interstitial on switch 1
        nowMs += 5 * 60_000L
        assertFalse(policy.shouldShowInterstitialOnTabSwitch(cfg))
    }

    @Test
    fun adFrequencyPolicy_ordinarySettingChangeRespectsCooldownAndProtectedFlow() {
        var nowMs = 50_000_000L
        val policy = AdFrequencyPolicy(clockMs = { nowMs })
        val cfg = RemoteAdConfig()

        assertTrue(policy.shouldShowInterstitialOnOrdinarySettingChange(cfg))
        policy.recordInterstitialShown()

        nowMs += 299_000L
        assertFalse(policy.shouldShowInterstitialOnOrdinarySettingChange(cfg))

        nowMs += 1_000L
        policy.isProtectedFlowActive = true
        assertFalse(policy.shouldShowInterstitialOnOrdinarySettingChange(cfg))
        policy.isProtectedFlowActive = false
        assertTrue(policy.shouldShowInterstitialOnOrdinarySettingChange(cfg))
    }

    @Test
    fun adFrequencyPolicy_rewardedUrgencyBoostDisabledByDefaultAndCappedAt240Min() {
        var nowMs = 100_000_000L
        val policy = AdFrequencyPolicy(clockMs = { nowMs })
        val defaultCfg = RemoteAdConfig()

        // Safe default: disabled until reviewed and enabled via remote feature flag
        assertFalse(defaultCfg.liveAdsEnabled)
        assertFalse(defaultCfg.rewardedUrgencyBoostEnabled)
        assertFalse(policy.canOfferRewardedBoost(defaultCfg))

        val enabledCfg = defaultCfg.copy(rewardedUrgencyBoostEnabled = true)
        assertTrue(policy.canOfferRewardedBoost(enabledCfg))
        policy.recordRewardedShown()

        nowMs += 239L * 60_000L
        assertFalse(policy.canOfferRewardedBoost(enabledCfg))
        nowMs += 1L * 60_000L
        assertTrue(policy.canOfferRewardedBoost(enabledCfg))
    }

    @Test
    fun adConfig_servesGoogleTestIdsWhenLiveAdsDisabled() {
        val defaultCfg = RemoteAdConfig(liveAdsEnabled = false)
        assertEquals(AdConfig.TEST_APP_OPEN_ID, AdConfig.appOpenUnitId(defaultCfg))
        assertEquals(AdConfig.TEST_NATIVE_FEED_ID, AdConfig.nativeFeedUnitId(defaultCfg))
        assertEquals(AdConfig.TEST_INTERSTITIAL_ID, AdConfig.interstitialUnitId(defaultCfg))
        assertEquals(AdConfig.TEST_BANNER_ID, AdConfig.bannerUnitId(defaultCfg))
        assertEquals(AdConfig.TEST_REWARDED_ID, AdConfig.rewardedUnitId(defaultCfg))
    }
}
