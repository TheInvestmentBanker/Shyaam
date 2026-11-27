import express from 'express';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { requireAuth } from '../../middleware/auth.js';
import {
  contactOfferIpLimiter,
  contactOfferAccountLimiter,
  contactConsentAccountLimiter
} from '../../middleware/rateLimiter.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { formatContactRequest } from '../../utils/mappers.js';
import {
  STRUCTURED_CONTACT_CHANNELS,
  selectSharedMethodsForConsent,
  buildAuthorizedSharedContacts,
  evaluateContactRetrievalAuthorization
} from '../../utils/contactValidation.js';
import { createNotification } from '../../services/notificationService.js';
import { recordAuditEvent } from '../../services/auditService.js';

const router = express.Router();

const createContactSchema = z.object({
  assistanceRequestId: z.string().uuid(),
  introductionMessage: z.string().trim().max(1000).optional().default('')
});

// Supports BOTH the new two-step accept flow (empty body: accept offer without revealing contact details)
// AND legacy single-step clients passing { selectedChannels, sharedContactDetail }.
const acceptContactSchema = z
  .object({
    selectedChannels: z
      .array(z.enum(['PHONE', 'WHATSAPP', 'EMAIL', 'INSTAGRAM', 'FACEBOOK', 'INSTITUTION_DETAILS']))
      .min(1)
      .optional(),
    sharedContactDetail: z.string().trim().min(4).max(300).optional()
  })
  .optional()
  .default({});

const grantConsentSchema = z.object({
  selectedChannels: z.array(z.enum(STRUCTURED_CONTACT_CHANNELS)).min(1),
  // Optional fallback ONLY for legacy requests submitted before per-request contact preferences existed
  fallbackSharedContactDetail: z.string().trim().min(4).max(300).optional()
});

export const contactSchemas = {
  createContactSchema,
  acceptContactSchema,
  grantConsentSchema
};

const CLOSED_OR_INELIGIBLE_REQUEST_STATUSES = new Set([
  'CLOSED',
  'REJECTED',
  'EXPIRED',
  'WITHDRAWN',
  'MUTUALLY_CONFIRMED',
  'DOCUMENTED'
]);

const CONTACT_SELECT = `
  SELECT cr.*,
         donor.display_name AS donor_display_name,
         donor.city AS donor_city,
         donor.account_status AS donor_account_status,
         ben.display_name AS beneficiary_display_name,
         ben.full_name AS beneficiary_full_name,
         ben.account_status AS beneficiary_account_status,
         ar.institution_name,
         ar.category,
         ar.public_visibility,
         ar.moderation_status AS request_moderation_status,
         ar.assistance_status AS request_assistance_status,
         rcp.whatsapp_number AS pref_whatsapp_number,
         rcp.alternative_email AS pref_alternative_email,
         rcp.instagram_url AS pref_instagram_url,
         rcp.facebook_url AS pref_facebook_url,
         cc.id AS consent_id,
         cc.selected_channels,
         cc.shared_contact_detail,
         cc.shared_methods,
         cc.consent_status,
         cc.granted_at AS consent_granted_at,
         cc.revoked_at AS consent_revoked_at
  FROM contact_requests cr
  JOIN users donor ON donor.id = cr.donor_id
  JOIN users ben ON ben.id = cr.beneficiary_id
  JOIN assistance_requests ar ON ar.id = cr.assistance_request_id
  LEFT JOIN request_contact_preferences rcp ON rcp.request_id = cr.assistance_request_id
  LEFT JOIN contact_consents cc ON cc.contact_request_id = cr.id
`;

function buildAuthorizationContext(row, requesterId) {
  return evaluateContactRetrievalAuthorization({
    requesterId,
    contactRequest: row
      ? {
          id: row.id,
          donor_id: row.donor_id,
          beneficiary_id: row.beneficiary_id,
          status: row.status
        }
      : null,
    consent: row?.consent_id
      ? {
          id: row.consent_id,
          consent_status: row.consent_status
        }
      : null,
    requestRow: row
      ? {
          moderation_status: row.request_moderation_status,
          assistance_status: row.request_assistance_status
        }
      : null,
    helperAccountStatus: row?.donor_account_status,
    beneficiaryAccountStatus: row?.beneficiary_account_status
  });
}

function summarizeSharedChannelsLabel(channels) {
  const labels = {
    WHATSAPP: 'WhatsApp',
    EMAIL: 'Email',
    INSTAGRAM: 'Instagram',
    FACEBOOK: 'Facebook'
  };
  return channels.map((c) => labels[c] || c).join(', ');
}

/**
 * Helper submits an Offer of Assistance on an approved request.
 * Optional short message supported; strictly rate-limited and duplicate-protected.
 */
router.post(
  '/',
  contactOfferIpLimiter,
  requireAuth,
  contactOfferAccountLimiter,
  asyncHandler(async (req, res) => {
    const input = createContactSchema.parse(req.body);

    const reqRes = await query(
      `SELECT ar.id, ar.beneficiary_id, ar.institution_name, ar.assistance_status, ar.moderation_status,
              u.account_status AS beneficiary_account_status
       FROM assistance_requests ar
       JOIN users u ON u.id = ar.beneficiary_id
       WHERE ar.id = $1`,
      [input.assistanceRequestId]
    );
    const request = reqRes.rows[0];
    if (!request || request.moderation_status !== 'APPROVED' || request.beneficiary_account_status !== 'ACTIVE') {
      throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
    }
    if (request.beneficiary_id === req.user.id) {
      throw new AppError(400, 'SELF_CONTACT_FORBIDDEN', 'You cannot send a help offer to your own request.');
    }
    if (CLOSED_OR_INELIGIBLE_REQUEST_STATUSES.has(request.assistance_status)) {
      throw new AppError(400, 'REQUEST_CLOSED', 'This assistance request is no longer accepting new offers.');
    }

    let createdId;
    try {
      createdId = await withTransaction(async (client) => {
        const inserted = await client.query(
          `INSERT INTO contact_requests (donor_id, beneficiary_id, assistance_request_id, introduction_message)
           VALUES ($1, $2, $3, $4)
           RETURNING id`,
          [req.user.id, request.beneficiary_id, request.id, input.introductionMessage]
        );
        await client.query(
          `UPDATE assistance_requests
           SET assistance_status = CASE WHEN assistance_status = 'AVAILABLE' THEN 'CONTACT_REQUESTED' ELSE assistance_status END,
               updated_at = NOW()
           WHERE id = $1`,
          [request.id]
        );
        return inserted.rows[0].id;
      });
    } catch (err) {
      if (err?.code === '23505') {
        throw new AppError(409, 'OFFER_ALREADY_EXISTS', 'You already have an active offer for this request.');
      }
      throw err;
    }

    await createNotification({
      userId: request.beneficiary_id,
      title: 'New Offer of Assistance',
      message: `${req.user.display_name} offered to help with your ${request.institution_name} request. Review the offer and decide whether to accept and share contact details.`,
      type: 'CONTACT_REQUEST_RECEIVED',
      relatedId: createdId
    });

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: 'USER',
      eventType: 'CONTACT_OFFER_CREATED',
      targetType: 'contact_request',
      targetId: createdId,
      metadata: { assistanceRequestId: request.id },
      ipAddress: req.ip
    });

    const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [createdId]);
    res.status(201).json({
      contactRequest: formatContactRequest(full.rows[0], {
        includeConsentDetail: false,
        includeAvailableChannels: false
      })
    });
  })
);

/**
 * Helper views offers they have submitted.
 * Private contact details are included ONLY when all 6 server-side consent & eligibility invariants pass.
 */
router.get('/sent', requireAuth, asyncHandler(async (req, res) => {
  const rows = await query(
    `${CONTACT_SELECT} WHERE cr.donor_id = $1 ORDER BY cr.created_at DESC LIMIT 100`,
    [req.user.id]
  );
  res.json({
    items: rows.rows.map((r) => {
      const authz = buildAuthorizationContext(r, req.user.id);
      return formatContactRequest(r, {
        includeConsentDetail: authz.allowed,
        includeAvailableChannels: false
      });
    })
  });
}));

/**
 * Beneficiary views incoming offers for their requests.
 * Includes `availableContactChannels` (method names only, no PII values) so the beneficiary
 * can select which configured methods to share per helper after accepting.
 */
router.get('/received', requireAuth, asyncHandler(async (req, res) => {
  const rows = await query(
    `${CONTACT_SELECT} WHERE cr.beneficiary_id = $1 ORDER BY cr.created_at DESC LIMIT 100`,
    [req.user.id]
  );
  res.json({
    items: rows.rows.map((r) => {
      const authz = buildAuthorizationContext(r, req.user.id);
      return formatContactRequest(r, {
        includeConsentDetail: authz.allowed,
        includeAvailableChannels: true
      });
    })
  });
}));

/**
 * Beneficiary accepts a pending help offer.
 * - Two-step mode (default): empty body accepts the offer WITHOUT revealing any contact details.
 *   Beneficiary then explicitly calls POST /v1/contacts/:id/consent to choose channels to share.
 * - Legacy mode: if older clients pass both `selectedChannels` and `sharedContactDetail`,
 *   preserves backward-compatible single-step grant.
 */
router.post(
  '/:id/accept',
  requireAuth,
  contactConsentAccountLimiter,
  asyncHandler(async (req, res) => {
    const input = acceptContactSchema.parse(req.body || {});
    const existing = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [req.params.id]);
    const cr = existing.rows[0];
    if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
    if (cr.beneficiary_id !== req.user.id) {
      throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can accept this help offer.');
    }
    if (cr.status !== 'PENDING') {
      throw new AppError(400, 'INVALID_STATE', 'Only pending contact requests can be accepted.');
    }
    if (
      cr.request_moderation_status !== 'APPROVED' ||
      CLOSED_OR_INELIGIBLE_REQUEST_STATUSES.has(cr.request_assistance_status)
    ) {
      throw new AppError(400, 'REQUEST_INELIGIBLE', 'This assistance request is no longer eligible to accept offers.');
    }
    if (cr.donor_account_status !== 'ACTIVE') {
      throw new AppError(400, 'HELPER_ACCOUNT_INACTIVE', 'This helper account is currently not active.');
    }

    const isLegacyInlineGrant =
      Array.isArray(input?.selectedChannels) &&
      input.selectedChannels.length > 0 &&
      typeof input?.sharedContactDetail === 'string' &&
      input.sharedContactDetail.length >= 4;

    await withTransaction(async (client) => {
      await client.query(
        `UPDATE contact_requests SET status = 'ACCEPTED', accepted_at = NOW() WHERE id = $1`,
        [cr.id]
      );

      if (isLegacyInlineGrant) {
        await client.query(
          `INSERT INTO contact_consents (
             contact_request_id, assistance_request_id, beneficiary_id, donor_id,
             selected_channels, shared_contact_detail, shared_methods, consent_status
           )
           VALUES ($1, $2, $3, $4, $5, $6, '{}'::jsonb, 'GRANTED')
           ON CONFLICT (contact_request_id)
           DO UPDATE SET selected_channels = EXCLUDED.selected_channels,
                         shared_contact_detail = EXCLUDED.shared_contact_detail,
                         consent_status = 'GRANTED',
                         granted_at = NOW(),
                         revoked_at = NULL`,
          [cr.id, cr.assistance_request_id, req.user.id, cr.donor_id, input.selectedChannels, input.sharedContactDetail]
        );
      }

      await client.query(
        `UPDATE assistance_requests
         SET assistance_status = CASE
               WHEN assistance_status IN ('AVAILABLE', 'CONTACT_REQUESTED') THEN 'CONNECTED'
               ELSE assistance_status
             END,
             updated_at = NOW()
         WHERE id = $1`,
        [cr.assistance_request_id]
      );
    });

    if (isLegacyInlineGrant) {
      await createNotification({
        userId: cr.donor_id,
        title: 'Offer Accepted & Contact Shared',
        message: 'The beneficiary accepted your help offer and shared selected contact methods. Open Shyaam to connect.',
        type: 'CONTACT_CONSENT_GRANTED',
        relatedId: cr.id
      });
      await recordAuditEvent({
        actorId: req.user.id,
        actorRole: 'USER',
        eventType: 'CONTACT_CONSENT_GRANTED',
        targetType: 'contact_request',
        targetId: cr.id,
        metadata: { assistanceRequestId: cr.assistance_request_id, channels: input.selectedChannels },
        ipAddress: req.ip
      });
    } else {
      await createNotification({
        userId: cr.donor_id,
        title: 'Help Offer Accepted',
        message: `Your offer for ${cr.institution_name} was accepted. The beneficiary will choose which contact details to share with you.`,
        type: 'CONTACT_OFFER_ACCEPTED',
        relatedId: cr.id
      });
      await recordAuditEvent({
        actorId: req.user.id,
        actorRole: 'USER',
        eventType: 'CONTACT_OFFER_ACCEPTED',
        targetType: 'contact_request',
        targetId: cr.id,
        metadata: { assistanceRequestId: cr.assistance_request_id },
        ipAddress: req.ip
      });
    }

    const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
    const refreshed = full.rows[0];
    const authz = buildAuthorizationContext(refreshed, req.user.id);
    res.json({
      contactRequest: formatContactRequest(refreshed, {
        includeConsentDetail: authz.allowed,
        includeAvailableChannels: true
      })
    });
  })
);

/**
 * Step 2: Beneficiary explicitly chooses which contact methods to share with an accepted helper.
 * Per-helper consent is stored independently for each accepted offer and can be updated or revoked anytime.
 */
router.post(
  '/:id/consent',
  requireAuth,
  contactConsentAccountLimiter,
  asyncHandler(async (req, res) => {
    const input = grantConsentSchema.parse(req.body);
    const existing = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [req.params.id]);
    const cr = existing.rows[0];
    if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
    if (cr.beneficiary_id !== req.user.id) {
      throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can grant contact-sharing consent.');
    }
    if (cr.status !== 'ACCEPTED') {
      throw new AppError(400, 'OFFER_NOT_ACCEPTED', 'Accept the help offer before sharing contact details.');
    }
    if (
      cr.request_moderation_status !== 'APPROVED' ||
      CLOSED_OR_INELIGIBLE_REQUEST_STATUSES.has(cr.request_assistance_status)
    ) {
      throw new AppError(400, 'REQUEST_INELIGIBLE', 'Contact details cannot be shared for an inactive request.');
    }
    if (cr.donor_account_status !== 'ACTIVE' || cr.beneficiary_account_status !== 'ACTIVE') {
      throw new AppError(400, 'ACCOUNT_INELIGIBLE', 'Both accounts must be active to share contact details.');
    }

    const preferencesRow = {
      whatsapp_number: cr.pref_whatsapp_number,
      alternative_email: cr.pref_alternative_email,
      instagram_url: cr.pref_instagram_url,
      facebook_url: cr.pref_facebook_url
    };
    const hasConfiguredPreferences = Boolean(
      preferencesRow.whatsapp_number ||
        preferencesRow.alternative_email ||
        preferencesRow.instagram_url ||
        preferencesRow.facebook_url
    );

    let selectedChannels;
    let sharedMethods;
    let summaryDetail = '';

    if (hasConfiguredPreferences) {
      const selected = selectSharedMethodsForConsent(input.selectedChannels, preferencesRow);
      selectedChannels = selected.selectedChannels;
      sharedMethods = selected.sharedMethods;
      summaryDetail = summarizeSharedChannelsLabel(selectedChannels);
    } else if (input.fallbackSharedContactDetail) {
      selectedChannels = [...new Set(input.selectedChannels)];
      sharedMethods = {};
      summaryDetail = input.fallbackSharedContactDetail;
    } else {
      throw new AppError(
        400,
        'CONTACT_PREFERENCES_MISSING',
        'No preferred contact details are saved on this request. Please update your request contact details first.'
      );
    }

    await withTransaction(async (client) => {
      await client.query(
        `INSERT INTO contact_consents (
           contact_request_id, assistance_request_id, beneficiary_id, donor_id,
           selected_channels, shared_contact_detail, shared_methods, consent_status, granted_at, revoked_at
         )
         VALUES ($1, $2, $3, $4, $5, $6, $7::jsonb, 'GRANTED', NOW(), NULL)
         ON CONFLICT (contact_request_id)
         DO UPDATE SET assistance_request_id = EXCLUDED.assistance_request_id,
                       donor_id = EXCLUDED.donor_id,
                       selected_channels = EXCLUDED.selected_channels,
                       shared_contact_detail = EXCLUDED.shared_contact_detail,
                       shared_methods = EXCLUDED.shared_methods,
                       consent_status = 'GRANTED',
                       granted_at = NOW(),
                       revoked_at = NULL`,
        [
          cr.id,
          cr.assistance_request_id,
          req.user.id,
          cr.donor_id,
          selectedChannels,
          summaryDetail,
          JSON.stringify(sharedMethods)
        ]
      );
    });

    // Privacy invariant: NEVER include phone numbers, email addresses, or URLs in notifications
    await createNotification({
      userId: cr.donor_id,
      title: 'Contact Information Shared',
      message: `The beneficiary shared selected contact methods for ${cr.institution_name}. Open the app to reach out directly.`,
      type: 'CONTACT_DETAILS_SHARED',
      relatedId: cr.id
    });

    // Privacy invariant: NEVER log raw contact values in audit metadata
    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: 'USER',
      eventType: 'CONTACT_CONSENT_GRANTED',
      targetType: 'contact_request',
      targetId: cr.id,
      metadata: {
        assistanceRequestId: cr.assistance_request_id,
        helperId: cr.donor_id,
        selectedChannels
      },
      ipAddress: req.ip
    });

    const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
    res.json({
      contactRequest: formatContactRequest(full.rows[0], {
        includeConsentDetail: true,
        includeAvailableChannels: true
      })
    });
  })
);

/**
 * Beneficiary declines a pending help offer. Never reveals contact details.
 */
router.post('/:id/reject', requireAuth, asyncHandler(async (req, res) => {
  const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
  const cr = existing.rows[0];
  if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
  if (cr.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can decline this contact request.');
  }
  if (cr.status !== 'PENDING') {
    throw new AppError(400, 'INVALID_STATE', 'Only pending contact requests can be declined.');
  }

  await query(`UPDATE contact_requests SET status = 'REJECTED', rejected_at = NOW() WHERE id = $1`, [cr.id]);

  await createNotification({
    userId: cr.donor_id,
    title: 'Offer Declined',
    message: 'The beneficiary has chosen not to proceed with your offer of assistance.',
    type: 'CONTACT_REQUEST_REJECTED',
    relatedId: cr.id
  });

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'USER',
    eventType: 'CONTACT_REJECTED',
    targetType: 'contact_request',
    targetId: cr.id,
    metadata: { assistanceRequestId: cr.assistance_request_id },
    ipAddress: req.ip
  });

  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
  res.json({
    contactRequest: formatContactRequest(full.rows[0], {
      includeConsentDetail: false,
      includeAvailableChannels: true
    })
  });
}));

router.post('/:id/cancel', requireAuth, asyncHandler(async (req, res) => {
  const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
  const cr = existing.rows[0];
  if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
  if (cr.donor_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the sender can cancel this help offer.');
  }
  if (cr.status !== 'PENDING') {
    throw new AppError(400, 'INVALID_STATE', 'Only pending offers can be cancelled.');
  }

  await query(`UPDATE contact_requests SET status = 'CANCELLED' WHERE id = $1`, [cr.id]);
  res.json({ success: true });
}));

/**
 * Beneficiary revokes contact-sharing consent for a specific helper.
 * Preserves historical consent record for audit purposes while blocking all future retrieval.
 */
router.post(
  '/:id/revoke-consent',
  requireAuth,
  contactConsentAccountLimiter,
  asyncHandler(async (req, res) => {
    const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
    const cr = existing.rows[0];
    if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
    if (cr.beneficiary_id !== req.user.id) {
      throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can revoke contact consent.');
    }

    const updated = await query(
      `UPDATE contact_consents
       SET consent_status = 'REVOKED', revoked_at = NOW()
       WHERE contact_request_id = $1
       RETURNING id`,
      [cr.id]
    );
    if (updated.rows.length === 0) {
      throw new AppError(400, 'CONSENT_NOT_FOUND', 'No active contact-sharing consent exists for this offer.');
    }

    await createNotification({
      userId: cr.donor_id,
      title: 'Contact Sharing Revoked',
      message: 'The beneficiary has revoked contact-sharing permission for this request.',
      type: 'CONTACT_CONSENT_REVOKED',
      relatedId: cr.id
    });

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: 'USER',
      eventType: 'CONTACT_CONSENT_REVOKED',
      targetType: 'contact_request',
      targetId: cr.id,
      metadata: { assistanceRequestId: cr.assistance_request_id, helperId: cr.donor_id },
      ipAddress: req.ip
    });

    const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
    res.json({
      contactRequest: formatContactRequest(full.rows[0], {
        includeConsentDetail: false,
        includeAvailableChannels: true
      })
    });
  })
);

/**
 * Dedicated strict helper/beneficiary contact retrieval endpoint.
 * Enforces all 6 server-side invariants:
 *  1. Authenticated user
 *  2. Correct offer ownership (helper or beneficiary ONLY; never other users or admins by default)
 *  3. Offer accepted by beneficiary
 *  4. Explicit consent recorded
 *  5. Consent still active (GRANTED)
 *  6. Request and both accounts remain eligible
 */
router.get('/:id/shared-contact', requireAuth, asyncHandler(async (req, res) => {
  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [req.params.id]);
  const row = full.rows[0];

  const authz = buildAuthorizationContext(row, req.user.id);
  if (!authz.allowed) {
    throw new AppError(authz.status, authz.code, authz.message);
  }

  const sharedContacts = buildAuthorizedSharedContacts({
    selectedChannels: row.selected_channels || [],
    sharedMethods: row.shared_methods || null,
    consentStatus: row.consent_status
  });

  res.setHeader('Cache-Control', 'private, no-store');
  res.json({
    contactRequestId: row.id,
    assistanceRequestId: row.assistance_request_id,
    consentStatus: row.consent_status,
    selectedChannels: row.selected_channels || [],
    grantedAt: new Date(row.consent_granted_at).getTime(),
    sharedContacts,
    legacySharedContactDetail: row.shared_contact_detail || null
  });
}));

/**
 * Returns contact offer + consent metadata for the offer parties ONLY (never admins by default).
 * Shared contact details are strictly gated behind the 6-point authorization engine.
 */
router.get('/:id/consent', requireAuth, asyncHandler(async (req, res) => {
  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [req.params.id]);
  const row = full.rows[0];
  if (!row) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');

  const isParty = row.donor_id === req.user.id || row.beneficiary_id === req.user.id;
  if (!isParty) {
    throw new AppError(403, 'FORBIDDEN', 'You are not authorized to inspect this contact consent.');
  }

  const authz = buildAuthorizationContext(row, req.user.id);
  res.setHeader('Cache-Control', 'private, no-store');
  res.json({
    contactRequest: formatContactRequest(row, {
      includeConsentDetail: authz.allowed,
      includeAvailableChannels: row.beneficiary_id === req.user.id
    })
  });
}));

export default router;
