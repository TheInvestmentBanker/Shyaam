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

enum class VerificationStatus(val label: String) {
    SUBMITTED_DEMO("Submitted"),
    UNDER_REVIEW("Under Review"),
    VERIFIED_DEMO("Verified"),
    DOCUMENT_MATCHED("Document Matched"),
    REJECTED("Rejected")
}

enum class ModerationStatus(val label: String) {
    PENDING_REVIEW("Pending Review"),
    APPROVED("Approved"),
    NEEDS_CHANGES("Needs Changes"),
    REJECTED("Rejected")
}

enum class AssistanceStatus(val label: String) {
    DRAFT("Draft"),
    SUBMITTED("Submitted"),
    UNDER_REVIEW("Under Review"),
    VERIFIED_DEMO("Verified"),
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
    WITHDRAWN("Withdrawn")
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
    EMAIL("Email"),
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
    OTHER("Other Safety Concern")
}

enum class AuditEventType(val label: String) {
    USER_REGISTERED("User Registered"),
    USER_ROLE_SWITCHED("Role Updated"),
    REQUEST_CREATED("Request Created"),
    REQUEST_VERIFIED("Request Verified"),
    REQUEST_REJECTED("Request Rejected"),
    REQUEST_CLOSED("Request Closed"),
    CONTACT_OFFERED("Contact Offered"),
    CONTACT_ACCEPTED("Contact Accepted"),
    CONTACT_REJECTED("Contact Rejected"),
    ASSISTANCE_REPORTED("Assistance Reported"),
    ASSISTANCE_CONFIRMED("Assistance Mutually Confirmed"),
    REPORT_SUBMITTED("Safety Report Submitted"),
    USER_SUSPENDED("User Suspended"),
    URGENCY_BOOST_GRANTED("Urgency Boost Granted"),
    DEMO_DATA_RESET("System Maintenance")
}
