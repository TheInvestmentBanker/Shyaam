import { AppError } from '../middleware/errorHandler.js';

export const STRUCTURED_CONTACT_CHANNELS = Object.freeze([
  'WHATSAPP',
  'EMAIL',
  'INSTAGRAM',
  'FACEBOOK'
]);

const RESERVED_INSTAGRAM_SEGMENTS = new Set([
  'p',
  'reel',
  'reels',
  'stories',
  'explore',
  'accounts',
  'direct',
  'tv',
  'about',
  'legal',
  'privacy',
  'developer',
  'api'
]);

const BLOCKED_FACEBOOK_SEGMENTS = new Set([
  'sharer.php',
  'share.php',
  'sharer',
  'login',
  'login.php',
  'dialog',
  'plugins',
  'tr',
  'ajax',
  'r.php',
  'recover',
  'help',
  'policies',
  'privacy',
  'settings'
]);

const EMAIL_REGEX = /^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$/i;
const INSTAGRAM_USERNAME_REGEX = /^(?!.*\.\.)(?!\.)(?!.*\.$)[A-Za-z0-9._]{1,30}$/;
const FACEBOOK_PATH_SEGMENT_REGEX = /^[A-Za-z0-9.\-_]{2,100}$/;

function cleanOptionalText(raw) {
  if (raw === null || raw === undefined) return null;
  const trimmed = String(raw).trim();
  return trimmed.length > 0 ? trimmed : null;
}

/**
 * Validates and normalizes an international WhatsApp number into canonical E.164 format (+<country><number>).
 * Accepts '+', '00' international prefix, and common visual separators (spaces, hyphens, parentheses, dots).
 * Never echoes raw phone numbers in error messages.
 */
export function normalizeWhatsAppNumber(raw) {
  const value = cleanOptionalText(raw);
  if (!value) return null;

  // Reject characters outside digits, leading '+', spaces, hyphens, parentheses, and dots
  if (!/^[+\d\s\-().]+$/.test(value)) {
    throw new AppError(
      400,
      'INVALID_WHATSAPP_NUMBER',
      'Enter a valid WhatsApp number with international country code (e.g. +91 9876543210).'
    );
  }

  let normalized = value.replace(/[\s\-().]/g, '');
  if (normalized.startsWith('00')) {
    normalized = `+${normalized.slice(2)}`;
  }

  if (!normalized.startsWith('+')) {
    throw new AppError(
      400,
      'WHATSAPP_COUNTRY_CODE_REQUIRED',
      'Include the international country code starting with + (e.g. +91 9876543210).'
    );
  }

  const digits = normalized.slice(1);
  if (!/^[1-9][0-9]{6,14}$/.test(digits)) {
    throw new AppError(
      400,
      'INVALID_WHATSAPP_NUMBER',
      'Enter a valid international WhatsApp number (7 to 15 digits including country code).'
    );
  }

  return `+${digits}`;
}

/**
 * Builds an official WhatsApp Click-to-Chat URL (https://wa.me/<digits>) with no '+' or prefilled message.
 */
export function buildWhatsAppClickToChatUrl(internationalNumber) {
  if (!internationalNumber) return null;
  const normalized = normalizeWhatsAppNumber(internationalNumber);
  if (!normalized) return null;
  const digits = normalized.slice(1);
  return `https://wa.me/${digits}`;
}

/**
 * Validates and normalizes an alternative email address to lowercase trimmed form.
 */
export function normalizeAlternativeEmail(raw) {
  const value = cleanOptionalText(raw);
  if (!value) return null;

  const lower = value.toLowerCase();
  if (lower.length > 254 || !EMAIL_REGEX.test(lower)) {
    throw new AppError(
      400,
      'INVALID_ALTERNATIVE_EMAIL',
      'Enter a valid alternative email address.'
    );
  }
  return lower;
}

/**
 * Validates and normalizes an Instagram username (@user or user) or instagram.com URL
 * into a safe canonical profile URL: https://instagram.com/<username>
 */
export function normalizeInstagramProfile(raw) {
  const value = cleanOptionalText(raw);
  if (!value) return null;

  // Reject dangerous schemes immediately
  const lower = value.toLowerCase();
  if (lower.startsWith('javascript:') || lower.startsWith('data:') || lower.startsWith('vbscript:')) {
    throw new AppError(
      400,
      'INVALID_INSTAGRAM_PROFILE',
      'Enter a valid Instagram username or instagram.com profile URL.'
    );
  }

  let username = null;

  if (lower.includes('instagram.com')) {
    const withScheme = /^https?:\/\//i.test(value) ? value : `https://${value}`;
    let parsed;
    try {
      parsed = new URL(withScheme);
    } catch {
      throw new AppError(
        400,
        'INVALID_INSTAGRAM_PROFILE',
        'Enter a valid Instagram username or instagram.com profile URL.'
      );
    }

    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
      throw new AppError(400, 'INVALID_INSTAGRAM_PROFILE', 'Instagram profile URL must use HTTPS.');
    }
    if (parsed.username || parsed.password) {
      throw new AppError(400, 'INVALID_INSTAGRAM_PROFILE', 'Instagram profile URL is invalid.');
    }

    const host = parsed.hostname.toLowerCase();
    if (host !== 'instagram.com' && host !== 'www.instagram.com' && host !== 'm.instagram.com') {
      throw new AppError(
        400,
        'INVALID_INSTAGRAM_PROFILE',
        'Instagram link must point to instagram.com.'
      );
    }

    const segments = parsed.pathname.split('/').filter(Boolean);
    if (segments.length !== 1) {
      throw new AppError(
        400,
        'INVALID_INSTAGRAM_PROFILE',
        'Provide a direct Instagram profile URL (e.g. https://instagram.com/username).'
      );
    }
    username = segments[0];
  } else {
    // Handle @username or plain username
    if (value.includes('/') || value.includes(':') || /\s/.test(value)) {
      throw new AppError(
        400,
        'INVALID_INSTAGRAM_PROFILE',
        'Enter a valid Instagram username or instagram.com profile URL.'
      );
    }
    username = value.startsWith('@') ? value.slice(1) : value;
  }

  if (
    !username ||
    !INSTAGRAM_USERNAME_REGEX.test(username) ||
    RESERVED_INSTAGRAM_SEGMENTS.has(username.toLowerCase())
  ) {
    throw new AppError(
      400,
      'INVALID_INSTAGRAM_PROFILE',
      'Enter a valid Instagram username (letters, numbers, periods, or underscores).'
    );
  }

  return `https://instagram.com/${username}`;
}

/**
 * Validates and normalizes a Facebook profile URL into a safe canonical HTTPS URL.
 * Supports https://facebook.com/<username> and https://facebook.com/profile.php?id=<digits>.
 */
export function normalizeFacebookProfile(raw) {
  const value = cleanOptionalText(raw);
  if (!value) return null;

  const lower = value.toLowerCase();
  if (lower.startsWith('javascript:') || lower.startsWith('data:') || lower.startsWith('vbscript:')) {
    throw new AppError(
      400,
      'INVALID_FACEBOOK_PROFILE',
      'Enter a valid Facebook profile URL (e.g. https://facebook.com/your.profile).'
    );
  }

  const withScheme = /^https?:\/\//i.test(value) ? value : `https://${value}`;
  let parsed;
  try {
    parsed = new URL(withScheme);
  } catch {
    throw new AppError(
      400,
      'INVALID_FACEBOOK_PROFILE',
      'Enter a valid Facebook profile URL (e.g. https://facebook.com/your.profile).'
    );
  }

  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
    throw new AppError(400, 'INVALID_FACEBOOK_PROFILE', 'Facebook profile URL must use HTTPS.');
  }
  if (parsed.username || parsed.password) {
    throw new AppError(400, 'INVALID_FACEBOOK_PROFILE', 'Facebook profile URL is invalid.');
  }

  const host = parsed.hostname.toLowerCase();
  const allowedHosts = new Set([
    'facebook.com',
    'www.facebook.com',
    'm.facebook.com',
    'mbasic.facebook.com',
    'fb.com',
    'www.fb.com'
  ]);
  if (!allowedHosts.has(host)) {
    throw new AppError(
      400,
      'INVALID_FACEBOOK_PROFILE',
      'Facebook link must point to facebook.com.'
    );
  }

  const segments = parsed.pathname.split('/').filter(Boolean);
  if (segments.length === 0) {
    throw new AppError(
      400,
      'INVALID_FACEBOOK_PROFILE',
      'Enter a direct Facebook profile URL, not just the homepage.'
    );
  }

  const first = segments[0].toLowerCase();
  if (first === 'profile.php') {
    const id = parsed.searchParams.get('id')?.trim() || '';
    if (!/^[0-9]{5,25}$/.test(id)) {
      throw new AppError(
        400,
        'INVALID_FACEBOOK_PROFILE',
        'Facebook profile.php URL must include a valid numeric profile id.'
      );
    }
    return `https://facebook.com/profile.php?id=${id}`;
  }

  if (first === 'people' && segments.length >= 3 && /^[0-9]{5,25}$/.test(segments[2])) {
    return `https://facebook.com/profile.php?id=${segments[2]}`;
  }

  if (
    segments.length !== 1 ||
    BLOCKED_FACEBOOK_SEGMENTS.has(first) ||
    !FACEBOOK_PATH_SEGMENT_REGEX.test(segments[0])
  ) {
    throw new AppError(
      400,
      'INVALID_FACEBOOK_PROFILE',
      'Enter a valid Facebook profile URL (e.g. https://facebook.com/your.profile).'
    );
  }

  return `https://facebook.com/${segments[0]}`;
}

/**
 * Validates and normalizes all four beneficiary per-request contact preferences.
 * Enforces that at least one primary method (WhatsApp OR alternative email) is provided;
 * Instagram/Facebook alone never satisfy this requirement.
 */
export function validateAndNormalizeContactPreferences(raw, { requireAtLeastOnePrimary = true } = {}) {
  if (!raw || typeof raw !== 'object') {
    if (requireAtLeastOnePrimary) {
      throw new AppError(
        400,
        'PRIMARY_CONTACT_REQUIRED',
        'Provide at least one primary contact method: WhatsApp number or alternative email.'
      );
    }
    return null;
  }

  const whatsappNumber = normalizeWhatsAppNumber(raw.whatsappNumber ?? raw.whatsapp_number);
  const alternativeEmail = normalizeAlternativeEmail(raw.alternativeEmail ?? raw.alternative_email);
  const instagramUrl = normalizeInstagramProfile(raw.instagramProfile ?? raw.instagramUrl ?? raw.instagram_url);
  const facebookUrl = normalizeFacebookProfile(raw.facebookProfile ?? raw.facebookUrl ?? raw.facebook_url);

  if (requireAtLeastOnePrimary && !whatsappNumber && !alternativeEmail) {
    throw new AppError(
      400,
      'PRIMARY_CONTACT_REQUIRED',
      'Provide at least one primary contact method: WhatsApp number or alternative email. Social profiles alone are not sufficient.'
    );
  }

  return {
    whatsappNumber,
    alternativeEmail,
    instagramUrl,
    facebookUrl
  };
}

/**
 * Lists which contact methods are configured for a request without exposing any contact values.
 */
export function extractAvailableChannels(preferencesRow) {
  if (!preferencesRow) return [];
  const channels = [];
  if (preferencesRow.whatsapp_number || preferencesRow.whatsappNumber) channels.push('WHATSAPP');
  if (preferencesRow.alternative_email || preferencesRow.alternativeEmail) channels.push('EMAIL');
  if (preferencesRow.instagram_url || preferencesRow.instagramUrl) channels.push('INSTAGRAM');
  if (preferencesRow.facebook_url || preferencesRow.facebookUrl) channels.push('FACEBOOK');
  return channels;
}

/**
 * Extracts strictly the beneficiary-selected methods from request contact preferences
 * for storing on a per-helper consent record.
 */
export function selectSharedMethodsForConsent(selectedChannels, preferencesRow) {
  const uniqueChannels = [...new Set((selectedChannels || []).map((c) => String(c).toUpperCase()))];
  if (uniqueChannels.length === 0) {
    throw new AppError(400, 'CONTACT_CHANNEL_REQUIRED', 'Select at least one contact method to share.');
  }

  const shared = {};
  for (const channel of uniqueChannels) {
    if (channel === 'WHATSAPP') {
      const val = preferencesRow?.whatsapp_number || preferencesRow?.whatsappNumber || null;
      if (!val) {
        throw new AppError(400, 'CONTACT_METHOD_NOT_CONFIGURED', 'WhatsApp number is not configured for this request.');
      }
      shared.whatsapp = val;
    } else if (channel === 'EMAIL') {
      const val = preferencesRow?.alternative_email || preferencesRow?.alternativeEmail || null;
      if (!val) {
        throw new AppError(400, 'CONTACT_METHOD_NOT_CONFIGURED', 'Alternative email is not configured for this request.');
      }
      shared.email = val;
    } else if (channel === 'INSTAGRAM') {
      const val = preferencesRow?.instagram_url || preferencesRow?.instagramUrl || null;
      if (!val) {
        throw new AppError(400, 'CONTACT_METHOD_NOT_CONFIGURED', 'Instagram profile is not configured for this request.');
      }
      shared.instagramUrl = val;
    } else if (channel === 'FACEBOOK') {
      const val = preferencesRow?.facebook_url || preferencesRow?.facebookUrl || null;
      if (!val) {
        throw new AppError(400, 'CONTACT_METHOD_NOT_CONFIGURED', 'Facebook profile is not configured for this request.');
      }
      shared.facebookUrl = val;
    } else {
      throw new AppError(400, 'INVALID_CONTACT_CHANNEL', 'Unsupported contact channel selected.');
    }
  }

  return {
    selectedChannels: uniqueChannels,
    sharedMethods: shared
  };
}

/**
 * Filters and formats authorized shared contact details for a helper or beneficiary.
 * Strictly returns ONLY channels explicitly listed in selectedChannels when consent is GRANTED.
 */
export function buildAuthorizedSharedContacts({
  selectedChannels = [],
  sharedMethods = null,
  consentStatus = null
}) {
  if (consentStatus !== 'GRANTED') return null;
  if (!sharedMethods || typeof sharedMethods !== 'object') return null;

  const allowed = new Set((selectedChannels || []).map((c) => String(c).toUpperCase()));
  const result = {};

  if (allowed.has('WHATSAPP') && sharedMethods.whatsapp) {
    result.whatsappNumber = sharedMethods.whatsapp;
    result.whatsappUrl = buildWhatsAppClickToChatUrl(sharedMethods.whatsapp);
  }
  if (allowed.has('EMAIL') && sharedMethods.email) {
    result.alternativeEmail = sharedMethods.email;
  }
  if (allowed.has('INSTAGRAM') && sharedMethods.instagramUrl) {
    result.instagramUrl = sharedMethods.instagramUrl;
  }
  if (allowed.has('FACEBOOK') && sharedMethods.facebookUrl) {
    result.facebookUrl = sharedMethods.facebookUrl;
  }

  return Object.keys(result).length > 0 ? result : null;
}

const INELIGIBLE_RETRIEVAL_STATUSES = new Set(['REJECTED', 'WITHDRAWN', 'EXPIRED']);

/**
 * Enforces all six server-side security invariants before returning private contact details:
 * 1. Authenticated user
 * 2. Offer ownership (helper or beneficiary ONLY; admins are NOT granted default access)
 * 3. Offer accepted by beneficiary
 * 4. Explicit consent record exists
 * 5. Consent status is active (GRANTED)
 * 6. Request and both accounts remain eligible under platform rules
 */
export function evaluateContactRetrievalAuthorization({
  requesterId,
  contactRequest,
  consent,
  requestRow,
  helperAccountStatus,
  beneficiaryAccountStatus
}) {
  if (!requesterId) {
    return { allowed: false, status: 401, code: 'AUTH_REQUIRED', message: 'Authentication required.' };
  }
  if (!contactRequest) {
    return { allowed: false, status: 404, code: 'CONTACT_REQUEST_NOT_FOUND', message: 'Contact offer not found.' };
  }

  const isHelper = contactRequest.donor_id === requesterId;
  const isBeneficiary = contactRequest.beneficiary_id === requesterId;
  if (!isHelper && !isBeneficiary) {
    return {
      allowed: false,
      status: 403,
      code: 'FORBIDDEN',
      message: 'You are not authorized to access contact information for this offer.'
    };
  }

  if (contactRequest.status !== 'ACCEPTED') {
    return {
      allowed: false,
      status: 403,
      code: 'OFFER_NOT_ACCEPTED',
      message: 'Contact details are unavailable because this offer has not been accepted.'
    };
  }

  if (!consent || !consent.id) {
    return {
      allowed: false,
      status: 403,
      code: 'CONSENT_NOT_GRANTED',
      message: 'The beneficiary has not shared contact details for this offer yet.'
    };
  }

  if (consent.consent_status !== 'GRANTED') {
    return {
      allowed: false,
      status: 403,
      code: 'CONSENT_REVOKED',
      message: 'Contact-sharing consent has been revoked and details are no longer available.'
    };
  }

  if (
    !requestRow ||
    requestRow.moderation_status !== 'APPROVED' ||
    INELIGIBLE_RETRIEVAL_STATUSES.has(requestRow.assistance_status)
  ) {
    return {
      allowed: false,
      status: 403,
      code: 'REQUEST_INELIGIBLE',
      message: 'Contact details are no longer available because this request is not active.'
    };
  }

  if (helperAccountStatus !== 'ACTIVE' || beneficiaryAccountStatus !== 'ACTIVE') {
    return {
      allowed: false,
      status: 403,
      code: 'ACCOUNT_INELIGIBLE',
      message: 'Contact details are unavailable because an associated account is not active.'
    };
  }

  return { allowed: true, role: isBeneficiary ? 'BENEFICIARY' : 'HELPER' };
}
