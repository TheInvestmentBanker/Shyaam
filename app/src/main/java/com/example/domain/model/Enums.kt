package com.example.domain.model

enum class UserRole {
    DONOR,
    BENEFICIARY,
    ADMIN
}

enum class AccountStatus {
    ACTIVE,
    SUSPENDED,
    UNDER_REVIEW
}

enum class PublicVisibility {
    ANONYMOUS,
    FIRST_NAME_ONLY,
    PUBLIC_NAME
}

enum class AssistanceCategory(val displayName: String, val iconName: String) {
    EDUCATION("Education", "school"),
    HEALTHCARE("Healthcare", "medical_services"),
    ELECTRICITY("Electricity", "bolt"),
    WATER("Water", "water_drop"),
    HOUSEHOLD("Essential Household", "home"),
    OTHER("Other Eligible", "category")
}

enum class UrgencyTier(val label: String, val sortRank: Int) {
    CRITICAL("Critical", 4),
    URGENT("Urgent", 3),
    UPCOMING("Upcoming", 2),
    NORMAL("Normal", 1)
}

enum class BeneficiaryRelation(val label: String) {
    SELF("Myself (Account Holder)"),
    PARENT("Parent"),
    SPOUSE("Spouse"),
    CHILD("Child / Dependent"),
    SIBLING("Sibling"),
    OTHER_FAMILY("Other Immediate Family Member");

    companion object {
        fun fromLabel(label: String): BeneficiaryRelation =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) || it.name.equals(label, ignoreCase = true) }
                ?: SELF
    }
}

enum class VerificationStatus(val label: String) {
    SUBMITTED("Submitted"),
    UNDER_REVIEW("Under Review"),
    VERIFIED("Verified"),
    DOCUMENT_MATCHED("Document Matched"),
    REJECTED("Rejected");

    companion object {
        fun fromApi(raw: String?): VerificationStatus = when (raw?.trim()?.uppercase()) {
            "VERIFIED", "VERIFIED_DEMO" -> VERIFIED
            "DOCUMENT_MATCHED" -> DOCUMENT_MATCHED
            "UNDER_REVIEW" -> UNDER_REVIEW
            "REJECTED" -> REJECTED
            "SUBMITTED", "SUBMITTED_DEMO" -> SUBMITTED
            else -> SUBMITTED
        }
    }
}

enum class ModerationStatus(val label: String) {
    PENDING_REVIEW("Pending Review"),
    APPROVED("Approved"),
    NEEDS_CHANGES("Needs Changes"),
    REJECTED("Rejected");

    companion object {
        fun fromApi(raw: String?): ModerationStatus = when (raw?.trim()?.uppercase()) {
            "APPROVED" -> APPROVED
            "NEEDS_CHANGES" -> NEEDS_CHANGES
            "REJECTED" -> REJECTED
            else -> PENDING_REVIEW
        }
    }
}

enum class AssistanceStatus(val label: String) {
    DRAFT("Draft"),
    SUBMITTED("Submitted"),
    UNDER_REVIEW("Under Review"),
    VERIFIED("Verified"),
    AVAILABLE("Available for Help"),
    CONTACT_REQUESTED("Contact Requested"),
    CONNECTED("Connected"),
    ASSISTANCE_IN_PROGRESS("Assistance in Progress"),
    HELP_REPORTED("Help Reported"),
    MUTUALLY_CONFIRMED("Mutually Confirmed"),
    DOCUMENTED("Independently Documented"),
    CLOSED("Closed"),
    REJECTED("Rejected"),
    EXPIRED("Expired"),
    WITHDRAWN("Withdrawn");

    companion object {
        fun fromApi(raw: String?): AssistanceStatus = when (raw?.trim()?.uppercase()) {
            "VERIFIED", "VERIFIED_DEMO" -> VERIFIED
            else -> runCatching { valueOf(raw?.trim()?.uppercase().orEmpty()) }
                .getOrDefault(UNDER_REVIEW)
        }
    }
}

enum class ContactRequestStatus {
    PENDING,
    ACCEPTED,
    REJECTED,
    CANCELLED
}

enum class CommunicationChannel(val label: String) {
    WHATSAPP("WhatsApp"),
    PHONE_CALL("Phone Call"),
    EMAIL("Alternative Email"),
    INSTAGRAM("Instagram"),
    FACEBOOK("Facebook"),
    OTHER("Other Agreed Method")
}

enum class ConsentStatus {
    GRANTED,
    REVOKED,
    EXPIRED
}

enum class ConfirmationStatus {
    PENDING_CONFIRMATION,
    MUTUALLY_CONFIRMED,
    PARTIALLY_CONFIRMED,
    DISPUTED,
    DOCUMENTED_SETTLEMENT
}

enum class ReportCategory(val label: String) {
    DUPLICATE_BILL("Duplicate Bill"),
    ALTERED_DOCUMENT("Altered Document"),
    SUSPICIOUS_ACCOUNT("Suspicious Account"),
    REPEATED_CONTACT("Repeated Unsolicited Contact"),
    MONEY_MULE_ATTEMPT("Money Mule / Forwarding Attempt"),
    HARASSMENT("Harassment or Exploitation"),
    IMPERSONATION("Impersonation"),
    OTHER("Other Safety Concern");

    fun toApiCategory(): String = when (this) {
        DUPLICATE_BILL -> "DUPLICATE_REQUEST"
        ALTERED_DOCUMENT -> "FORGED_DOCUMENT"
        HARASSMENT, REPEATED_CONTACT -> "HARASSMENT"
        MONEY_MULE_ATTEMPT -> "PAYMENT_SOLICITATION"
        SUSPICIOUS_ACCOUNT, IMPERSONATION -> "SUSPECTED_FRAUD"
        OTHER -> "OTHER"
    }

    companion object {
        fun fromApiCategory(raw: String?): ReportCategory = when (raw?.trim()?.uppercase()) {
            "DUPLICATE_REQUEST", "DUPLICATE_BILL" -> DUPLICATE_BILL
            "FORGED_DOCUMENT", "ALTERED_DOCUMENT" -> ALTERED_DOCUMENT
            "PAYMENT_SOLICITATION", "MONEY_MULE_ATTEMPT" -> MONEY_MULE_ATTEMPT
            "SUSPECTED_FRAUD", "SUSPICIOUS_ACCOUNT" -> SUSPICIOUS_ACCOUNT
            "HARASSMENT" -> HARASSMENT
            "REPEATED_CONTACT" -> REPEATED_CONTACT
            "IMPERSONATION" -> IMPERSONATION
            "OTHER" -> OTHER
            else -> OTHER
        }
    }
}

enum class AuditEventType(val label: String) {
    USER_REGISTERED("User Registered"),
    USER_ROLE_SWITCHED("Role Updated"),
    REFRESH_TOKEN_REUSE_DETECTED("Refresh Token Reuse Detected"),
    PASSWORD_RESET_REQUESTED("Password Reset Requested"),
    PASSWORD_CHANGED("Password Changed"),
    ACCOUNT_DELETED("Account Deleted"),
    REQUEST_CREATED("Request Submitted"),
    REQUEST_VERIFIED("Request Approved"),
    REQUEST_NEEDS_CHANGES("Request Needs Changes"),
    REQUEST_MODERATION_PENDING("Request Returned to Pending Review"),
    REQUEST_REJECTED("Request Rejected"),
    REQUEST_CLOSED("Request Closed"),
    REQUEST_WITHDRAWN("Request Withdrawn"),
    REQUEST_IMAGES_UPLOADED("Bill Images Uploaded"),
    CONTACT_OFFERED("Contact Offered"),
    CONTACT_OFFER_ACCEPTED("Offer Accepted"),
    CONTACT_ACCEPTED("Contact Consent Granted"),
    CONTACT_CONSENT_REVOKED("Contact Consent Revoked"),
    CONTACT_REJECTED("Contact Declined"),
    ASSISTANCE_REPORTED("Assistance Reported"),
    ASSISTANCE_CONFIRMED("Assistance Mutually Confirmed"),
    ASSISTANCE_DISPUTED("Assistance Disputed"),
    REPORT_SUBMITTED("Safety Report Submitted"),
    REPORT_STATUS_UPDATED("Safety Report Updated"),
    USER_SUSPENDED("User Suspended"),
    USER_STATUS_UPDATED("User Status Updated"),
    ADS_CONFIG_UPDATED("Remote Ad Config Updated"),
    URGENCY_BOOST_GRANTED("Urgency Boost Granted"),
    DEMO_DATA_RESET("System Event");

    companion object {
        fun fromApiEventType(raw: String?): AuditEventType = when (raw?.trim()?.uppercase()) {
            "USER_REGISTERED" -> USER_REGISTERED
            "USER_ROLE_SWITCHED" -> USER_ROLE_SWITCHED
            "REFRESH_TOKEN_REUSE_DETECTED" -> REFRESH_TOKEN_REUSE_DETECTED
            "PASSWORD_RESET_REQUESTED" -> PASSWORD_RESET_REQUESTED
            "PASSWORD_CHANGED" -> PASSWORD_CHANGED
            "ACCOUNT_DELETED" -> ACCOUNT_DELETED
            "REQUEST_CREATED_PENDING_REVIEW", "REQUEST_CREATED" -> REQUEST_CREATED
            "ADMIN_MODERATION_APPROVED", "REQUEST_VERIFIED" -> REQUEST_VERIFIED
            "ADMIN_MODERATION_NEEDS_CHANGES", "REQUEST_NEEDS_CHANGES" -> REQUEST_NEEDS_CHANGES
            "ADMIN_MODERATION_PENDING_REVIEW", "REQUEST_MODERATION_PENDING" -> REQUEST_MODERATION_PENDING
            "ADMIN_MODERATION_REJECTED", "REQUEST_REJECTED" -> REQUEST_REJECTED
            "REQUEST_CLOSED" -> REQUEST_CLOSED
            "REQUEST_WITHDRAWN" -> REQUEST_WITHDRAWN
            "REQUEST_IMAGES_UPLOADED" -> REQUEST_IMAGES_UPLOADED
            "CONTACT_OFFER_CREATED", "CONTACT_OFFERED" -> CONTACT_OFFERED
            "CONTACT_OFFER_ACCEPTED" -> CONTACT_OFFER_ACCEPTED
            "CONTACT_CONSENT_GRANTED", "CONTACT_ACCEPTED" -> CONTACT_ACCEPTED
            "CONTACT_CONSENT_REVOKED" -> CONTACT_CONSENT_REVOKED
            "CONTACT_REJECTED" -> CONTACT_REJECTED
            "ASSISTANCE_REPORTED" -> ASSISTANCE_REPORTED
            "ASSISTANCE_MUTUALLY_CONFIRMED", "ASSISTANCE_CONFIRMED" -> ASSISTANCE_CONFIRMED
            "ASSISTANCE_DISPUTED" -> ASSISTANCE_DISPUTED
            "SAFETY_REPORT_SUBMITTED", "REPORT_SUBMITTED" -> REPORT_SUBMITTED
            "ADMIN_REPORT_INVESTIGATING", "ADMIN_REPORT_RESOLVED", "ADMIN_REPORT_DISMISSED", "REPORT_STATUS_UPDATED" -> REPORT_STATUS_UPDATED
            "ADMIN_USER_STATUS_SUSPENDED", "USER_SUSPENDED" -> USER_SUSPENDED
            "ADMIN_USER_STATUS_ACTIVE", "ADMIN_USER_STATUS_UNDER_REVIEW", "USER_STATUS_UPDATED" -> USER_STATUS_UPDATED
            "ADMIN_UPDATED_ADS_CONFIG", "ADS_CONFIG_UPDATED" -> ADS_CONFIG_UPDATED
            "URGENCY_BOOST_GRANTED_SSV", "URGENCY_BOOST_GRANTED" -> URGENCY_BOOST_GRANTED
            else -> DEMO_DATA_RESET
        }
    }
}
