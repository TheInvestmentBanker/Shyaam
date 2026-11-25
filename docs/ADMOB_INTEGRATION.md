# Shyaam Google AdMob & UMP Consent Integration Guide

## 1. Configured AdMob Identifiers

| Format | Ad Unit Name | AdMob Unit ID | Placement & Rules |
|--------|--------------|---------------|-------------------|
| App ID | Shyaam Android | `ca-app-pub-4484848805785455~1948722393` | Declared in `AndroidManifest.xml` (`com.google.android.gms.ads.APPLICATION_ID`) |
| App Open | `Shyaam_App_Open` | `ca-app-pub-4484848805785455/7398370521` | Foreground return via `ProcessLifecycleOwner`; max **1 impression per 240 minutes** |
| Native Advanced | `Shyaam_Feed_Native` | `ca-app-pub-4484848805785455/3613157852` | Home & Discover feeds; **strictly 1 card after every 7 genuine organic cards**; clearly badged `"Sponsored"` |
| Interstitial | `Shyaam_Interstitial` | `ca-app-pub-4484848805785455/9412279440` | ~1 in 10 eligible tab switches & ordinary non-sensitive settings (theme toggle); **5-minute global cooldown**; never queued |
| Banner | `Shyaam_Leaderboard_Banner` | `ca-app-pub-4484848805785455/7913822957` | Fixed-height reserved slot in Leaderboard bottom bar and restrained slot in Home |
| Rewarded | `Shyaam_Rewarded_Urgency` | `ca-app-pub-4484848805785455/7846374342` | Optional 10-minute Urgency Boost for approved urgent requests; **SSV mandatory**; **1 per request**; **1 per 240 min**; **OFF by default** |

## 2. Test Ads Safety Guard (Pre-Approval Protection)
- Both Debug and Release builds currently keep `BuildConfig.USE_TEST_ADS = true` (`AdConfig.USE_TEST_ADS`) and serve Google's official test ad unit IDs.
- Backend `remote_config` defaults `liveAdsEnabled = false` and `rewardedUrgencyBoostEnabled = false`.
- Do **not** enable live production ad units until the backend is deployed, AdMob app review is approved, and UMP consent messages are published in the AdMob dashboard.

## 3. Required AdMob Privacy & Messaging (UMP) Dashboard Configuration
> **IMPORTANT PRE-LAUNCH REQUIREMENT:** The Android app integrates Google's User Messaging Platform (UMP) SDK (`AdConsentManager.kt`) and fails safely when offline or before messages exist, **but UMP consent dialogs will NOT display to EEA/UK/Switzerland users until you create and publish your consent message inside the AdMob console.**

Before enabling live ads or launching publicly:
1. Open **Google AdMob Console → Privacy & messaging**.
2. Create and publish a **European regulations (GDPR)** consent message linked to the Shyaam Android app (`com.aistudio.shyaam.cvyu`), including your published Privacy Policy URL (`dancinggammalabs@gmail.com`).
3. If targeting US state privacy jurisdictions, also publish a **US state regulations** message.
4. Test consent form presentation and the Profile → **Privacy & Ad Consent Options** entry point using a test device ID / EEA debug geography before public release.

## 4. Protected Flows (Zero Disruptive Ads)
`AdManager.setProtectedFlowActive(true)` blocks App Open, Interstitial, and Rewarded prompts whenever a user is inside:
- Login / Registration / Password reset
- Assistance request creation & private bill image upload (`CreateRequestScreen` steps 1–5)
- Offering help or filing a safety report (`AssistanceDetailScreen` sheets/dialogs)
- Privacy, recognition, password change, or account deletion dialogs (`ProfileScreen`)
- Administration Console (`AdminDashboardScreen`)

## 5. Configuring Rewarded SSV in AdMob Console
1. Deploy the backend behind HTTPS (`https://api.<your-domain>`).
2. In **Google AdMob Console → Apps → Shyaam → Ad units → `Shyaam_Rewarded_Urgency` → Advanced settings → Server-side verification**:
   - **Callback URL:** `https://api.<your-domain>/v1/ads/ssv/callback`
   - Click **Verify URL** — the backend verifies Google's ECDSA-SHA256 signature and ad unit ID and returns `200 OK`.
3. Keep `rewardedUrgencyBoostEnabled = false` in `remote_config` until end-to-end SSV logs and moderation/policy checks pass.
4. Note: Requests must be moderator-approved (`moderation_status = 'APPROVED'`) before they can qualify for an urgency boost.

## 6. Policy & Fairness Invariants
- Declining the Rewarded Urgency Boost imposes **zero penalty** — the request remains fairly ranked within its urgency tier.
- A boosted request NEVER leapfrogs a higher urgency tier (e.g., a boosted `URGENT` request never outranks a `CRITICAL` request).
- No native ads are inserted when a feed has fewer than 7 organic requests, and no two ads ever appear back-to-back.
