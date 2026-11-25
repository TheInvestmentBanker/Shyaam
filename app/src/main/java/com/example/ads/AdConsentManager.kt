package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Google User Messaging Platform (UMP) consent gathering and privacy options.
 * Never bypasses consent checks and degrades safely if Play Services or network is unavailable.
 * Never targets ads using sensitive health/financial hardship attributes.
 */
class AdConsentManager(context: Context) {
    private val consentInformation: ConsentInformation? = runCatching {
        UserMessagingPlatform.getConsentInformation(context.applicationContext)
    }.onFailure { err ->
        Log.w("AdConsentManager", "UMP unavailable on this device: ${err.message}")
    }.getOrNull()

    private val _canRequestAds = MutableStateFlow(consentInformation?.canRequestAds() == true)
    val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(
        consentInformation?.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    )
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    fun gatherConsent(activity: Activity, onReadyToInitializeAds: () -> Unit) {
        val info = consentInformation ?: return
        val params = ConsentRequestParameters.Builder()
            .setTagForUnderAgeOfConsent(false)
            .build()

        runCatching {
            info.requestConsentInfoUpdate(
                activity,
                params,
                {
                    runCatching {
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                            if (formError != null) {
                                Log.w("AdConsentManager", "UMP consent form warning: ${formError.message}")
                            }
                            syncStates()
                            if (info.canRequestAds()) {
                                onReadyToInitializeAds()
                            }
                        }
                    }.onFailure { err ->
                        Log.w("AdConsentManager", "UMP consent form exception: ${err.message}")
                        syncStates()
                    }
                },
                { requestError ->
                    Log.w("AdConsentManager", "UMP consent update warning: ${requestError.message}")
                    syncStates()
                    if (info.canRequestAds()) {
                        onReadyToInitializeAds()
                    }
                }
            )

            if (info.canRequestAds()) {
                onReadyToInitializeAds()
            }
        }.onFailure { err ->
            Log.w("AdConsentManager", "UMP consent update failed safely: ${err.message}")
            syncStates()
        }
    }

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: (String?) -> Unit = {}) {
        runCatching {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
                syncStates()
                onDismissed(formError?.message)
            }
        }.onFailure { err ->
            onDismissed(err.message ?: "Privacy options form is unavailable right now.")
        }
    }

    private fun syncStates() {
        val info = consentInformation ?: return
        _canRequestAds.value = runCatching { info.canRequestAds() }.getOrDefault(false)
        _privacyOptionsRequired.value = runCatching {
            info.privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        }.getOrDefault(false)
    }
}
