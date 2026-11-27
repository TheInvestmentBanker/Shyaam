package com.example.data.local.mappers

import com.example.data.local.entities.AssistanceRecordEntity
import com.example.data.local.entities.AssistanceRequestEntity
import com.example.data.local.entities.AuditEventEntity
import com.example.data.local.entities.ContactConsentEntity
import com.example.data.local.entities.ContactRequestEntity
import com.example.data.local.entities.NotificationEntity
import com.example.data.local.entities.UserEntity
import com.example.data.local.entities.UserReportEntity
import com.example.domain.model.AccountStatus
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceRecord
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.AuditEvent
import com.example.domain.model.AuditEventType
import com.example.domain.model.CommunicationChannel
import com.example.domain.model.ConfirmationStatus
import com.example.domain.model.ConsentStatus
import com.example.domain.model.ContactConsent
import com.example.domain.model.ContactRequest
import com.example.domain.model.ContactRequestStatus
import com.example.domain.model.NotificationItem
import com.example.domain.model.PublicVisibility
import com.example.domain.model.ReportCategory
import com.example.domain.model.SharedContactMethods
import com.example.domain.model.User
import com.example.domain.model.UserReport
import com.example.domain.model.UserRole

fun UserEntity.toDomain(): User {
    val roles = userRolesCsv.split(",")
        .filter { it.isNotBlank() }
        .mapNotNull {
            try { UserRole.valueOf(it.trim()) } catch (_: Exception) { null }
        }
    return User(
        id = id,
        fullName = fullName,
        displayName = displayName,
        email = email,
        mobileNumber = mobileNumber,
        city = city,
        state = state,
        profileImage = profileImage,
        userRoles = if (roles.isEmpty()) listOf(UserRole.DONOR) else roles,
        publicVisibility = try { PublicVisibility.valueOf(publicVisibility) } catch (_: Exception) { PublicVisibility.PUBLIC_NAME },
        accountStatus = try { AccountStatus.valueOf(accountStatus) } catch (_: Exception) { AccountStatus.ACTIVE },
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun User.toEntity(): UserEntity {
    return UserEntity(
        id = id,
        fullName = fullName,
        displayName = displayName,
        email = email,
        mobileNumber = mobileNumber,
        city = city,
        state = state,
        profileImage = profileImage,
        userRolesCsv = userRoles.joinToString(",") { it.name },
        publicVisibility = publicVisibility.name,
        accountStatus = accountStatus.name,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun AssistanceRequestEntity.toDomain(): AssistanceRequest {
    val parsedTier = try {
        com.example.domain.model.UrgencyTier.valueOf(urgencyTier)
    } catch (_: Exception) {
        com.example.domain.model.UrgencyTier.NORMAL
    }
    return AssistanceRequest(
        id = id,
        beneficiaryId = beneficiaryId,
        beneficiaryDisplayName = beneficiaryDisplayName,
        category = try { AssistanceCategory.valueOf(category) } catch (_: Exception) { AssistanceCategory.OTHER },
        institutionName = institutionName,
        billReference = billReference,
        billAmount = billAmount,
        outstandingAmount = outstandingAmount,
        amountConfirmedSoFar = amountConfirmedSoFar,
        dueDate = dueDate,
        description = description,
        city = city,
        state = state,
        documentReference = documentReference,
        imageCount = imageCount,
        helperBillVisibility = helperBillVisibility,
        publicVisibility = try { PublicVisibility.valueOf(publicVisibility) } catch (_: Exception) { PublicVisibility.FIRST_NAME_ONLY },
        moderationStatus = com.example.domain.model.ModerationStatus.fromApi(moderationStatus),
        moderationNote = moderationNote,
        moderatedAt = moderatedAt,
        verificationStatus = com.example.domain.model.VerificationStatus.fromApi(verificationStatus),
        assistanceStatus = AssistanceStatus.fromApi(assistanceStatus),
        urgencyTier = parsedTier,
        urgencyScore = urgencyScore,
        boostUsed = boostUsed,
        boostActive = boostActive && (boostActiveUntil == null || boostActiveUntil > System.currentTimeMillis()),
        boostActiveUntil = boostActiveUntil,
        isUrgent = isUrgent || parsedTier == com.example.domain.model.UrgencyTier.CRITICAL || parsedTier == com.example.domain.model.UrgencyTier.URGENT,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun AssistanceRequest.toEntity(): AssistanceRequestEntity {
    return AssistanceRequestEntity(
        id = id,
        beneficiaryId = beneficiaryId,
        beneficiaryDisplayName = beneficiaryDisplayName,
        category = category.name,
        institutionName = institutionName,
        billReference = billReference,
        billAmount = billAmount,
        outstandingAmount = outstandingAmount,
        amountConfirmedSoFar = amountConfirmedSoFar,
        dueDate = dueDate,
        description = description,
        city = city,
        state = state,
        documentReference = documentReference,
        imageCount = imageCount,
        helperBillVisibility = helperBillVisibility,
        publicVisibility = publicVisibility.name,
        moderationStatus = moderationStatus.name,
        moderationNote = moderationNote,
        moderatedAt = moderatedAt,
        verificationStatus = verificationStatus.name,
        assistanceStatus = assistanceStatus.name,
        urgencyTier = urgencyTier.name,
        urgencyScore = urgencyScore,
        boostUsed = boostUsed,
        boostActive = boostActive,
        boostActiveUntil = boostActiveUntil,
        isUrgent = isUrgent,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun ContactRequestEntity.toDomain(): ContactRequest {
    val available = availableChannelsCsv.split(",")
        .filter { it.isNotBlank() }
        .mapNotNull {
            try { CommunicationChannel.valueOf(it.trim()) } catch (_: Exception) { null }
        }
    return ContactRequest(
        id = id,
        donorId = donorId,
        donorName = donorName,
        donorCity = donorCity,
        beneficiaryId = beneficiaryId,
        assistanceRequestId = assistanceRequestId,
        introductionMessage = introductionMessage,
        status = try { ContactRequestStatus.valueOf(status) } catch (_: Exception) { ContactRequestStatus.PENDING },
        createdAt = createdAt,
        acceptedAt = acceptedAt,
        rejectedAt = rejectedAt,
        institutionName = institutionName,
        beneficiaryPublicLabel = beneficiaryPublicLabel,
        category = try { AssistanceCategory.valueOf(category) } catch (_: Exception) { AssistanceCategory.OTHER },
        availableContactChannels = available
    )
}

fun ContactRequest.toEntity(): ContactRequestEntity {
    return ContactRequestEntity(
        id = id,
        donorId = donorId,
        donorName = donorName,
        donorCity = donorCity,
        beneficiaryId = beneficiaryId,
        assistanceRequestId = assistanceRequestId,
        introductionMessage = introductionMessage,
        status = status.name,
        createdAt = createdAt,
        acceptedAt = acceptedAt,
        rejectedAt = rejectedAt,
        institutionName = institutionName,
        beneficiaryPublicLabel = beneficiaryPublicLabel,
        category = category.name,
        availableChannelsCsv = availableContactChannels.joinToString(",") { it.name }
    )
}

fun ContactConsentEntity.toDomain(): ContactConsent {
    val channels = selectedChannelsCsv.split(",")
        .filter { it.isNotBlank() }
        .mapNotNull {
            try { CommunicationChannel.valueOf(it.trim()) } catch (_: Exception) { null }
        }
    val status = try { ConsentStatus.valueOf(consentStatus) } catch (_: Exception) { ConsentStatus.GRANTED }
    val structured = if (status == ConsentStatus.GRANTED) {
        SharedContactMethods(
            whatsappNumber = sharedWhatsappNumber,
            whatsappUrl = sharedWhatsappUrl,
            alternativeEmail = sharedEmail,
            instagramUrl = sharedInstagramUrl,
            facebookUrl = sharedFacebookUrl
        ).takeIf { it.hasAnyMethod() }
    } else {
        null
    }
    return ContactConsent(
        id = id,
        contactRequestId = contactRequestId,
        beneficiaryId = beneficiaryId,
        selectedChannels = channels,
        sharedContactDetail = if (status == ConsentStatus.GRANTED) sharedContactDetail else "",
        consentStatus = status,
        grantedAt = grantedAt,
        revokedAt = revokedAt,
        assistanceRequestId = assistanceRequestId,
        helperId = helperId,
        sharedContacts = structured
    )
}

fun ContactConsent.toEntity(): ContactConsentEntity {
    val active = consentStatus == ConsentStatus.GRANTED
    return ContactConsentEntity(
        id = id,
        contactRequestId = contactRequestId,
        beneficiaryId = beneficiaryId,
        selectedChannelsCsv = selectedChannels.joinToString(",") { it.name },
        sharedContactDetail = if (active) sharedContactDetail else "",
        consentStatus = consentStatus.name,
        grantedAt = grantedAt,
        revokedAt = revokedAt,
        assistanceRequestId = assistanceRequestId,
        helperId = helperId,
        sharedWhatsappNumber = if (active) sharedContacts?.whatsappNumber else null,
        sharedWhatsappUrl = if (active) sharedContacts?.whatsappUrl else null,
        sharedEmail = if (active) sharedContacts?.alternativeEmail else null,
        sharedInstagramUrl = if (active) sharedContacts?.instagramUrl else null,
        sharedFacebookUrl = if (active) sharedContacts?.facebookUrl else null
    )
}

fun AssistanceRecordEntity.toDomain(): AssistanceRecord {
    return AssistanceRecord(
        id = id,
        assistanceRequestId = assistanceRequestId,
        donorId = donorId,
        donorName = donorName,
        beneficiaryId = beneficiaryId,
        reportedAmount = reportedAmount,
        donorConfirmation = donorConfirmation,
        beneficiaryConfirmation = beneficiaryConfirmation,
        evidenceReference = evidenceReference,
        isIndependentlyDocumented = isIndependentlyDocumented,
        confirmationStatus = try { ConfirmationStatus.valueOf(confirmationStatus) } catch (_: Exception) { ConfirmationStatus.PENDING_CONFIRMATION },
        createdAt = createdAt,
        updatedAt = updatedAt,
        institutionName = institutionName,
        beneficiaryPublicLabel = beneficiaryPublicLabel
    )
}

fun AssistanceRecord.toEntity(): AssistanceRecordEntity {
    return AssistanceRecordEntity(
        id = id,
        assistanceRequestId = assistanceRequestId,
        donorId = donorId,
        donorName = donorName,
        beneficiaryId = beneficiaryId,
        reportedAmount = reportedAmount,
        donorConfirmation = donorConfirmation,
        beneficiaryConfirmation = beneficiaryConfirmation,
        evidenceReference = evidenceReference,
        isIndependentlyDocumented = isIndependentlyDocumented,
        confirmationStatus = confirmationStatus.name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        institutionName = institutionName,
        beneficiaryPublicLabel = beneficiaryPublicLabel
    )
}

fun NotificationEntity.toDomain(): NotificationItem {
    return NotificationItem(
        id = id,
        userId = userId,
        title = title,
        message = message,
        notificationType = notificationType,
        relatedId = relatedId,
        isRead = isRead,
        createdAt = createdAt
    )
}

fun NotificationItem.toEntity(): NotificationEntity {
    return NotificationEntity(
        id = id,
        userId = userId,
        title = title,
        message = message,
        notificationType = notificationType,
        relatedId = relatedId,
        isRead = isRead,
        createdAt = createdAt
    )
}

fun UserReportEntity.toDomain(): UserReport {
    return UserReport(
        id = id,
        reporterId = reporterId,
        reportedUserId = reportedUserId,
        assistanceRequestId = assistanceRequestId,
        reportCategory = ReportCategory.fromApiCategory(reportCategory),
        description = description,
        status = status,
        createdAt = createdAt
    )
}

fun UserReport.toEntity(): UserReportEntity {
    return UserReportEntity(
        id = id,
        reporterId = reporterId,
        reportedUserId = reportedUserId,
        assistanceRequestId = assistanceRequestId,
        reportCategory = reportCategory.name,
        description = description,
        status = status,
        createdAt = createdAt
    )
}

fun AuditEventEntity.toDomain(): AuditEvent {
    return AuditEvent(
        id = id,
        actorId = actorId,
        actorName = actorName,
        eventType = AuditEventType.fromApiEventType(eventType),
        targetId = targetId,
        timestamp = timestamp,
        description = description,
        rawEventType = eventType
    )
}

fun AuditEvent.toEntity(): AuditEventEntity {
    return AuditEventEntity(
        id = id,
        actorId = actorId,
        actorName = actorName,
        eventType = eventType.name,
        targetId = targetId,
        timestamp = timestamp,
        description = description
    )
}
