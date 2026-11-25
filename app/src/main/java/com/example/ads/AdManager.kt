package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.domain.model.RemoteAdConfig
import com.google.android.gms.ads.MobileAds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unified central AdManager for Shyaam coordinating:
 *  - Google UMP consent
 *  - Remote feature flags (rewarded boost OFF by default until reviewed)
 *  - Frequency caps & protected-flow suppression
 *  - App Open, Interstitial, Rewarded SSV, Banner, and Native Feed ad formats
 */
class AdManager(private val appContext: Context) : DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sdkInitStarted = AtomicBoolean(false)
    private var currentActivityRef: WeakReference<Activity>? = null

    val consentManager = AdConsentManager(appContext)
    val frequencyController = AdFrequencyController(appContext)
    val appOpenAdManager = AppOpenAdManager(appContext, frequencyController, scope)
    val interstitialAdManager = InterstitialAdManager(appContext, frequencyController, scope)
    val rewardedAdManager = RewardedAdManager(appContext, frequencyController, scope)

    private val _remoteConfig = MutableStateFlow(RemoteAdConfig())
    val remoteConfig: StateFlow<RemoteAdConfig> = _remoteConfig.asStateFlow()

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    val canRequestAds: StateFlow<Boolean> = consentManager.canRequestAds
    val privacyOptionsRequired: StateFlow<Boolean> = consentManager.privacyOptionsRequired

    fun registerProcessLifecycle() {
        scope.launch {
            frequencyController.hydrate()
        }
        try {
            ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        } catch (t: Throwable) {
            Log.w("AdManager", "ProcessLifecycleOwner observer registration skipped: ${t.message}")
        }
    }

    fun attachActivity(activity: Activity) {
        currentActivityRef = WeakReference(activity)
        consentManager.gatherConsent(activity) {
            initializeMobileAdsIfNeeded()
        }
    }

    fun updateRemoteConfig(config: RemoteAdConfig) {
        _remoteConfig.value = config
        if (_isSdkInitialized.value && canRequestAds.value) {
            preloadEligibleFormats()
        }
    }

    /**
     * Suppresses all disruptive ads during protected sensitive user workflows:
     * authentication, request creation, document upload, consent management,
     * safety reporting, password/privacy settings, or account deletion.
     */
    fun setProtectedFlowActive(active: Boolean) {
        frequencyController.policy.isProtectedFlowActive = active
    }

    private fun initializeMobileAdsIfNeeded() {
        if (!sdkInitStarted.compareAndSet(false, true)) return
        MobileAds.initialize(appContext) {
            _isSdkInitialized.value = true
            preloadEligibleFormats()
        }
    }

    private fun preloadEligibleFormats() {
        val cfg = _remoteConfig.value
        val allowed = canRequestAds.value
        appOpenAdManager.preload(cfg, allowed)
        interstitialAdManager.preload(cfg, allowed)
        rewardedAdManager.preload(cfg, allowed)
    }

    override fun onStart(owner: LifecycleOwner) {
        val activity = currentActivityRef?.get() ?: return
        if (_isSdkInitialized.value && canRequestAds.value) {
            appOpenAdManager.showIfEligible(activity, _remoteConfig.value, canRequestAds.value)
        }
    }

    /**
     * Invoked on eligible major bottom-navigation tab switches.
     * Triggers interstitial roughly 1 in 10 eligible switches while obeying global 5-min cooldown.
     */
    fun onEligibleTabSwitch(activity: Activity?) {
        if (activity == null || !_isSdkInitialized.value || !canRequestAds.value) return
        val cfg = _remoteConfig.value
        val shouldShow = frequencyController.policy.shouldShowInterstitialOnTabSwitch(cfg)
        scope.launch { frequencyController.persistTabCount() }
        if (shouldShow) {
            interstitialAdManager.showIfReady(activity, cfg, true)
        }
    }

    /**
     * Invoked ONLY on ordinary non-sensitive settings changes (e.g., light/dark theme toggle).
     * Never call for privacy, password, consent revocation, or account deletion.
     */
    fun onOrdinarySettingChanged(activity: Activity?) {
        if (activity == null || !_isSdkInitialized.value || !canRequestAds.value) return
        val cfg = _remoteConfig.value
        if (frequencyController.policy.shouldShowInterstitialOnOrdinarySettingChange(cfg)) {
            interstitialAdManager.showIfReady(activity, cfg, true)
        }
    }

    fun showPrivacyOptions(activity: Activity, onDismissed: (String?) -> Unit = {}) {
        consentManager.showPrivacyOptionsForm(activity, onDismissed)
    }

    fun showRewardedUrgencyBoost(
        activity: Activity,
        userId: String,
        requestId: String,
        onCompletedAwaitingServerVerification: () -> Unit,
        onUnavailableOrFailed: (String) -> Unit
    ) {
        val cfg = _remoteConfig.value
        if (!frequencyController.policy.canOfferRewardedBoost(cfg)) {
            onUnavailableOrFailed("Urgency boost is currently unavailable or in cooldown.")
            return
        }
        rewardedAdManager.showForUrgencyBoost(
            activity = activity,
            userId = userId,
            requestId = requestId,
            config = cfg,
            canRequestAds = canRequestAds.value,
            onAdCompletedAwaitingServerVerification = onCompletedAwaitingServerVerification,
            onUnavailableOrFailed = onUnavailableOrFailed
        )
    }
}
