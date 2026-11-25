import express from 'express';
import { withTransaction, query } from '../../db/pool.js';
import { ssvRateLimiter } from '../../middleware/rateLimiter.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { env } from '../../config/env.js';
import { getAdsRemoteConfig } from '../../services/configService.js';
import {
  verifyAdmobSsvCallback,
  parseSsvCustomData,
  isValidUuid,
  matchesConfiguredAdUnit
} from '../../utils/admobSsv.js';
import { calculateUrgencyRanking, evaluateBoostEligibility } from '../../utils/urgencyEngine.js';
import { recordAuditEvent } from '../../services/auditService.js';
import { createNotification } from '../../services/notificationService.js';

const router = express.Router();

/**
 * Public remote feature configuration for ads and frequency limits.
 * Note: `rewardedUrgencyBoostEnabled` and `liveAdsEnabled` default to `false` until approved.
 */
router.get('/config', asyncHandler(async (_req, res) => {
  const config = await getAdsRemoteConfig();
  res.json({ config });
}));

/**
 * Google AdMob Rewarded Server-Side Verification (SSV) callback.
 * Google sends a GET request with query params:
 *   ad_network, ad_unit, custom_data, key_id, reward_amount, reward_item, signature, timestamp, transaction_id, user_id
 *
 * Security & Fairness invariants enforced here:
 *  1. Verifies ECDSA-SHA256 signature against Google's official verifier-keys.json.
 *  2. Enforces `rewardedUrgencyBoostEnabled === true` remote flag and expected `ad_unit`.
 *  3. Replay protection: rejects duplicate `transaction_id` idempotently.
 *  4. Verifies user ownership, active urgent status, 1 boost per request, and 240-min per-user cooldown.
 *  5. Grants an authoritative 10-minute server-side `boost_active_until` within the request's own urgency tier.
 */
router.get('/ssv/callback', ssvRateLimiter, asyncHandler(async (req, res) => {
  const rawQuery = req.originalUrl.includes('?') ? req.originalUrl.slice(req.originalUrl.indexOf('?') + 1) : '';
  const verification = await verifyAdmobSsvCallback(rawQuery, req.query);
  if (!verification.valid) {
    throw new AppError(400, 'INVALID_SSV_SIGNATURE', `SSV signature verification failed: ${verification.reason}`);
  }

  const transactionId = String(req.query.transaction_id || '').trim();
  const userId = String(req.query.user_id || '').trim();
  const adUnitId = String(req.query.ad_unit || '').trim();
  const rewardItem = String(req.query.reward_item || 'urgency_boost_10m').trim();
  const rewardAmount = Math.max(1, Number(req.query.reward_amount || 1));
  const customData = parseSsvCustomData(req.query.custom_data ? String(req.query.custom_data) : '');

  if (!transactionId || !isValidUuid(userId) || !customData?.requestId) {
    throw new AppError(400, 'INVALID_SSV_PAYLOAD', 'Missing or invalid transaction_id, user_id, or requestId in custom_data.');
  }

  const remoteConfig = await getAdsRemoteConfig();
  const allowTestUnit = !remoteConfig.liveAdsEnabled;
  if (!matchesConfiguredAdUnit(adUnitId, env.admob.rewardedAdUnitId, allowTestUnit)) {
    throw new AppError(400, 'INVALID_AD_UNIT', 'Callback ad_unit does not match the configured rewarded ad unit.');
  }

  // Idempotent replay check
  const existingTx = await query(
    `SELECT id, boost_expires_at FROM rewarded_ad_transactions WHERE transaction_id = $1`,
    [transactionId]
  );
  if (existingTx.rows.length > 0) {
    return res.status(200).json({
      status: 'ALREADY_PROCESSED',
      boostActiveUntil: new Date(existingTx.rows[0].boost_expires_at).getTime()
    });
  }

  const result = await withTransaction(async (client) => {
    const reqRes = await client.query(`SELECT * FROM assistance_requests WHERE id = $1 FOR UPDATE`, [
      customData.requestId
    ]);
    const requestRow = reqRes.rows[0];

    const lastBoostRes = await client.query(
      `SELECT created_at FROM rewarded_ad_transactions
       WHERE user_id = $1 AND ssv_verified = TRUE
       ORDER BY created_at DESC LIMIT 1`,
      [userId]
    );

    const eligibility = evaluateBoostEligibility({
      request: requestRow,
      userId,
      remoteConfig,
      lastUserBoostAt: lastBoostRes.rows[0]?.created_at || null
    });

    if (!eligibility.eligible) {
      throw new AppError(409, `BOOST_INELIGIBLE_${eligibility.reason}`, `Request is not eligible for urgency boost (${eligibility.reason}).`);
    }

    const durationMinutes = Number(remoteConfig.urgencyBoostDurationMinutes || 10);
    const now = new Date();
    const expiresAt = new Date(now.getTime() + durationMinutes * 60 * 1000);

    await client.query(
      `INSERT INTO rewarded_ad_transactions (
         transaction_id, user_id, request_id, ad_unit_id, reward_item,
         reward_amount, ssv_verified, ssv_key_id, boost_starts_at, boost_expires_at
       )
       VALUES ($1, $2, $3, $4, $5, $6, TRUE, $7, $8, $9)`,
      [
        transactionId,
        userId,
        requestRow.id,
        adUnitId || 'unknown',
        rewardItem,
        rewardAmount,
        verification.keyId || null,
        now,
        expiresAt
      ]
    );

    const updatedRanking = calculateUrgencyRanking(
      { ...requestRow, boost_active_until: expiresAt },
      now.getTime()
    );

    await client.query(
      `UPDATE assistance_requests
       SET boost_used = TRUE,
           boost_active_until = $1,
           urgency_tier = $2,
           urgency_score = $3,
           updated_at = NOW()
       WHERE id = $4`,
      [expiresAt, updatedRanking.urgencyTier, updatedRanking.urgencyScore, requestRow.id]
    );

    return { requestId: requestRow.id, expiresAt, durationMinutes };
  });

  await recordAuditEvent({
    actorId: userId,
    actorRole: 'USER',
    eventType: 'URGENCY_BOOST_GRANTED_SSV',
    targetType: 'assistance_request',
    targetId: result.requestId,
    metadata: { transactionId, durationMinutes: result.durationMinutes },
    ipAddress: req.ip
  });

  await createNotification({
    userId,
    title: 'Urgency Boost Active',
    message: `Your urgent request has a ${result.durationMinutes}-minute visibility boost within its urgency tier.`,
    type: 'URGENCY_BOOST_ACTIVATED',
    relatedId: result.requestId
  });

  return res.status(200).json({
    status: 'BOOST_APPLIED',
    requestId: result.requestId,
    boostActiveUntil: result.expiresAt.getTime()
  });
}));

export default router;
