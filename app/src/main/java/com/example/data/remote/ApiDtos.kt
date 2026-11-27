package com.example.data.remote

import com.example.domain.model.*
import com.squareup.moshi.JsonClass

// --- Common Error Envelope ---
@JsonClass(generateAdapter = true)
data class ApiErrorEnvelope(
    val error: ApiErrorBody? = null
)

@JsonClass(generateAdapter = true)
data class ApiErrorBody(
    val code: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class SuccessMessageDto(
    val success: Boolean = true,
    val message: String? = null
)

// --- Health Check DTO ---
@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String,
    val service: String,
    val version: String? = null,
    val database: String,
    val timestamp: String
)

// --- Auth & User DTOs ---
@JsonClass(generateAdapter = true)
data class RegisterBody(
    val email: String,
    val mobileNumber: String,
    val password: String,
    val fullName: String,
    val displayName: String? = null,
    val city: String,
    val state: String,
    val acceptedTerms: Boolean = true,
    val deviceInfo: String? = "Android"
)

@JsonClass(generateAdapter = true)
data class LoginBody(
    val email: String,
    val password: String,
    val deviceInfo: String? = "Android"
)

@JsonClass(generateAdapter = true)
data class RefreshBody(
    val refreshToken: String,
    val deviceInfo: String? = "Android"
)

@JsonClass(generateAdapter = true)
data class LogoutBody(
    val refreshToken: String?
)

@JsonClass(generateAdapter = true)
data class ForgotPasswordBody(
    val email: String
)

@JsonClass(generateAdapter = true)
data class ResetPasswordBody(
    val token: String,
    val newPassword: String
)

@JsonClass(generateAdapter = true)
data class ChangePasswordBody(
    val currentPassword: String,
    val newPassword: String
)

@JsonClass(generateAdapter = true)
data class ChangePasswordResponse(
    val success: Boolean = true,
    val message: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val user: UserDto? = null
)

@JsonClass(generateAdapter = true)
data class UpdateProfileBody(
    val fullName: String? = null,
    val displayName: String? = null,
    val mobileNumber: String? = null,
    val city: String? = null,
    val state: String? = null,
    val publicVisibility: String? = null,
    val recognitionPreference: String? = null
)

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: String,
    val email: String,
    val mobileNumber: String = "",
    val fullName: String,
    val displayName: String,
    val city: String = "",
    val state: String = "",
    val publicVisibility: String = "FIRST_NAME_ONLY",
    val recognitionPreference: String = "PUBLIC_DISPLAY_NAME",
    val isAdmin: Boolean = false,
    val adminRole: String? = null,
    val roles: List<String> = listOf("DONOR", "BENEFICIARY"),
    val emailVerified: Boolean = false,
    val accountStatus: String = "ACTIVE",
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class AuthSessionResponse(
    val accessToken: String,
    val refreshToken: String,
    val user: UserDto
)

@JsonClass(generateAdapter = true)
data class UserResponse(
    val user: UserDto
)

@JsonClass(generateAdapter = true)
data class UsersListResponse(
    val items: List<UserDto> = emptyList()
)

// --- Assistance Requests DTOs ---
@JsonClass(generateAdapter = true)
data class ContactPreferencesBody(
    val whatsappNumber: String? = null,
    val alternativeEmail: String? = null,
    val instagramProfile: String? = null,
    val facebookProfile: String? = null
)

@JsonClass(generateAdapter = true)
data class PrivateContactPreferencesDto(
    val whatsappNumber: String? = null,
    val alternativeEmail: String? = null,
    val instagramUrl: String? = null,
    val facebookUrl: String? = null,
    val availableChannels: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class PrivateContactPreferencesResponse(
    val contactPreferences: PrivateContactPreferencesDto? = null
)

@JsonClass(generateAdapter = true)
data class CreateRequestBody(
    val category: String,
    val institutionName: String,
    val billReference: String,
    val billAmount: Double,
    val outstandingAmount: Double,
    val dueDate: Long,
    val description: String,
    val city: String,
    val state: String,
    val publicVisibility: String = "FIRST_NAME_ONLY",
    val helperBillVisibility: Boolean = false,
    val contactPreferences: ContactPreferencesBody? = null
)

@JsonClass(generateAdapter = true)
data class UpdateRequestBody(
    val institutionName: String? = null,
    val outstandingAmount: Double? = null,
    val dueDate: Long? = null,
    val description: String? = null,
    val city: String? = null,
    val state: String? = null,
    val publicVisibility: String? = null,
    val helperBillVisibility: Boolean? = null,
    val contactPreferences: ContactPreferencesBody? = null
)

@JsonClass(generateAdapter = true)
data class UpdateBillVisibilityBody(
    val helperBillVisibility: Boolean
)

@JsonClass(generateAdapter = true)
data class BillVisibilityResponse(
    val requestId: String,
    val helperBillVisibility: Boolean = false,
    val moderationStatus: String = "PENDING_REVIEW",
    val assistanceStatus: String = "UNDER_REVIEW",
    val helpersCanCurrentlyView: Boolean = false,
    val updatedAt: Long? = null
)

@JsonClass(generateAdapter = true)
data class CloseRequestBody(
    val status: String = "CLOSED"
)

@JsonClass(generateAdapter = true)
data class AssistanceRequestDto(
    val id: String,
    val beneficiaryId: String,
    val beneficiaryPublicLabel: String = "Community Member",
    val category: String = "OTHER",
    val institutionName: String,
    val billReference: String,
    val billAmount: Double,
    val outstandingAmount: Double,
    val amountConfirmedSoFar: Double = 0.0,
    val dueDate: Long,
    val description: String,
    val city: String,
    val state: String,
    val hasDocument: Boolean = false,
    val documentFilename: String? = null,
    val imageCount: Int = 0,
    val images: List<UploadedDocumentDto> = emptyList(),
    val helperBillVisibility: Boolean = false,
    val publicVisibility: String = "FIRST_NAME_ONLY",
    val moderationStatus: String = "PENDING_REVIEW",
    val moderationNote: String? = null,
    val moderatedAt: Long? = null,
    val verificationStatus: String = "SUBMITTED",
    val assistanceStatus: String = "UNDER_REVIEW",
    val urgencyTier: String = "NORMAL",
    val urgencyScore: Double = 0.0,
    val boostUsed: Boolean = false,
    val boostActive: Boolean = false,
    val boostActiveUntil: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class PaginatedRequestsResponse(
    val items: List<AssistanceRequestDto> = emptyList(),
    val page: Int = 1,
    val limit: Int = 20,
    val total: Int = 0,
    val hasMore: Boolean = false
)

@JsonClass(generateAdapter = true)
data class SingleRequestResponse(
    val request: AssistanceRequestDto
)

@JsonClass(generateAdapter = true)
data class DocumentUploadResponse(
    val document: UploadedDocumentDto? = null,
    val images: List<UploadedDocumentDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ImagesListResponse(
    val images: List<UploadedDocumentDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UploadedDocumentDto(
    val id: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Int,
    val uploadedAt: Long,
    val attachmentKind: String? = null,
    val pdfPageCount: Int? = null
)

@JsonClass(generateAdapter = true)
data class BoostEligibilityDto(
    val eligible: Boolean = false,
    val reason: String = "FEATURE_DISABLED",
    val urgencyTier: String? = null,
    val durationMinutes: Int = 10,
    val nextEligibleAt: String? = null
)

// --- Contact & Consent DTOs ---
@JsonClass(generateAdapter = true)
data class CreateContactBody(
    val assistanceRequestId: String,
    val introductionMessage: String = ""
)

@JsonClass(generateAdapter = true)
data class AcceptContactBody(
    val selectedChannels: List<String>? = null,
    val sharedContactDetail: String? = null
)

@JsonClass(generateAdapter = true)
data class GrantConsentBody(
    val selectedChannels: List<String>
)

@JsonClass(generateAdapter = true)
data class SharedContactsDto(
    val whatsappNumber: String? = null,
    val whatsappUrl: String? = null,
    val alternativeEmail: String? = null,
    val instagramUrl: String? = null,
    val facebookUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class SharedContactAccessResponse(
    val contactRequestId: String,
    val assistanceRequestId: String,
    val consentStatus: String,
    val selectedChannels: List<String> = emptyList(),
    val grantedAt: Long = System.currentTimeMillis(),
    val sharedContacts: SharedContactsDto? = null,
    val legacySharedContactDetail: String? = null
)

@JsonClass(generateAdapter = true)
data class ContactConsentDto(
    val id: String,
    val contactRequestId: String,
    val assistanceRequestId: String = "",
    val beneficiaryId: String,
    val helperId: String = "",
    val selectedChannels: List<String> = emptyList(),
    val sharedContactDetail: String? = null,
    val sharedContacts: SharedContactsDto? = null,
    val consentStatus: String = "GRANTED",
    val grantedAt: Long = System.currentTimeMillis(),
    val revokedAt: Long? = null
)

@JsonClass(generateAdapter = true)
data class ContactRequestDto(
    val id: String,
    val donorId: String,
    val donorDisplayName: String = "Community Member",
    val donorCity: String = "",
    val beneficiaryId: String,
    val beneficiaryPublicLabel: String = "Beneficiary",
    val assistanceRequestId: String,
    val institutionName: String = "",
    val category: String = "OTHER",
    val introductionMessage: String = "",
    val status: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis(),
    val acceptedAt: Long? = null,
    val rejectedAt: Long? = null,
    val availableContactChannels: List<String> = emptyList(),
    val consent: ContactConsentDto? = null
)

@JsonClass(generateAdapter = true)
data class ContactRequestResponse(
    val contactRequest: ContactRequestDto
)

@JsonClass(generateAdapter = true)
data class ContactRequestsListResponse(
    val items: List<ContactRequestDto> = emptyList()
)

// --- Assistance Records DTOs ---
@JsonClass(generateAdapter = true)
data class ReportAssistanceBody(
    val assistanceRequestId: String,
    val reportedAmount: Double,
    val evidenceReference: String? = null
)

@JsonClass(generateAdapter = true)
data class RespondAssistanceBody(
    val action: String, // "CONFIRM" or "DISPUTE"
    val evidenceReference: String? = null
)

@JsonClass(generateAdapter = true)
data class AssistanceRecordDto(
    val id: String,
    val assistanceRequestId: String,
    val institutionName: String = "",
    val donorId: String,
    val donorDisplayName: String = "Supporter",
    val beneficiaryId: String,
    val beneficiaryPublicLabel: String = "Beneficiary",
    val reportedAmount: Double,
    val donorConfirmation: Boolean = true,
    val beneficiaryConfirmation: Boolean = false,
    val evidenceReference: String? = null,
    val isIndependentlyDocumented: Boolean = false,
    val confirmationStatus: String = "PENDING_CONFIRMATION",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class AssistanceRecordResponse(
    val record: AssistanceRecordDto
)

@JsonClass(generateAdapter = true)
data class AssistanceRecordsListResponse(
    val items: List<AssistanceRecordDto> = emptyList()
)

// --- Leaderboard, Hall of Fame, Achievements ---
@JsonClass(generateAdapter = true)
data class LeaderboardItemDto(
    val rank: Int,
    val userId: String,
    val displayName: String,
    val isAnonymous: Boolean = false,
    val city: String = "",
    val state: String = "",
    val beneficiariesHelped: Int = 0,
    val mutuallyConfirmedCount: Int = 0,
    val completedRequestsCount: Int = 0,
    val rankingScore: Int = 0
)

@JsonClass(generateAdapter = true)
data class LeaderboardResponse(
    val scope: String = "NATIONAL",
    val category: String = "COMMUNITY_CHAMPIONS",
    val period: String = "ALL_TIME",
    val items: List<LeaderboardItemDto> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false
)

@JsonClass(generateAdapter = true)
data class HallOfFameItemDto(
    val categoryTitle: String,
    val subtitle: String = "",
    val displayName: String,
    val city: String = "",
    val state: String = "",
    val beneficiariesHelped: Int = 0,
    val mutuallyConfirmedCount: Int = 0,
    val isAnonymous: Boolean = false
)

@JsonClass(generateAdapter = true)
data class HallOfFameResponse(
    val items: List<HallOfFameItemDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AchievementDto(
    val id: String,
    val title: String,
    val subtitle: String,
    val beneficiariesHelped: Int = 0,
    val confirmedCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class MyAchievementsResponse(
    val beneficiariesHelped: Int = 0,
    val mutuallyConfirmedCount: Int = 0,
    val achievements: List<AchievementDto> = emptyList()
)

// --- Notifications & FCM ---
@JsonClass(generateAdapter = true)
data class NotificationDto(
    val id: String,
    val userId: String,
    val title: String,
    val message: String,
    val type: String,
    val relatedId: String? = null,
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class NotificationsListResponse(
    val items: List<NotificationDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UnreadCountResponse(
    val unreadCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class FcmTokenBody(
    val token: String,
    val platform: String = "android"
)

// --- Ads Remote Config ---
@JsonClass(generateAdapter = true)
data class RemoteAdConfigDto(
    val liveAdsEnabled: Boolean = false,
    val appOpenEnabled: Boolean = true,
    val nativeFeedEnabled: Boolean = true,
    val interstitialEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val rewardedUrgencyBoostEnabled: Boolean = false,
    val appOpenFrequencyMinutes: Int = 240,
    val interstitialCooldownSeconds: Int = 300,
    val interstitialTabSwitchEveryN: Int = 10,
    val nativeAdEveryNOrganicCards: Int = 7,
    val rewardedFrequencyMinutes: Int = 240,
    val urgencyBoostDurationMinutes: Int = 10
)

@JsonClass(generateAdapter = true)
data class RemoteAdConfigResponse(
    val config: RemoteAdConfigDto
)

// --- Reports & Admin ---
@JsonClass(generateAdapter = true)
data class CreateReportBody(
    val reportedUserId: String,
    val assistanceRequestId: String? = null,
    val reportCategory: String,
    val description: String
)

@JsonClass(generateAdapter = true)
data class CreatedReportSummaryDto(
    val id: String,
    val status: String = "PENDING_REVIEW",
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class CreateReportResponse(
    val report: CreatedReportSummaryDto
)

@JsonClass(generateAdapter = true)
data class AdminRequestsListResponse(
    val items: List<AssistanceRequestDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ModerationHistoryItemDto(
    val id: String,
    val requestId: String,
    val adminId: String? = null,
    val adminName: String = "Moderator",
    val previousStatus: String = "PENDING_REVIEW",
    val decision: String = "PENDING_REVIEW",
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class ModerationHistoryResponse(
    val items: List<ModerationHistoryItemDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AdminOverviewResponse(
    val metrics: AdminMetricsDto
)

@JsonClass(generateAdapter = true)
data class AdminMetricsDto(
    val totalUsers: Int = 0,
    val suspendedUsers: Int = 0,
    val totalRequests: Int = 0,
    val pendingVerificationRequests: Int = 0,
    val pendingReports: Int = 0,
    val mutuallyConfirmedAssistance: Int = 0,
    val activeUrgencyBoosts: Int = 0
)

@JsonClass(generateAdapter = true)
data class AdminUserStatusBody(
    val status: String
)

@JsonClass(generateAdapter = true)
data class AdminModerateRequestBody(
    val decision: String? = null,
    val verificationStatus: String? = null,
    val assistanceStatus: String? = null,
    val note: String? = null
)

@JsonClass(generateAdapter = true)
data class AdminReportItemDto(
    val id: String,
    val reporterId: String,
    val reporterName: String = "",
    val reportedUserId: String,
    val reportedName: String = "",
    val assistanceRequestId: String? = null,
    val reportCategory: String,
    val description: String,
    val status: String,
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class AdminReportsListResponse(
    val items: List<AdminReportItemDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AdminReportStatusBody(
    val status: String
)

@JsonClass(generateAdapter = true)
data class AdminAuditEventDto(
    val id: String,
    val actorId: String? = null,
    val actorRole: String = "SYSTEM",
    val eventType: String,
    val targetType: String,
    val targetId: String,
    val metadata: Map<String, Any?>? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class AdminAuditLogsResponse(
    val items: List<AdminAuditEventDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AdminAdsConfigPatchBody(
    val liveAdsEnabled: Boolean? = null,
    val appOpenEnabled: Boolean? = null,
    val nativeFeedEnabled: Boolean? = null,
    val interstitialEnabled: Boolean? = null,
    val bannerEnabled: Boolean? = null,
    val rewardedUrgencyBoostEnabled: Boolean? = null
)

// --- Domain Mappers ---
fun UserDto.toDomain(): User {
    val mappedRoles = buildList {
        add(UserRole.DONOR)
        add(UserRole.BENEFICIARY)
        if (isAdmin || roles.contains("ADMIN")) add(UserRole.ADMIN)
    }
    return User(
        id = id,
        fullName = fullName,
        displayName = displayName,
        email = email,
        mobileNumber = mobileNumber,
        city = city,
        state = state,
        userRoles = mappedRoles,
        publicVisibility = runCatching { PublicVisibility.valueOf(publicVisibility) }
            .getOrDefault(PublicVisibility.FIRST_NAME_ONLY),
        accountStatus = runCatching { AccountStatus.valueOf(accountStatus) }
            .getOrDefault(AccountStatus.ACTIVE),
        createdAt = createdAt,
        updatedAt = createdAt
    )
}

fun AssistanceRequestDto.toDomain(): AssistanceRequest {
    val tier = runCatching { UrgencyTier.valueOf(urgencyTier) }.getOrDefault(UrgencyTier.NORMAL)
    val verStatus = VerificationStatus.fromApi(verificationStatus)
    val modStatus = ModerationStatus.fromApi(moderationStatus)
    val mappedImages = images.map {
        RequestImageMeta(
            id = it.id,
            filename = it.filename,
            mimeType = it.mimeType,
            sizeBytes = it.sizeBytes,
            uploadedAt = it.uploadedAt,
            attachmentKind = it.attachmentKind ?: if (it.mimeType.equals("application/pdf", ignoreCase = true) ||
                it.filename.endsWith(".pdf", ignoreCase = true)
            ) "PDF" else "IMAGE",
            pdfPageCount = it.pdfPageCount
        )
    }
    val effectiveImageCount = maxOf(imageCount, mappedImages.size, if (hasDocument) 1 else 0)
    return AssistanceRequest(
        id = id,
        beneficiaryId = beneficiaryId,
        beneficiaryDisplayName = beneficiaryPublicLabel,
        category = runCatching { AssistanceCategory.valueOf(category) }.getOrDefault(AssistanceCategory.OTHER),
        institutionName = institutionName,
        billReference = billReference,
        billAmount = billAmount,
        outstandingAmount = outstandingAmount,
        amountConfirmedSoFar = amountConfirmedSoFar,
        dueDate = dueDate,
        description = description,
        city = city,
        state = state,
        documentReference = if (effectiveImageCount > 0) (documentFilename ?: mappedImages.firstOrNull()?.filename ?: "$effectiveImageCount bill image(s)") else null,
        imageCount = effectiveImageCount,
        images = mappedImages,
        helperBillVisibility = helperBillVisibility,
        publicVisibility = runCatching { PublicVisibility.valueOf(publicVisibility) }.getOrDefault(PublicVisibility.FIRST_NAME_ONLY),
        moderationStatus = modStatus,
        moderationNote = moderationNote,
        moderatedAt = moderatedAt,
        verificationStatus = verStatus,
        assistanceStatus = AssistanceStatus.fromApi(assistanceStatus),
        urgencyTier = tier,
        urgencyScore = urgencyScore,
        boostUsed = boostUsed,
        boostActive = boostActive,
        boostActiveUntil = boostActiveUntil,
        isUrgent = tier == UrgencyTier.CRITICAL || tier == UrgencyTier.URGENT,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun ModerationHistoryItemDto.toDomain(): ModerationDecisionRecord = ModerationDecisionRecord(
    id = id,
    requestId = requestId,
    adminId = adminId,
    adminName = adminName.ifBlank { "Moderator" },
    previousStatus = ModerationStatus.fromApi(previousStatus),
    decision = ModerationStatus.fromApi(decision),
    note = note?.trim()?.takeIf { it.isNotBlank() },
    createdAt = createdAt
)

fun CreatedReportSummaryDto.toDomain(): CreatedReportReceipt = CreatedReportReceipt(
    id = id,
    status = status,
    createdAt = createdAt
)

fun AdminReportItemDto.toDomain(): UserReport = UserReport(
    id = id,
    reporterId = reporterId,
    reportedUserId = reportedUserId,
    assistanceRequestId = assistanceRequestId,
    reportCategory = ReportCategory.fromApiCategory(reportCategory),
    description = description,
    status = status,
    createdAt = createdAt,
    reporterName = reporterName,
    reportedName = reportedName
)

fun AdminAuditEventDto.toDomain(): AuditEvent {
    val mappedType = AuditEventType.fromApiEventType(eventType)
    val metaPairs = metadata
        ?.entries
        ?.filter { (_, value) -> value != null && value.toString().isNotBlank() }
        ?.joinToString(" • ") { (key, value) -> "$key: $value" }
        ?.takeIf { it.isNotBlank() }
    val baseDesc = "${mappedType.label} on ${targetType.lowercase()} (${targetId.take(12)})"
    val fullDesc = if (metaPairs != null) "$baseDesc — $metaPairs" else baseDesc
    return AuditEvent(
        id = id,
        actorId = actorId ?: "system",
        actorName = actorRole,
        eventType = mappedType,
        targetId = targetId,
        timestamp = createdAt,
        description = fullDesc,
        rawEventType = eventType,
        metadataSummary = metaPairs
    )
}

private fun mapApiChannel(ch: String): CommunicationChannel = when (ch.trim().uppercase()) {
    "WHATSAPP" -> CommunicationChannel.WHATSAPP
    "PHONE", "PHONE_CALL" -> CommunicationChannel.PHONE_CALL
    "EMAIL" -> CommunicationChannel.EMAIL
    "INSTAGRAM" -> CommunicationChannel.INSTAGRAM
    "FACEBOOK" -> CommunicationChannel.FACEBOOK
    else -> CommunicationChannel.OTHER
}

fun SharedContactsDto.toDomain(): SharedContactMethods? = SharedContactMethods(
    whatsappNumber = whatsappNumber?.trim()?.takeIf { it.isNotEmpty() },
    whatsappUrl = whatsappUrl?.trim()?.takeIf { it.isNotEmpty() },
    alternativeEmail = alternativeEmail?.trim()?.takeIf { it.isNotEmpty() },
    instagramUrl = instagramUrl?.trim()?.takeIf { it.isNotEmpty() },
    facebookUrl = facebookUrl?.trim()?.takeIf { it.isNotEmpty() }
).takeIf { it.hasAnyMethod() }

fun PrivateContactPreferencesDto.toDomain(): RequestContactPreferences = RequestContactPreferences(
    whatsappNumber = whatsappNumber,
    alternativeEmail = alternativeEmail,
    instagramUrl = instagramUrl,
    facebookUrl = facebookUrl
)

fun ContactRequestDto.toDomain(): ContactRequest = ContactRequest(
    id = id,
    donorId = donorId,
    donorName = donorDisplayName,
    donorCity = donorCity,
    beneficiaryId = beneficiaryId,
    assistanceRequestId = assistanceRequestId,
    introductionMessage = introductionMessage,
    status = runCatching { ContactRequestStatus.valueOf(status) }.getOrDefault(ContactRequestStatus.PENDING),
    createdAt = createdAt,
    acceptedAt = acceptedAt,
    rejectedAt = rejectedAt,
    institutionName = institutionName,
    beneficiaryPublicLabel = beneficiaryPublicLabel,
    category = runCatching { AssistanceCategory.valueOf(category) }.getOrDefault(AssistanceCategory.OTHER),
    availableContactChannels = availableContactChannels.map(::mapApiChannel).distinct()
)

fun ContactConsentDto.toDomain(): ContactConsent {
    val parsedStatus = runCatching { ConsentStatus.valueOf(consentStatus) }.getOrDefault(ConsentStatus.GRANTED)
    val isActive = parsedStatus == ConsentStatus.GRANTED
    return ContactConsent(
        id = id,
        contactRequestId = contactRequestId,
        beneficiaryId = beneficiaryId,
        selectedChannels = selectedChannels.map(::mapApiChannel).distinct(),
        sharedContactDetail = if (isActive) sharedContactDetail.orEmpty() else "",
        consentStatus = parsedStatus,
        grantedAt = grantedAt,
        revokedAt = revokedAt,
        assistanceRequestId = assistanceRequestId,
        helperId = helperId,
        sharedContacts = if (isActive) sharedContacts?.toDomain() else null
    )
}

fun AssistanceRecordDto.toDomain(): AssistanceRecord = AssistanceRecord(
    id = id,
    assistanceRequestId = assistanceRequestId,
    donorId = donorId,
    donorName = donorDisplayName,
    beneficiaryId = beneficiaryId,
    reportedAmount = reportedAmount,
    donorConfirmation = donorConfirmation,
    beneficiaryConfirmation = beneficiaryConfirmation,
    evidenceReference = evidenceReference,
    isIndependentlyDocumented = isIndependentlyDocumented,
    confirmationStatus = runCatching { ConfirmationStatus.valueOf(confirmationStatus) }
        .getOrDefault(ConfirmationStatus.PENDING_CONFIRMATION),
    createdAt = createdAt,
    updatedAt = updatedAt,
    institutionName = institutionName,
    beneficiaryPublicLabel = beneficiaryPublicLabel
)

fun NotificationDto.toDomain(): NotificationItem = NotificationItem(
    id = id,
    userId = userId,
    title = title,
    message = message,
    notificationType = type,
    relatedId = relatedId,
    isRead = isRead,
    createdAt = createdAt
)

fun RemoteAdConfigDto.toDomain(): RemoteAdConfig = RemoteAdConfig(
    liveAdsEnabled = liveAdsEnabled,
    appOpenEnabled = appOpenEnabled,
    nativeFeedEnabled = nativeFeedEnabled,
    interstitialEnabled = interstitialEnabled,
    bannerEnabled = bannerEnabled,
    rewardedUrgencyBoostEnabled = rewardedUrgencyBoostEnabled,
    appOpenFrequencyMinutes = appOpenFrequencyMinutes,
    interstitialCooldownSeconds = interstitialCooldownSeconds,
    interstitialTabSwitchEveryN = interstitialTabSwitchEveryN,
    nativeAdEveryNOrganicCards = nativeAdEveryNOrganicCards,
    rewardedFrequencyMinutes = rewardedFrequencyMinutes,
    urgencyBoostDurationMinutes = urgencyBoostDurationMinutes
)

fun BoostEligibilityDto.toDomain(): BoostEligibility = BoostEligibility(
    eligible = eligible,
    reason = reason,
    urgencyTier = urgencyTier?.let { runCatching { UrgencyTier.valueOf(it) }.getOrNull() },
    durationMinutes = durationMinutes,
    nextEligibleAt = nextEligibleAt
)

fun AdminMetricsDto.toDomain(): AdminOverviewMetrics = AdminOverviewMetrics(
    totalUsers = totalUsers,
    suspendedUsers = suspendedUsers,
    totalRequests = totalRequests,
    pendingVerificationRequests = pendingVerificationRequests,
    pendingReports = pendingReports,
    mutuallyConfirmedAssistance = mutuallyConfirmedAssistance,
    activeUrgencyBoosts = activeUrgencyBoosts
)
