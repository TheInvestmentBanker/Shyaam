import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  normalizeWhatsAppNumber,
  buildWhatsAppClickToChatUrl,
  normalizeAlternativeEmail,
  normalizeInstagramProfile,
  normalizeFacebookProfile,
  validateAndNormalizeContactPreferences,
  extractAvailableChannels,
  selectSharedMethodsForConsent,
  buildAuthorizedSharedContacts,
  evaluateContactRetrievalAuthorization
} from '../src/utils/contactValidation.js';
import {
  formatAssistanceRequest,
  formatContactRequest,
  formatPrivateContactPreferences
} from '../src/utils/mappers.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const BACKEND_ROOT = path.resolve(__dirname, '..');

test('WhatsApp normalization enforces international country code and generates strict wa.me URL', () => {
  assert.equal(normalizeWhatsAppNumber('+91 98765-43210'), '+919876543210');
  assert.equal(normalizeWhatsAppNumber('0044 (7700) 900.123'), '+447700900123');
  assert.equal(normalizeWhatsAppNumber('   '), null);

  assert.equal(
    buildWhatsAppClickToChatUrl('+91 98765-43210'),
    'https://wa.me/919876543210'
  );
  // Must NOT contain +, spaces, hyphens, brackets, or prefilled query string
  const url = buildWhatsAppClickToChatUrl('+1 (415) 555-2671');
  assert.equal(url, 'https://wa.me/14155552671');
  assert.equal(url.includes('+'), false);
  assert.equal(url.includes('?'), false);

  assert.throws(
    () => normalizeWhatsAppNumber('8123456789'),
    (err) => {
      assert.equal(err.code, 'WHATSAPP_COUNTRY_CODE_REQUIRED');
      assert.equal(err.message.includes('8123456789'), false);
      return true;
    }
  );

  assert.throws(
    () => normalizeWhatsAppNumber('+91abc999999'),
    (err) => {
      assert.equal(err.code, 'INVALID_WHATSAPP_NUMBER');
      assert.equal(err.message.includes('abc999999'), false);
      return true;
    }
  );
});

test('Alternative email validation normalizes to lowercase and rejects invalid addresses without echoing PII', () => {
  assert.equal(normalizeAlternativeEmail('  Helper.Care+Bill@Example.ORG '), 'helper.care+bill@example.org');
  assert.equal(normalizeAlternativeEmail(''), null);

  assert.throws(
    () => normalizeAlternativeEmail('secret-bad-email@localhost'),
    (err) => {
      assert.equal(err.code, 'INVALID_ALTERNATIVE_EMAIL');
      assert.equal(err.message.includes('secret-bad-email'), false);
      return true;
    }
  );
});

test('Instagram validation normalizes usernames and URLs while blocking unsafe schemes and reserved paths', () => {
  assert.equal(normalizeInstagramProfile('@shyaam.helper_1'), 'https://instagram.com/shyaam.helper_1');
  assert.equal(normalizeInstagramProfile('shyaam_user'), 'https://instagram.com/shyaam_user');
  assert.equal(normalizeInstagramProfile('https://www.instagram.com/shyaam_user/'), 'https://instagram.com/shyaam_user');
  assert.equal(normalizeInstagramProfile('instagram.com/shyaam_user'), 'https://instagram.com/shyaam_user');

  for (const invalid of [
    'javascript:alert(1)',
    'data:text/html,<h1>x</h1>',
    'https://evil.example/shyaam_user',
    'https://instagram.com/p/abc123',
    'https://instagram.com/explore',
    'https://user:pass@instagram.com/shyaam_user'
  ]) {
    assert.throws(
      () => normalizeInstagramProfile(invalid),
      (err) => err.code === 'INVALID_INSTAGRAM_PROFILE'
    );
  }
});

test('Facebook validation normalizes profile URLs and blocks unsafe schemes, non-FB hosts, and non-profile paths', () => {
  assert.equal(
    normalizeFacebookProfile('https://www.facebook.com/shyaam.family/'),
    'https://facebook.com/shyaam.family'
  );
  assert.equal(
    normalizeFacebookProfile('m.facebook.com/profile.php?id=1000123456789'),
    'https://facebook.com/profile.php?id=1000123456789'
  );
  assert.equal(
    normalizeFacebookProfile('https://facebook.com/people/Asha-Devi/1000987654321'),
    'https://facebook.com/profile.php?id=1000987654321'
  );

  for (const invalid of [
    'javascript:alert(1)',
    'data:text/plain,hello',
    'https://facebook.com/',
    'https://facebook.com/sharer.php?u=https://example.com',
    'https://notfacebook.com/shyaam.family',
    'https://facebook.com/profile.php?id=abc'
  ]) {
    assert.throws(
      () => normalizeFacebookProfile(invalid),
      (err) => err.code === 'INVALID_FACEBOOK_PROFILE'
    );
  }
});

test('Preferred contact preferences require WhatsApp OR alternative email (social profiles alone fail)', () => {
  const waOnly = validateAndNormalizeContactPreferences({
    whatsappNumber: '+91 98765 43210'
  });
  assert.equal(waOnly.whatsappNumber, '+919876543210');
  assert.equal(waOnly.alternativeEmail, null);

  const emailOnly = validateAndNormalizeContactPreferences({
    alternativeEmail: 'beneficiary.alt@example.com'
  });
  assert.equal(emailOnly.alternativeEmail, 'beneficiary.alt@example.com');
  assert.equal(emailOnly.whatsappNumber, null);

  assert.throws(
    () => validateAndNormalizeContactPreferences({
      instagramProfile: '@social_only',
      facebookProfile: 'https://facebook.com/social.only'
    }),
    (err) => err.code === 'PRIMARY_CONTACT_REQUIRED'
  );

  assert.throws(
    () => validateAndNormalizeContactPreferences({}),
    (err) => err.code === 'PRIMARY_CONTACT_REQUIRED'
  );
});

test('Per-helper consent selection isolates strictly selected channels and blocks unconfigured channels', () => {
  const prefs = {
    whatsapp_number: '+919876543210',
    alternative_email: 'family@example.com',
    instagram_url: 'https://instagram.com/family_care',
    facebook_url: null
  };

  assert.deepEqual(extractAvailableChannels(prefs), ['WHATSAPP', 'EMAIL', 'INSTAGRAM']);

  const selected = selectSharedMethodsForConsent(['EMAIL', 'INSTAGRAM'], prefs);
  assert.deepEqual(selected.selectedChannels, ['EMAIL', 'INSTAGRAM']);
  assert.deepEqual(selected.sharedMethods, {
    email: 'family@example.com',
    instagramUrl: 'https://instagram.com/family_care'
  });
  // WhatsApp was NOT selected and must NOT be copied into sharedMethods
  assert.equal(selected.sharedMethods.whatsapp, undefined);

  // Attempting to share unconfigured Facebook fails
  assert.throws(
    () => selectSharedMethodsForConsent(['FACEBOOK'], prefs),
    (err) => err.code === 'CONTACT_METHOD_NOT_CONFIGURED'
  );

  // Authorized projection only returns channels present in selectedChannels when GRANTED
  const authorized = buildAuthorizedSharedContacts({
    selectedChannels: ['EMAIL'],
    sharedMethods: {
      whatsapp: '+919876543210',
      email: 'family@example.com',
      instagramUrl: 'https://instagram.com/family_care'
    },
    consentStatus: 'GRANTED'
  });
  assert.deepEqual(authorized, { alternativeEmail: 'family@example.com' });

  // Revoked consent ALWAYS returns null
  assert.equal(
    buildAuthorizedSharedContacts({
      selectedChannels: ['EMAIL'],
      sharedMethods: { email: 'family@example.com' },
      consentStatus: 'REVOKED'
    }),
    null
  );
});

test('6-point server-side contact retrieval authorization enforces all security invariants', () => {
  const baseParams = {
    requesterId: 'helper-1',
    contactRequest: {
      id: 'cr-1',
      donor_id: 'helper-1',
      beneficiary_id: 'ben-1',
      status: 'ACCEPTED'
    },
    consent: {
      id: 'consent-1',
      consent_status: 'GRANTED'
    },
    requestRow: {
      id: 'req-1',
      moderation_status: 'APPROVED',
      assistance_status: 'CONNECTED'
    },
    helperAccountStatus: 'ACTIVE',
    beneficiaryAccountStatus: 'ACTIVE'
  };

  // Valid helper & beneficiary access
  assert.equal(evaluateContactRetrievalAuthorization(baseParams).allowed, true);
  assert.equal(
    evaluateContactRetrievalAuthorization({ ...baseParams, requesterId: 'ben-1' }).allowed,
    true
  );

  // 1. Unauthenticated
  assert.equal(
    evaluateContactRetrievalAuthorization({ ...baseParams, requesterId: null }).status,
    401
  );

  // 2. Non-party user (including admin who is not helper/beneficiary)
  const adminCheck = evaluateContactRetrievalAuthorization({
    ...baseParams,
    requesterId: 'admin-user-99'
  });
  assert.equal(adminCheck.allowed, false);
  assert.equal(adminCheck.status, 403);
  assert.equal(adminCheck.code, 'FORBIDDEN');

  // 3. Offer not accepted (PENDING / REJECTED)
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      contactRequest: { ...baseParams.contactRequest, status: 'PENDING' }
    }).code,
    'OFFER_NOT_ACCEPTED'
  );

  // 4. Offer accepted WITHOUT explicit consent step completed
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      consent: null
    }).code,
    'CONSENT_NOT_GRANTED'
  );

  // 5. Consent revoked
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      consent: { id: 'consent-1', consent_status: 'REVOKED' }
    }).code,
    'CONSENT_REVOKED'
  );

  // 6a. Request withdrawn / unapproved / expired
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      requestRow: { id: 'req-1', moderation_status: 'APPROVED', assistance_status: 'WITHDRAWN' }
    }).code,
    'REQUEST_INELIGIBLE'
  );
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      requestRow: { id: 'req-1', moderation_status: 'PENDING_REVIEW', assistance_status: 'AVAILABLE' }
    }).code,
    'REQUEST_INELIGIBLE'
  );

  // 6b. Suspended helper or beneficiary account
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      helperAccountStatus: 'SUSPENDED'
    }).code,
    'ACCOUNT_INELIGIBLE'
  );
  assert.equal(
    evaluateContactRetrievalAuthorization({
      ...baseParams,
      beneficiaryAccountStatus: 'SUSPENDED'
    }).code,
    'ACCOUNT_INELIGIBLE'
  );
});

test('Public and admin assistance request mappers never leak private contact details', () => {
  const fakeRow = {
    id: 'req-123',
    beneficiary_id: 'ben-1',
    beneficiary_display_name: 'Asha',
    category: 'HEALTHCARE',
    institution_name: 'City Hospital',
    bill_reference: 'INV-101',
    bill_amount: '5000',
    outstanding_amount: '5000',
    amount_confirmed_so_far: '0',
    due_date: new Date().toISOString(),
    description: 'Medical bill support',
    city: 'Pune',
    state: 'Maharashtra',
    moderation_status: 'APPROVED',
    verification_status: 'VERIFIED',
    assistance_status: 'AVAILABLE',
    urgency_tier: 'URGENT',
    urgency_score: '50',
    public_visibility: 'FIRST_NAME_ONLY',
    // Even if joined accidentally, mapper MUST omit private contact fields
    whatsapp_number: '+919999988888',
    alternative_email: 'private@example.com',
    instagram_url: 'https://instagram.com/private_user',
    facebook_url: 'https://facebook.com/private.user'
  };

  const publicDto = formatAssistanceRequest(fakeRow, { isAdmin: false });
  const adminDto = formatAssistanceRequest(fakeRow, { isAdmin: true });

  for (const dto of [publicDto, adminDto]) {
    assert.equal(dto.whatsappNumber, undefined);
    assert.equal(dto.alternativeEmail, undefined);
    assert.equal(dto.instagramUrl, undefined);
    assert.equal(dto.facebookUrl, undefined);
    assert.equal(dto.contactPreferences, undefined);
    const serialized = JSON.stringify(dto);
    assert.equal(serialized.includes('+919999988888'), false);
    assert.equal(serialized.includes('private@example.com'), false);
  }

  // Owner-only helper formats private contact preferences properly
  const ownerPrefs = formatPrivateContactPreferences(fakeRow);
  assert.equal(ownerPrefs.whatsappNumber, '+919999988888');
  assert.equal(ownerPrefs.alternativeEmail, 'private@example.com');
  assert.deepEqual(ownerPrefs.availableChannels, ['WHATSAPP', 'EMAIL', 'INSTAGRAM', 'FACEBOOK']);
});

test('formatContactRequest hides sharedContacts unless explicitly authorized and consent is GRANTED', () => {
  const row = {
    id: 'cr-1',
    donor_id: 'helper-1',
    donor_name: 'Rohan',
    donor_city: 'Mumbai',
    beneficiary_id: 'ben-1',
    assistance_request_id: 'req-1',
    introduction_message: '',
    status: 'ACCEPTED',
    created_at: new Date().toISOString(),
    accepted_at: new Date().toISOString(),
    consent_id: 'c-1',
    selected_channels: ['WHATSAPP'],
    shared_contact_detail: 'WhatsApp: +919876543210',
    shared_methods: { whatsapp: '+919876543210', email: 'unselected@example.com' },
    consent_status: 'GRANTED',
    granted_at: new Date().toISOString(),
    pref_whatsapp_number: '+919876543210',
    pref_alternative_email: 'unselected@example.com'
  };

  const hidden = formatContactRequest(row, { includeConsentDetail: false, includeAvailableChannels: true });
  assert.equal(hidden.consent.sharedContacts, null);
  assert.equal(hidden.consent.sharedContactDetail, null);
  assert.deepEqual(hidden.availableContactChannels, ['WHATSAPP', 'EMAIL']);

  const authorized = formatContactRequest(row, { includeConsentDetail: true, includeAvailableChannels: false });
  assert.deepEqual(authorized.consent.sharedContacts, {
    whatsappNumber: '+919876543210',
    whatsappUrl: 'https://wa.me/919876543210'
  });
  assert.equal(authorized.consent.sharedContacts.alternativeEmail, undefined);
});

test('Migration 003 and contacts route satisfy structural, security, and privacy-safe notification invariants', () => {
  const migrationSql = fs.readFileSync(
    path.join(BACKEND_ROOT, 'migrations', '003_contact_preferences_and_consent.sql'),
    'utf8'
  );
  assert.match(migrationSql, /CREATE TABLE IF NOT EXISTS request_contact_preferences/);
  assert.match(migrationSql, /chk_request_primary_contact_required/);
  assert.match(migrationSql, /ALTER TABLE contact_consents/);
  assert.match(migrationSql, /shared_methods JSONB/);
  assert.match(migrationSql, /ROLLBACK GUIDANCE \(manual execution only/);

  const contactsRoute = fs.readFileSync(
    path.join(BACKEND_ROOT, 'src', 'routes', 'v1', 'contacts.js'),
    'utf8'
  );
  // Rate limiting on offer & consent routes
  assert.match(contactsRoute, /contactOfferIpLimiter/);
  assert.match(contactsRoute, /contactOfferAccountLimiter/);
  assert.match(contactsRoute, /contactConsentAccountLimiter/);
  // Dedicated explicit Step 2 consent & strict retrieval endpoints
  assert.match(contactsRoute, /router\.post\(\s*'\/:id\/consent'/);
  assert.match(contactsRoute, /router\.get\(\s*'\/:id\/shared-contact'/);
  assert.match(contactsRoute, /Cache-Control', 'private, no-store'/);
  // All 5 privacy-safe notification types present
  for (const notifType of [
    'CONTACT_REQUEST_RECEIVED',
    'CONTACT_OFFER_ACCEPTED',
    'CONTACT_REQUEST_REJECTED',
    'CONTACT_DETAILS_SHARED',
    'CONTACT_CONSENT_REVOKED'
  ]) {
    assert.equal(contactsRoute.includes(notifType), true, `Missing notification type ${notifType}`);
  }
  // Ensure contact details are never interpolated into createNotification calls
  const notifBlocks = contactsRoute.match(/createNotification\([\s\S]*?\}\);/g) || [];
  assert.ok(notifBlocks.length >= 5);
  for (const block of notifBlocks) {
    assert.equal(block.includes('whatsapp_number'), false);
    assert.equal(block.includes('alternative_email'), false);
    assert.equal(block.includes('sharedContactDetail'), false);
    assert.equal(block.includes('sharedMethods'), false);
  }
});
