import { calculateUrgencyRanking } from './urgencyEngine.js';
import {
  buildAuthorizedSharedContacts,
  extractAvailableChannels
} from './contactValidation.js';
import { resolveAdminRole } from './adminRbac.js';

export function formatUserSelf(row, adminRoleOverride = null) {
  if (!row) return null;
  const roles = ['DONOR', 'BENEFICIARY'];
  if (row.is_admin) roles.push('ADMIN');
  const adminRole = resolveAdminRole({
    isAdmin: Boolean(row.is_admin),
    adminRole: row.admin_role ?? null,
    fallbackRole: adminRoleOverride
  });
  return {
    id: row.id,
    email: row.email,
    mobileNumber: row.mobile_number,
    fullName: row.full_name,
    displayName: row.display_name,
    city: row.city,
    state: row.state,
    publicVisibility: row.public_visibility,
    recognitionPreference: row.recognition_preference,
    isAdmin: Boolean(row.is_admin),
    adminRole,
    roles,
    emailVerified: Boolean(row.email_verified),
    accountStatus: row.account_status,
    createdAt: new Date(row.created_at).getTime()
  };
}

export function resolveBeneficiaryPublicLabel(row) {
  const visibility = row.public_visibility || 'FIRST_NAME_ONLY';
  if (visibility === 'ANONYMOUS') return 'Anonymous Beneficiary';
  const name = (row.beneficiary_display_name || row.beneficiary_full_name || 'Community Member').trim();
  if (visibility === 'FIRST_NAME_ONLY') {
    const first = name.split(/\s+/)[0] || 'Member';
    return first;
  }
  return name;
}

export function formatAssistanceRequest(
  row,
  {
    viewerId = null,
    viewerIsAdmin = false,
    images = null,
    includeAuthorizedHelperImages = false,
    nowMs = Date.now()
  } = {}
) {
  const calc = calculateUrgencyRanking(row, nowMs);
  const isOwnerOrAdmin = Boolean(viewerIsAdmin || (viewerId && row.beneficiary_id === viewerId));
  const rawImages = Array.isArray(images) ? images : Array.isArray(row.images) ? row.images : [];
  const imageCount = Number(row.image_count ?? (rawImages.length || (row.document_id ? 1 : 0)));
  const isApprovedPublicActive =
    row.moderation_status === 'APPROVED' &&
    ['AVAILABLE', 'CONTACT_REQUESTED', 'CONNECTED', 'ASSISTANCE_IN_PROGRESS', 'HELP_REPORTED'].includes(
      row.assistance_status
    );
  const helperBillVisibility = isOwnerOrAdmin
    ? Boolean(row.helper_bill_visibility)
    : isApprovedPublicActive && Boolean(row.helper_bill_visibility);
  const canIncludeImages = Boolean(
    isOwnerOrAdmin || (includeAuthorizedHelperImages && helperBillVisibility)
  );
  const formattedImages = canIncludeImages
    ? rawImages.map((img) => {
        const mime = img.mime_type || img.mimeType || 'image/jpeg';
        const attachmentKind =
          img.attachment_kind || img.attachmentKind || (mime === 'application/pdf' ? 'PDF' : 'IMAGE');
        return {
          id: img.id,
          filename: img.original_filename || img.filename || (attachmentKind === 'PDF' ? 'bill.pdf' : 'bill.jpg'),
          mimeType: mime,
          sizeBytes: Number(img.size_bytes ?? img.sizeBytes ?? 0),
          attachmentKind,
          pdfPageCount: img.pdf_page_count ?? img.pdfPageCount ?? null,
          uploadedAt: img.created_at ? new Date(img.created_at).getTime() : Number(img.uploadedAt || 0)
        };
      })
    : [];

  // Private contact preferences are NEVER included in assistance request DTOs
  // (neither for public viewers nor by default for administrators).
  return {
    id: row.id,
    beneficiaryId: row.beneficiary_id,
    beneficiaryPublicLabel: resolveBeneficiaryPublicLabel(row),
    category: row.category,
    institutionName: row.institution_name,
    // Mask full bill reference for public viewers unless owner/admin; show last 4 chars for recognition
    billReference: isOwnerOrAdmin ? row.bill_reference : maskBillReference(row.bill_reference),
    billAmount: Number(row.bill_amount),
    outstandingAmount: Number(row.outstanding_amount),
    amountConfirmedSoFar: Number(row.amount_confirmed_so_far || 0),
    dueDate: new Date(row.due_date).getTime(),
    description: row.description,
    city: row.city,
    state: row.state,
    hasDocument: imageCount > 0 || Boolean(row.document_id),
    documentFilename: isOwnerOrAdmin ? (row.document_filename || formattedImages[0]?.filename || null) : null,
    imageCount,
    images: formattedImages,
    helperBillVisibility,
    publicVisibility: row.public_visibility,
    moderationStatus: row.moderation_status || 'PENDING_REVIEW',
    moderationNote: isOwnerOrAdmin ? (row.moderation_note || null) : null,
    moderatedAt: row.moderated_at ? new Date(row.moderated_at).getTime() : null,
    verificationStatus: row.verification_status,
    assistanceStatus: row.assistance_status,
    urgencyTier: calc.urgencyTier,
    urgencyScore: calc.urgencyScore,
    boostUsed: Boolean(row.boost_used),
    boostActive: calc.boostActive,
    boostActiveUntil: row.boost_active_until ? new Date(row.boost_active_until).getTime() : null,
    createdAt: new Date(row.created_at).getTime(),
    updatedAt: new Date(row.updated_at).getTime()
  };
}

export function formatPrivateContactPreferences(row) {
  if (!row) return null;
  return {
    requestId: row.request_id,
    whatsappNumber: row.whatsapp_number || null,
    alternativeEmail: row.alternative_email || null,
    instagramUrl: row.instagram_url || null,
    facebookUrl: row.facebook_url || null,
    availableChannels: extractAvailableChannels(row),
    updatedAt: row.updated_at ? new Date(row.updated_at).getTime() : Date.now()
  };
}

function maskBillReference(ref) {
  if (!ref) return '';
  const trimmed = String(ref).trim();
  if (trimmed.length <= 4) return trimmed;
  return `${'•'.repeat(Math.min(6, trimmed.length - 4))}${trimmed.slice(-4)}`;
}

export function formatContactRequest(
  row,
  { includeConsentDetail = false, includeAvailableChannels = false } = {}
) {
  const sharedContacts =
    includeConsentDetail && row.consent_id
      ? buildAuthorizedSharedContacts({
          selectedChannels: row.selected_channels || [],
          sharedMethods: row.shared_methods || null,
          consentStatus: row.consent_status
        })
      : null;

  const availableContactChannels = includeAvailableChannels
    ? extractAvailableChannels({
        whatsapp_number: row.pref_whatsapp_number,
        alternative_email: row.pref_alternative_email,
        instagram_url: row.pref_instagram_url,
        facebook_url: row.pref_facebook_url
      })
    : [];

  return {
    id: row.id,
    donorId: row.donor_id,
    donorDisplayName: row.donor_display_name || 'Community Member',
    donorCity: row.donor_city || '',
    beneficiaryId: row.beneficiary_id,
    beneficiaryPublicLabel: resolveBeneficiaryPublicLabel(row),
    assistanceRequestId: row.assistance_request_id,
    institutionName: row.institution_name || '',
    category: row.category || 'OTHER',
    introductionMessage: row.introduction_message || '',
    status: row.status,
    availableContactChannels,
    createdAt: new Date(row.created_at).getTime(),
    acceptedAt: row.accepted_at ? new Date(row.accepted_at).getTime() : null,
    rejectedAt: row.rejected_at ? new Date(row.rejected_at).getTime() : null,
    consent: row.consent_id
      ? {
          id: row.consent_id,
          contactRequestId: row.id,
          assistanceRequestId: row.assistance_request_id,
          beneficiaryId: row.beneficiary_id,
          helperId: row.donor_id,
          selectedChannels: row.selected_channels || [],
          sharedContactDetail:
            includeConsentDetail && row.consent_status === 'GRANTED'
              ? row.shared_contact_detail || null
              : null,
          sharedContacts,
          consentStatus: row.consent_status,
          grantedAt: new Date(row.consent_granted_at).getTime(),
          revokedAt: row.consent_revoked_at ? new Date(row.consent_revoked_at).getTime() : null
        }
      : null
  };
}

export function formatAssistanceRecord(row) {
  return {
    id: row.id,
    assistanceRequestId: row.assistance_request_id,
    institutionName: row.institution_name || '',
    donorId: row.donor_id,
    donorDisplayName: row.donor_display_name || 'Community Member',
    beneficiaryId: row.beneficiary_id,
    beneficiaryPublicLabel: resolveBeneficiaryPublicLabel(row),
    reportedAmount: Number(row.reported_amount),
    donorConfirmation: Boolean(row.donor_confirmation),
    beneficiaryConfirmation: Boolean(row.beneficiary_confirmation),
    evidenceReference: row.evidence_reference || null,
    isIndependentlyDocumented: Boolean(row.is_independently_documented),
    confirmationStatus: row.confirmation_status,
    createdAt: new Date(row.created_at).getTime(),
    updatedAt: new Date(row.updated_at).getTime()
  };
}

export function formatNotification(row) {
  return {
    id: row.id,
    userId: row.user_id,
    title: row.title,
    message: row.message,
    type: row.notification_type,
    relatedId: row.related_id || null,
    isRead: Boolean(row.is_read),
    createdAt: new Date(row.created_at).getTime()
  };
}
