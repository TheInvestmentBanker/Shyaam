package com.example.domain.model

data class User(
    val id: String,
    val fullName: String,
    val displayName: String,
    val email: String,
    val mobileNumber: String,
    val city: String,
    val state: String,
    val profileImage: String? = null,
    val userRoles: List<UserRole> = listOf(UserRole.DONOR),
    val publicVisibility: PublicVisibility = PublicVisibility.PUBLIC_NAME,
    val accountStatus: AccountStatus = AccountStatus.ACTIVE,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun getEffectiveDisplayName(): String {
        return when (publicVisibility) {
            PublicVisibility.ANONYMOUS -> "Anonymous"
            PublicVisibility.FIRST_NAME_ONLY -> fullName.split(" ").firstOrNull() ?: displayName
            PublicVisibility.PUBLIC_NAME -> displayName.ifBlank { fullName }
        }
    }
}

data class BeneficiaryProfile(
    val userId: String,
    val publicProfileMode: PublicVisibility = PublicVisibility.ANONYMOUS,
    val biography: String = "",
    val preferredLanguage: String = "English"
)

data class DonorProfile(
    val userId: String,
    val anonymousLeaderboard: Boolean = false,
    val preferredCategories: List<AssistanceCategory> = emptyList(),
    val preferredStates: List<String> = emptyList(),
    val preferredCities: List<String> = emptyList()
)

data class RequestImageMeta(
    val id: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Int,
    val uploadedAt: Long,
    val attachmentKind: String = if (mimeType.equals("application/pdf", ignoreCase = true) ||
        filename.endsWith(".pdf", ignoreCase = true)
    ) "PDF" else "IMAGE",
    val pdfPageCount: Int? = null
)

data class AssistanceRequest(
    val id: String,
    val beneficiaryId: String,
    val beneficiaryDisplayName: String,
    val category: AssistanceCategory,
    val institutionName: String,
    val billReference: String,
    val billAmount: Double,
    val outstandingAmount: Double,
    val amountConfirmedSoFar: Double = 0.0,
    val dueDate: Long,
    val description: String,
    val city: String,
    val state: String,
    val documentReference: String? = null,
    val imageCount: Int = 0,
    val images: List<RequestImageMeta> = emptyList(),
    val helperBillVisibility: Boolean = false,
    val publicVisibility: PublicVisibility = PublicVisibility.FIRST_NAME_ONLY,
    val moderationStatus: ModerationStatus = ModerationStatus.PENDING_REVIEW,
    val moderationNote: String? = null,
    val moderatedAt: Long? = null,
    val verificationStatus: VerificationStatus = VerificationStatus.SUBMITTED,
    val assistanceStatus: AssistanceStatus = AssistanceStatus.AVAILABLE,
    val urgencyTier: UrgencyTier = UrgencyTier.NORMAL,
    val urgencyScore: Double = 0.0,
    val boostUsed: Boolean = false,
    val boostActive: Boolean = false,
    val boostActiveUntil: Long? = null,
    val isUrgent: Boolean = urgencyTier == UrgencyTier.CRITICAL || urgencyTier == UrgencyTier.URGENT,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val contactPreferences: RequestContactPreferences? = null
)

/**
 * Private beneficiary contact details submitted per assistance request.
 * Never exposed in public feeds, search, or default admin views.
 */
data class RequestContactPreferences(
    val whatsappNumber: String? = null,
    val alternativeEmail: String? = null,
    val instagramUrl: String? = null,
    val facebookUrl: String? = null
) {
    fun configuredChannels(): List<CommunicationChannel> = buildList {
        if (!whatsappNumber.isNullOrBlank()) add(CommunicationChannel.WHATSAPP)
        if (!alternativeEmail.isNullOrBlank()) add(CommunicationChannel.EMAIL)
        if (!instagramUrl.isNullOrBlank()) add(CommunicationChannel.INSTAGRAM)
        if (!facebookUrl.isNullOrBlank()) add(CommunicationChannel.FACEBOOK)
    }
}

/**
 * Beneficiary-authorized contact details explicitly shared with one specific helper
 * after offer acceptance + explicit channel consent.
 */
data class SharedContactMethods(
    val whatsappNumber: String? = null,
    val whatsappUrl: String? = null,
    val alternativeEmail: String? = null,
    val instagramUrl: String? = null,
    val facebookUrl: String? = null
) {
    fun hasAnyMethod(): Boolean =
        !whatsappNumber.isNullOrBlank() ||
            !whatsappUrl.isNullOrBlank() ||
            !alternativeEmail.isNullOrBlank() ||
            !instagramUrl.isNullOrBlank() ||
            !facebookUrl.isNullOrBlank()
}

/**
 * Formats and extracts transparent family-member beneficiary relationship context
 * within the existing request description field without breaking backend API contracts.
 */
object BeneficiaryRelationFormat {
    private const val PREFIX = "[Beneficiary Relationship: "

    data class ParsedDescription(
        val relationSummary: String?,
        val body: String
    )

    fun encode(
        relation: BeneficiaryRelation,
        familyMemberLabel: String,
        rawDescription: String
    ): String {
        val cleanBody = rawDescription.trim()
        if (relation == BeneficiaryRelation.SELF) return cleanBody
        val cleanMember = familyMemberLabel.trim()
        val header = if (cleanMember.isNotBlank()) {
            "$PREFIX${relation.label} ($cleanMember)]"
        } else {
            "$PREFIX${relation.label}]"
        }
        return "$header\n$cleanBody"
    }

    fun parse(description: String): ParsedDescription {
        val trimmed = description.trim()
        if (!trimmed.startsWith(PREFIX)) {
            return ParsedDescription(relationSummary = null, body = trimmed)
        }
        val closeIdx = trimmed.indexOf(']')
        if (closeIdx <= PREFIX.length) {
            return ParsedDescription(relationSummary = null, body = trimmed)
        }
        val summary = trimmed.substring(PREFIX.length, closeIdx).trim()
        val body = trimmed.substring(closeIdx + 1).trimStart('\n', ' ')
        return ParsedDescription(
            relationSummary = summary.ifBlank { null },
            body = body.ifBlank { trimmed }
        )
    }
}

data class ModerationDecisionRecord(
    val id: String,
    val requestId: String,
    val adminId: String?,
    val adminName: String,
    val previousStatus: ModerationStatus,
    val decision: ModerationStatus,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class CreatedReportReceipt(
    val id: String,
    val status: String,
    val createdAt: Long
)

data class BoostEligibility(
    val eligible: Boolean,
    val reason: String,
    val urgencyTier: UrgencyTier? = null,
    val durationMinutes: Int = 10,
    val nextEligibleAt: String? = null
)

data class RemoteAdConfig(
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

data class AdminOverviewMetrics(
    val totalUsers: Int = 0,
    val suspendedUsers: Int = 0,
    val totalRequests: Int = 0,
    val pendingVerificationRequests: Int = 0,
    val pendingReports: Int = 0,
    val mutuallyConfirmedAssistance: Int = 0,
    val activeUrgencyBoosts: Int = 0
)

data class ContactRequest(
    val id: String,
    val donorId: String,
    val donorName: String,
    val donorCity: String,
    val beneficiaryId: String,
    val assistanceRequestId: String,
    val introductionMessage: String,
    val status: ContactRequestStatus = ContactRequestStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val acceptedAt: Long? = null,
    val rejectedAt: Long? = null,
    val institutionName: String = "",
    val beneficiaryPublicLabel: String = "",
    val category: AssistanceCategory = AssistanceCategory.OTHER,
    val availableContactChannels: List<CommunicationChannel> = emptyList()
)

data class ContactConsent(
    val id: String,
    val contactRequestId: String,
    val beneficiaryId: String,
    val selectedChannels: List<CommunicationChannel>,
    val sharedContactDetail: String, // only populated upon consent
    val consentStatus: ConsentStatus = ConsentStatus.GRANTED,
    val grantedAt: Long = System.currentTimeMillis(),
    val revokedAt: Long? = null,
    val assistanceRequestId: String = "",
    val helperId: String = "",
    val sharedContacts: SharedContactMethods? = null
)

data class AssistanceRecord(
    val id: String,
    val assistanceRequestId: String,
    val donorId: String,
    val donorName: String,
    val beneficiaryId: String,
    val reportedAmount: Double,
    val donorConfirmation: Boolean = true,
    val beneficiaryConfirmation: Boolean = false,
    val evidenceReference: String? = null,
    val isIndependentlyDocumented: Boolean = false,
    val confirmationStatus: ConfirmationStatus = ConfirmationStatus.PENDING_CONFIRMATION,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val institutionName: String = "",
    val beneficiaryPublicLabel: String = ""
)

data class NotificationItem(
    val id: String,
    val userId: String,
    val title: String,
    val message: String,
    val notificationType: String,
    val relatedId: String? = null,
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class UserReport(
    val id: String,
    val reporterId: String,
    val reportedUserId: String,
    val assistanceRequestId: String? = null,
    val reportCategory: ReportCategory,
    val description: String,
    val status: String = "PENDING_REVIEW",
    val createdAt: Long = System.currentTimeMillis(),
    val reporterName: String = "",
    val reportedName: String = ""
)

data class AuditEvent(
    val id: String,
    val actorId: String,
    val actorName: String,
    val eventType: AuditEventType,
    val targetId: String,
    val timestamp: Long = System.currentTimeMillis(),
    val description: String,
    val rawEventType: String = eventType.name,
    val metadataSummary: String? = null
)

enum class EvidenceCategory {
    DONOR_REPORTED,
    MUTUALLY_CONFIRMED,
    DOCUMENTATION_REVIEWED,
    PLATFORM_RECORDED_PAYMENT // Unused per Part 4 - payment functionality does not exist
}

enum class RecognitionPreferenceType {
    PUBLIC_DISPLAY_NAME,
    ANONYMOUS,
    OPT_OUT
}

data class RecognitionPreference(
    val userId: String,
    val preferenceType: RecognitionPreferenceType = RecognitionPreferenceType.PUBLIC_DISPLAY_NAME,
    val publicRecognitionEnabled: Boolean = true,
    val anonymousRecognition: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class DonorAchievement(
    val id: String,
    val donorId: String,
    val achievementType: String, // e.g. "City Top 3", "State Top 3", "National Top 3", "Donor of the Day", "Community Champion"
    val rankingScope: String, // "City", "State", "National"
    val rankingPeriod: String, // "Today", "This week", "This month", "All time"
    val rank: Int,
    val beneficiaryHouseholdsHelped: Int,
    val mutuallyConfirmedAssistanceCount: Int,
    val mutuallyConfirmedAssistanceValue: Double,
    val evidenceLevel: String = "MUTUALLY_CONFIRMED",
    val achievedAt: Long = System.currentTimeMillis()
)

data class HallOfFameItem(
    val category: String, // "Donor of Today", "Most Families Helped Today", "Rising Star", "Community Champion"
    val donorId: String,
    val donorDisplayName: String,
    val avatar: String? = null,
    val eligibleBeneficiariesHelped: Int,
    val eligibleAssistanceCount: Int,
    val eligibleAssistanceValue: Double,
    val recognitionPeriod: String, // "Today", "Past 7 days", "All time"
    val isAnonymous: Boolean = false
)

data class LeaderboardEntry(
    val donorId: String,
    val displayName: String,
    val avatar: String? = null,
    val geographicalScope: String = "National",
    val geographicalLocation: String = "All India",
    val rankingCategory: String = "Champions",
    val rankingPeriod: String = "All time",
    val rank: Int = 0,
    val eligibleBeneficiaryCount: Int = 0,
    val eligibleAssistanceCount: Int = 0,
    val eligibleAssistanceValue: Double = 0.0,
    val isAnonymous: Boolean = false,
    val confirmedAmount: Double = eligibleAssistanceValue,
    val beneficiariesHelped: Int = eligibleBeneficiaryCount,
    val completedCount: Int = eligibleAssistanceCount,
    val mutuallyConfirmedCount: Int = eligibleAssistanceCount,
    val championScore: Int = (eligibleBeneficiaryCount * 15) + (eligibleAssistanceCount * 10),
    val state: String = geographicalLocation,
    val city: String = geographicalLocation
)

object AssistanceLifecycle {
    fun canTransition(from: AssistanceStatus, to: AssistanceStatus): Boolean {
        if (from == to) return true
        return when (from) {
            AssistanceStatus.DRAFT -> to in listOf(AssistanceStatus.SUBMITTED, AssistanceStatus.WITHDRAWN)
            AssistanceStatus.SUBMITTED -> to in listOf(AssistanceStatus.UNDER_REVIEW, AssistanceStatus.WITHDRAWN, AssistanceStatus.REJECTED)
            AssistanceStatus.UNDER_REVIEW -> to in listOf(AssistanceStatus.VERIFIED, AssistanceStatus.AVAILABLE, AssistanceStatus.REJECTED, AssistanceStatus.WITHDRAWN)
            AssistanceStatus.VERIFIED -> to in listOf(AssistanceStatus.AVAILABLE, AssistanceStatus.CONTACT_REQUESTED, AssistanceStatus.WITHDRAWN)
            AssistanceStatus.AVAILABLE -> to in listOf(AssistanceStatus.CONTACT_REQUESTED, AssistanceStatus.WITHDRAWN, AssistanceStatus.EXPIRED, AssistanceStatus.CLOSED)
            AssistanceStatus.CONTACT_REQUESTED -> to in listOf(AssistanceStatus.CONNECTED, AssistanceStatus.AVAILABLE, AssistanceStatus.WITHDRAWN)
            AssistanceStatus.CONNECTED -> to in listOf(AssistanceStatus.ASSISTANCE_IN_PROGRESS, AssistanceStatus.AVAILABLE, AssistanceStatus.CLOSED)
            AssistanceStatus.ASSISTANCE_IN_PROGRESS -> to in listOf(AssistanceStatus.HELP_REPORTED, AssistanceStatus.CONNECTED, AssistanceStatus.CLOSED)
            AssistanceStatus.HELP_REPORTED -> to in listOf(AssistanceStatus.MUTUALLY_CONFIRMED, AssistanceStatus.DOCUMENTED, AssistanceStatus.ASSISTANCE_IN_PROGRESS, AssistanceStatus.CLOSED)
            AssistanceStatus.MUTUALLY_CONFIRMED -> to in listOf(AssistanceStatus.DOCUMENTED, AssistanceStatus.CLOSED)
            AssistanceStatus.DOCUMENTED -> to == AssistanceStatus.CLOSED
            AssistanceStatus.CLOSED, AssistanceStatus.REJECTED, AssistanceStatus.EXPIRED, AssistanceStatus.WITHDRAWN -> false
        }
    }
}

/**
 * Centralized lifecycle & visibility rules for assistance requests across UI and tests.
 * Never invents backend permissions; mirrors current backend moderation/status rules.
 */
object RequestLifecyclePolicy {
    val TERMINAL_ASSISTANCE_STATUSES = setOf(
        AssistanceStatus.CLOSED,
        AssistanceStatus.REJECTED,
        AssistanceStatus.EXPIRED,
        AssistanceStatus.WITHDRAWN,
        AssistanceStatus.MUTUALLY_CONFIRMED,
        AssistanceStatus.DOCUMENTED
    )

    val HELPER_HIDDEN_ASSISTANCE_STATUSES = setOf(
        AssistanceStatus.DRAFT,
        AssistanceStatus.SUBMITTED,
        AssistanceStatus.UNDER_REVIEW,
        AssistanceStatus.REJECTED,
        AssistanceStatus.WITHDRAWN,
        AssistanceStatus.EXPIRED
    )

    fun isTerminal(request: AssistanceRequest): Boolean =
        request.assistanceStatus in TERMINAL_ASSISTANCE_STATUSES ||
            request.moderationStatus == ModerationStatus.REJECTED

    fun canOwnerEditRequest(request: AssistanceRequest, viewerId: String?): Boolean =
        viewerId != null && request.beneficiaryId == viewerId && !isTerminal(request)

    fun canOwnerManageAttachments(request: AssistanceRequest, viewerId: String?): Boolean =
        canOwnerEditRequest(request, viewerId)

    /**
     * Determines whether the UI may display the bill documents section / attempt authorized fetch:
     * - Authenticated admins: always permitted.
     * - Request beneficiary (owner): permitted on their own request.
     * - Helpers / non-owners: strictly ONLY when moderationStatus == APPROVED and the request is
     *   active (including HELP_REPORTED, excluding pending/needs-changes/rejected/withdrawn/expired/terminal).
     */
    fun canViewerAccessBillDocumentsUi(
        request: AssistanceRequest,
        viewerId: String?,
        viewerIsAdmin: Boolean
    ): Boolean {
        if (viewerIsAdmin) return true
        if (viewerId != null && request.beneficiaryId == viewerId) return true
        return request.moderationStatus == ModerationStatus.APPROVED &&
            !isTerminal(request) &&
            request.assistanceStatus !in HELPER_HIDDEN_ASSISTANCE_STATUSES
    }

    fun canHelperOfferHelp(request: AssistanceRequest, viewerId: String?): Boolean =
        viewerId != null &&
            request.beneficiaryId != viewerId &&
            request.moderationStatus == ModerationStatus.APPROVED &&
            !isTerminal(request)
}
