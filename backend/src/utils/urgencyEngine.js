/**
 * Authoritative Shyaam Urgency & Fair Ranking Engine.
 *
 * Tier hierarchy (strictly enforced — a lower tier can NEVER overtake a higher tier,
 * even with an active 10-minute rewarded urgency boost):
 *   1. CRITICAL : overdue or due within 24 hours  (tierWeight = 4000)
 *   2. URGENT   : due within 72 hours             (tierWeight = 3000)
 *   3. UPCOMING : due within 7 days (168 hours)   (tierWeight = 2000)
 *   4. NORMAL   : due after 7 days                (tierWeight = 1000)
 *
 * Within a tier, the score (bounded strictly to [0, 999]) combines:
 *   - Verification trust band: VERIFIED / DOCUMENT_MATCHED get +500; SUBMITTED / UNDER_REVIEW get +0
 *     (unverified requests can NEVER outrank verified requests in the same tier)
 *   - Remaining deadline proximity: up to +220
 *   - Outstanding coverage need (unmet ratio): up to +100
 *   - Submission age fairness (older unfulfilled requests gently rise): up to +60
 *   - Active 10-minute Urgency Boost (server-verified only, strictly within-tier): +110
 *     (Note: +110 stays strictly inside the tier & verification band, never jumping tiers or
 *     letting an unverified request jump over a verified request, and declining an ad imposes 0 penalty.)
 */

export const URGENCY_TIERS = Object.freeze({
  CRITICAL: 'CRITICAL',
  URGENT: 'URGENT',
  UPCOMING: 'UPCOMING',
  NORMAL: 'NORMAL'
});

const TIER_BASE_WEIGHT = Object.freeze({
  CRITICAL: 4000,
  URGENT: 3000,
  UPCOMING: 2000,
  NORMAL: 1000
});

const HOUR_MS = 60 * 60 * 1000;
const DAY_MS = 24 * HOUR_MS;
export const DUE_DATE_MAX_PAST_DAYS = 30;
export const DUE_DATE_MAX_FUTURE_DAYS = 365;

export function validateDueDateBounds(dueDateInput, nowMs = Date.now()) {
  const dueMs = dueDateInput instanceof Date ? dueDateInput.getTime() : new Date(dueDateInput).getTime();
  if (!Number.isFinite(dueMs)) {
    return { valid: false, code: 'INVALID_DUE_DATE', message: 'Please provide a valid bill due date.' };
  }
  const minMs = nowMs - DUE_DATE_MAX_PAST_DAYS * DAY_MS;
  const maxMs = nowMs + DUE_DATE_MAX_FUTURE_DAYS * DAY_MS;
  if (dueMs < minMs) {
    return {
      valid: false,
      code: 'DUE_DATE_TOO_OLD',
      message: `Bill due date cannot be more than ${DUE_DATE_MAX_PAST_DAYS} days in the past.`
    };
  }
  if (dueMs > maxMs) {
    return {
      valid: false,
      code: 'DUE_DATE_TOO_FAR',
      message: `Bill due date cannot be more than ${DUE_DATE_MAX_FUTURE_DAYS} days in the future.`
    };
  }
  return { valid: true, dueMs };
}

export function canModifyDueDate(existingRequest, nextDueMs) {
  if (!existingRequest) return { allowed: false, code: 'REQUEST_NOT_FOUND', message: 'Request not found.' };
  const currentDueMs = new Date(existingRequest.due_date ?? existingRequest.dueDate).getTime();
  const isShortening = nextDueMs < currentDueMs;
  const verificationStatus = existingRequest.verification_status ?? existingRequest.verificationStatus;
  const boostUsed = Boolean(existingRequest.boost_used ?? existingRequest.boostUsed);

  if (isShortening && (isVerifiedStatus(verificationStatus) || boostUsed)) {
    return {
      allowed: false,
      code: 'DUE_DATE_SHORTEN_FORBIDDEN',
      message: 'Verified or previously boosted requests cannot have their due date moved earlier.'
    };
  }
  return { allowed: true };
}

export function classifyUrgencyTier(dueDateInput, nowMs = Date.now()) {
  const dueMs = dueDateInput instanceof Date ? dueDateInput.getTime() : new Date(dueDateInput).getTime();
  if (!Number.isFinite(dueMs)) return URGENCY_TIERS.NORMAL;
  const hoursRemaining = (dueMs - nowMs) / HOUR_MS;
  if (hoursRemaining <= 24) return URGENCY_TIERS.CRITICAL;
  if (hoursRemaining <= 72) return URGENCY_TIERS.URGENT;
  if (hoursRemaining <= 168) return URGENCY_TIERS.UPCOMING;
  return URGENCY_TIERS.NORMAL;
}

export function isBoostCurrentlyActive(boostActiveUntil, nowMs = Date.now()) {
  if (!boostActiveUntil) return false;
  const untilMs = boostActiveUntil instanceof Date
    ? boostActiveUntil.getTime()
    : new Date(boostActiveUntil).getTime();
  return Number.isFinite(untilMs) && untilMs > nowMs;
}

export function isVerifiedStatus(verificationStatus) {
  return verificationStatus === 'VERIFIED' || verificationStatus === 'DOCUMENT_MATCHED';
}

export function calculateUrgencyRanking(request, nowMs = Date.now()) {
  const tier = classifyUrgencyTier(request.dueDate ?? request.due_date, nowMs);
  const tierBase = TIER_BASE_WEIGHT[tier];

  const verificationStatus = request.verificationStatus ?? request.verification_status ?? 'SUBMITTED';
  const verifiedBand = isVerifiedStatus(verificationStatus) ? 500 : 0;

  const dueMs = new Date(request.dueDate ?? request.due_date).getTime();
  const hoursRemaining = Math.max(0, (dueMs - nowMs) / HOUR_MS);

  // Deadline proximity within tier (0..220)
  let proximityScore = 0;
  if (tier === URGENCY_TIERS.CRITICAL) {
    proximityScore = Math.max(0, Math.min(220, ((24 - Math.min(hoursRemaining, 24)) / 24) * 220));
  } else if (tier === URGENCY_TIERS.URGENT) {
    proximityScore = Math.max(0, Math.min(220, ((72 - Math.min(hoursRemaining, 72)) / 48) * 220));
  } else if (tier === URGENCY_TIERS.UPCOMING) {
    proximityScore = Math.max(0, Math.min(220, ((168 - Math.min(hoursRemaining, 168)) / 96) * 220));
  } else {
    const daysRemaining = Math.min(hoursRemaining / 24, 90);
    proximityScore = Math.max(0, Math.min(220, ((90 - daysRemaining) / 90) * 220));
  }

  // Unmet coverage ratio (0..100): requests with less confirmed coverage get fair priority
  const billAmount = Number(request.billAmount ?? request.bill_amount ?? 0);
  const confirmed = Number(request.amountConfirmedSoFar ?? request.amount_confirmed_so_far ?? 0);
  const unmetRatio = billAmount > 0 ? Math.max(0, Math.min(1, (billAmount - confirmed) / billAmount)) : 1;
  const unmetScore = unmetRatio * 100;

  // Submission age fairness (0..60, caps at 14 days)
  const createdMs = new Date(request.createdAt ?? request.created_at ?? nowMs).getTime();
  const ageDays = Math.max(0, Math.min(14, (nowMs - createdMs) / (24 * HOUR_MS)));
  const ageScore = (ageDays / 14) * 60;

  // Temporary server-verified boost (+110 strictly within tier & verification band)
  const boostActive = isBoostCurrentlyActive(request.boostActiveUntil ?? request.boost_active_until, nowMs);
  const boostBonus = boostActive ? 110 : 0;

  // Intra-band score stays strictly within [0, 490] so verifiedBand (+500) and tierBase (+1000) never invert
  const intraBand = Math.min(490, proximityScore + unmetScore + ageScore + boostBonus);
  const score = Number((tierBase + verifiedBand + intraBand).toFixed(4));

  return {
    urgencyTier: tier,
    urgencyScore: score,
    boostActive
  };
}

/**
 * Evaluates whether a request is eligible for the optional 10-minute Rewarded Urgency Boost.
 * Rules:
 *  - Remote feature flag `rewardedUrgencyBoostEnabled` must be true.
 *  - Request must belong to the requesting user.
 *  - Request must be active (not closed, rejected, expired, withdrawn, or already mutually confirmed).
 *  - Request must be algorithmically urgent (CRITICAL or URGENT tier — due within 72h).
 *  - Request must not have already used its single allowed boost (`boost_used === false`).
 *  - User must not have used a rewarded urgency boost in the last `rewardedFrequencyMinutes` (default 240 min).
 */
export function evaluateBoostEligibility({
  request,
  userId,
  remoteConfig,
  lastUserBoostAt,
  nowMs = Date.now()
}) {
  if (!remoteConfig?.rewardedUrgencyBoostEnabled) {
    return { eligible: false, reason: 'FEATURE_DISABLED' };
  }
  if (!request || request.beneficiary_id !== userId) {
    return { eligible: false, reason: 'NOT_REQUEST_OWNER' };
  }
  const moderationStatus = request.moderation_status ?? request.moderationStatus ?? 'PENDING_REVIEW';
  if (moderationStatus !== 'APPROVED') {
    return { eligible: false, reason: 'NOT_APPROVED' };
  }
  const closedStatuses = new Set(['CLOSED', 'REJECTED', 'EXPIRED', 'WITHDRAWN', 'MUTUALLY_CONFIRMED', 'DOCUMENTED']);
  if (closedStatuses.has(request.assistance_status)) {
    return { eligible: false, reason: 'REQUEST_NOT_ACTIVE' };
  }
  if (request.boost_used) {
    return { eligible: false, reason: 'ALREADY_BOOSTED_ONCE' };
  }
  const tier = classifyUrgencyTier(request.due_date, nowMs);
  if (tier !== URGENCY_TIERS.CRITICAL && tier !== URGENCY_TIERS.URGENT) {
    return { eligible: false, reason: 'NOT_URGENT_TIER' };
  }
  const cooldownMinutes = Number(remoteConfig.rewardedFrequencyMinutes || 240);
  if (lastUserBoostAt) {
    const elapsedMs = nowMs - new Date(lastUserBoostAt).getTime();
    const cooldownMs = cooldownMinutes * 60 * 1000;
    if (elapsedMs < cooldownMs) {
      return {
        eligible: false,
        reason: 'USER_COOLDOWN_ACTIVE',
        nextEligibleAt: new Date(new Date(lastUserBoostAt).getTime() + cooldownMs).toISOString()
      };
    }
  }
  return {
    eligible: true,
    reason: 'ELIGIBLE',
    urgencyTier: tier,
    durationMinutes: Number(remoteConfig.urgencyBoostDurationMinutes || 10)
  };
}

export function sortRequestsByAuthoritativeUrgency(requests, nowMs = Date.now()) {
  return [...requests]
    .map((req) => {
      const calc = calculateUrgencyRanking(req, nowMs);
      return {
        ...req,
        urgency_tier: calc.urgencyTier,
        urgency_score: calc.urgencyScore,
        boost_active: calc.boostActive
      };
    })
    .sort((a, b) => {
      if (b.urgency_score !== a.urgency_score) return b.urgency_score - a.urgency_score;
      const dueDiff = new Date(a.due_date).getTime() - new Date(b.due_date).getTime();
      if (dueDiff !== 0) return dueDiff;
      return new Date(a.created_at).getTime() - new Date(b.created_at).getTime();
    });
}
