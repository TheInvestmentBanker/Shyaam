package com.example.ads

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.RemoteAdConfig
import kotlinx.coroutines.flow.first

private val Context.adPolicyDataStore: DataStore<Preferences> by preferencesDataStore(name = "shyaam_ad_policy")

/**
 * Pure feed-slot model ensuring native ads are inserted strictly after every N (default 7)
 * genuine organic assistance-request cards — never before, never back-to-back, and never on sparse feeds.
 */
sealed interface FeedSlot {
    data class OrganicRequest(val request: AssistanceRequest) : FeedSlot
    data class NativeAdSlot(val slotKey: String) : FeedSlot
}

object FeedAdPlacer {
    fun buildFeedSlots(
        requests: List<AssistanceRequest>,
        nativeAdsEnabled: Boolean,
        everyNOrganicCards: Int = 7
    ): List<FeedSlot> {
        if (requests.isEmpty()) return emptyList()
        val interval = everyNOrganicCards.coerceAtLeast(1)
        val result = ArrayList<FeedSlot>(requests.size + (requests.size / interval))
        requests.forEachIndexed { index, request ->
            result.add(FeedSlot.OrganicRequest(request))
            val organicCountSoFar = index + 1
            if (nativeAdsEnabled && organicCountSoFar % interval == 0) {
                result.add(FeedSlot.NativeAdSlot(slotKey = "native_ad_after_$organicCountSoFar"))
            }
        }
        return result
    }
}

/**
 * Pure frequency & guardrail policy engine (unit-testable on JVM without Android framework).
 */
class AdFrequencyPolicy(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    var isProtectedFlowActive: Boolean = false

    @Volatile
    var lastAppOpenShownAtMs: Long = 0L

    @Volatile
    var lastInterstitialShownAtMs: Long = 0L

    @Volatile
    var lastRewardedShownAtMs: Long = 0L

    @Volatile
    var eligibleTabSwitchCount: Int = 0

    fun canShowAppOpen(config: RemoteAdConfig): Boolean {
        if (!config.appOpenEnabled || isProtectedFlowActive) return false
        val capMs = config.appOpenFrequencyMinutes.coerceAtLeast(1) * 60_000L
        return (clockMs() - lastAppOpenShownAtMs) >= capMs
    }

    fun recordAppOpenShown() {
        lastAppOpenShownAtMs = clockMs()
    }

    fun isInterstitialCooldownElapsed(config: RemoteAdConfig): Boolean {
        val cooldownMs = config.interstitialCooldownSeconds.coerceAtLeast(60) * 1_000L
        return (clockMs() - lastInterstitialShownAtMs) >= cooldownMs
    }

    /**
     * Increments eligible tab-switch counter and returns true roughly 1 in N (default 10)
     * switches when cooldown and protected-flow checks pass. Never queues missed ads.
     */
    fun shouldShowInterstitialOnTabSwitch(config: RemoteAdConfig): Boolean {
        if (!config.interstitialEnabled || isProtectedFlowActive) return false
        val everyN = config.interstitialTabSwitchEveryN.coerceAtLeast(1)
        eligibleTabSwitchCount += 1
        if (eligibleTabSwitchCount < everyN) return false
        // Reset counter on hitting the milestone whether or not cooldown allows display (never queue!)
        eligibleTabSwitchCount = 0
        return isInterstitialCooldownElapsed(config)
    }

    /**
     * Ordinary non-sensitive settings changes (e.g., theme toggle) may trigger interstitial
     * only if global 5-minute cooldown has elapsed and no protected flow is active.
     */
    fun shouldShowInterstitialOnOrdinarySettingChange(config: RemoteAdConfig): Boolean {
        if (!config.interstitialEnabled || isProtectedFlowActive) return false
        return isInterstitialCooldownElapsed(config)
    }

    fun recordInterstitialShown() {
        lastInterstitialShownAtMs = clockMs()
    }

    fun canOfferRewardedBoost(config: RemoteAdConfig): Boolean {
        if (!config.rewardedUrgencyBoostEnabled || isProtectedFlowActive) return false
        val capMs = config.rewardedFrequencyMinutes.coerceAtLeast(1) * 60_000L
        return (clockMs() - lastRewardedShownAtMs) >= capMs
    }

    fun recordRewardedShown() {
        lastRewardedShownAtMs = clockMs()
    }
}

/**
 * DataStore-backed persistence wrapper around [AdFrequencyPolicy].
 */
class AdFrequencyController(
    private val context: Context,
    val policy: AdFrequencyPolicy = AdFrequencyPolicy()
) {
    private val keyAppOpen = longPreferencesKey("last_app_open_ms")
    private val keyInterstitial = longPreferencesKey("last_interstitial_ms")
    private val keyRewarded = longPreferencesKey("last_rewarded_ms")
    private val keyTabCount = intPreferencesKey("eligible_tab_switch_count")

    suspend fun hydrate() {
        val prefs = context.adPolicyDataStore.data.first()
        policy.lastAppOpenShownAtMs = prefs[keyAppOpen] ?: 0L
        policy.lastInterstitialShownAtMs = prefs[keyInterstitial] ?: 0L
        policy.lastRewardedShownAtMs = prefs[keyRewarded] ?: 0L
        policy.eligibleTabSwitchCount = prefs[keyTabCount] ?: 0
    }

    suspend fun persistAppOpenShown() {
        policy.recordAppOpenShown()
        context.adPolicyDataStore.edit { it[keyAppOpen] = policy.lastAppOpenShownAtMs }
    }

    suspend fun persistInterstitialShown() {
        policy.recordInterstitialShown()
        context.adPolicyDataStore.edit {
            it[keyInterstitial] = policy.lastInterstitialShownAtMs
            it[keyTabCount] = policy.eligibleTabSwitchCount
        }
    }

    suspend fun persistTabCount() {
        context.adPolicyDataStore.edit { it[keyTabCount] = policy.eligibleTabSwitchCount }
    }

    suspend fun persistRewardedShown() {
        policy.recordRewardedShown()
        context.adPolicyDataStore.edit { it[keyRewarded] = policy.lastRewardedShownAtMs }
    }
}
