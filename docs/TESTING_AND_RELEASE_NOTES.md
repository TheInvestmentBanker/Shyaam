# Shyaam Production Testing & Google Play Release Notes

## 1. Automated Test Suites

### Backend Tests (`node --test backend/tests/core.test.js`)
Covers:
- Argon2id / scrypt password hashing & verification
- Urgency tier classification (`CRITICAL`, `URGENT`, `UPCOMING`, `NORMAL`)
- Tier-isolation invariant (boosted `URGENT` request never leapfrogs `CRITICAL` request)
- Boost eligibility rules (rejects normal requests, already-boosted requests, and disabled feature flag)
- AdMob SSV canonical query extraction & signature rejection for malformed/tampered callbacks
- Private document magic-byte & size validation (PDF, JPEG, PNG, WebP)

### Android JVM Unit Tests (`gradle :app:testDebugUnitTest`)
Covers:
- `ShyaamBusinessLogicTest`: Assistance lifecycle transitions, privacy display-name enforcement, INR & contact masking formatters, leaderboard eligibility & opt-out rules, Hall of Fame derivation
- `ProductionTransformationTest`:
  - `FeedAdPlacer.buildFeedSlots`: 0–6 cards → 0 ads; 7 cards → 1 ad after 7th; 14 cards → 2 ads; disabled flag → 0 ads
  - `AdFrequencyPolicy`: App Open 240-min cap, Interstitial 1-in-10 tab switches + 5-min global cooldown with no queuing, ordinary setting change cooldown, Rewarded 240-min cap + OFF-by-default flag, protected-flow suppression
  - `AdConfig`: serves Google official test ad unit IDs whenever `liveAdsEnabled == false`

## 2. Building Signed Release AAB for Google Play Store
1. Update `API_BASE_URL` in `app/build.gradle.kts` (`buildTypes.release`) to your production HTTPS domain (`https://api.<your-domain>/`).
2. Configure Play App Signing in Google Play Console and provide your upload keystore credentials via environment variables (never commit keystores or passwords into Git).
3. Run:
   ```bash
   gradle :app:bundleRelease
   ```
4. Upload `app/build/outputs/bundle/release/app-release.aab` to Play Console Internal Testing first.

## 3. Pre-Launch Checklist
- [ ] Oracle Cloud VPS provisioned, HTTPS certificate active, `/health` returns `200 OK`
- [ ] PostgreSQL migrations applied (`npm run migrate`) and daily backup cron verified
- [ ] First Admin account promoted via `psql`
- [ ] Android `API_BASE_URL` pointed to production HTTPS domain
- [ ] Play Console Data Safety form & Privacy Policy URL published
- [ ] AdMob `app-ads.txt` hosted on developer website root
- [ ] Keep `liveAdsEnabled = false` during internal testing; enable after AdMob app approval
- [ ] Configure AdMob SSV callback URL (`https://api.<your-domain>/v1/ads/ssv/callback`) and test before enabling `rewardedUrgencyBoostEnabled`
