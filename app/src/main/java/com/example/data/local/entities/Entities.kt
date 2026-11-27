package com.example.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val fullName: String,
    val displayName: String,
    val email: String,
    val mobileNumber: String,
    val city: String,
    val state: String,
    val profileImage: String?,
    val userRolesCsv: String, // e.g. "DONOR,BENEFICIARY"
    val publicVisibility: String,
    val accountStatus: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "assistance_requests")
data class AssistanceRequestEntity(
    @PrimaryKey val id: String,
    val beneficiaryId: String,
    val beneficiaryDisplayName: String,
    val category: String,
    val institutionName: String,
    val billReference: String,
    val billAmount: Double,
    val outstandingAmount: Double,
    val amountConfirmedSoFar: Double = 0.0,
    val dueDate: Long,
    val description: String,
    val city: String,
    val state: String,
    val documentReference: String?,
    val imageCount: Int = 0,
    val helperBillVisibility: Boolean = false,
    val publicVisibility: String = "FIRST_NAME_ONLY",
    val moderationStatus: String = "PENDING_REVIEW",
    val moderationNote: String? = null,
    val moderatedAt: Long? = null,
    val verificationStatus: String,
    val assistanceStatus: String,
    val urgencyTier: String = "NORMAL",
    val urgencyScore: Double = 0.0,
    val boostUsed: Boolean = false,
    val boostActive: Boolean = false,
    val boostActiveUntil: Long? = null,
    val isUrgent: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "contact_requests")
data class ContactRequestEntity(
    @PrimaryKey val id: String,
    val donorId: String,
    val donorName: String,
    val donorCity: String,
    val beneficiaryId: String,
    val assistanceRequestId: String,
    val introductionMessage: String,
    val status: String,
    val createdAt: Long,
    val acceptedAt: Long?,
    val rejectedAt: Long?,
    val institutionName: String = "",
    val beneficiaryPublicLabel: String = "",
    val category: String = "OTHER",
    val availableChannelsCsv: String = ""
)

@Entity(
    tableName = "contact_consents",
    indices = [Index(value = ["contactRequestId"], unique = true)]
)
data class ContactConsentEntity(
    @PrimaryKey val id: String,
    val contactRequestId: String,
    val beneficiaryId: String,
    val selectedChannelsCsv: String,
    val sharedContactDetail: String,
    val consentStatus: String,
    val grantedAt: Long,
    val revokedAt: Long?,
    val assistanceRequestId: String = "",
    val helperId: String = "",
    val sharedWhatsappNumber: String? = null,
    val sharedWhatsappUrl: String? = null,
    val sharedEmail: String? = null,
    val sharedInstagramUrl: String? = null,
    val sharedFacebookUrl: String? = null
)

@Entity(tableName = "assistance_records")
data class AssistanceRecordEntity(
    @PrimaryKey val id: String,
    val assistanceRequestId: String,
    val donorId: String,
    val donorName: String,
    val beneficiaryId: String,
    val reportedAmount: Double,
    val donorConfirmation: Boolean,
    val beneficiaryConfirmation: Boolean,
    val evidenceReference: String?,
    val isIndependentlyDocumented: Boolean,
    val confirmationStatus: String,
    val createdAt: Long,
    val updatedAt: Long,
    val institutionName: String = "",
    val beneficiaryPublicLabel: String = ""
)

@Entity(tableName = "notifications")
data class NotificationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val message: String,
    val notificationType: String,
    val relatedId: String?,
    val isRead: Boolean,
    val createdAt: Long
)

@Entity(tableName = "user_reports")
data class UserReportEntity(
    @PrimaryKey val id: String,
    val reporterId: String,
    val reportedUserId: String,
    val assistanceRequestId: String?,
    val reportCategory: String,
    val description: String,
    val status: String,
    val createdAt: Long
)

@Entity(tableName = "audit_events")
data class AuditEventEntity(
    @PrimaryKey val id: String,
    val actorId: String,
    val actorName: String,
    val eventType: String,
    val targetId: String,
    val timestamp: Long,
    val description: String
)
