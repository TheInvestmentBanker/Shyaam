package com.example.domain.repositories

import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceRecord
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.AuditEvent
import com.example.domain.model.CommunicationChannel
import com.example.domain.model.ConfirmationStatus
import com.example.domain.model.ContactConsent
import com.example.domain.model.ContactRequest
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.NotificationItem
import com.example.domain.model.ReportCategory
import com.example.domain.model.User
import com.example.domain.model.UserReport
import com.example.domain.model.VerificationStatus
import kotlinx.coroutines.flow.Flow

interface UserRepository {
    fun getAllUsers(): Flow<List<User>>
    suspend fun getUserById(userId: String): User?
    fun observeUserById(userId: String): Flow<User?>
    suspend fun saveUser(user: User)
    suspend fun updateUserStatus(userId: String, status: com.example.domain.model.AccountStatus)
    suspend fun resetDemoUsers()
}

interface AssistanceRepository {
    fun getAllRequests(): Flow<List<AssistanceRequest>>
    suspend fun getRequestById(requestId: String): AssistanceRequest?
    fun observeRequestById(requestId: String): Flow<AssistanceRequest?>
    fun getRequestsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRequest>>
    suspend fun createRequest(request: AssistanceRequest): Result<String>
    suspend fun updateRequest(request: AssistanceRequest): Result<Unit>
    suspend fun updateRequestStatus(requestId: String, status: AssistanceStatus): Result<Unit>
    suspend fun updateVerificationStatus(requestId: String, status: VerificationStatus): Result<Unit>
    suspend fun deleteRequest(requestId: String): Result<Unit>
    suspend fun markRequestPaidIndependently(requestId: String): Result<Unit>
}

interface ContactRepository {
    fun getAllContactRequests(): Flow<List<ContactRequest>>
    suspend fun getContactRequestById(id: String): ContactRequest?
    fun getContactRequestsForBeneficiary(beneficiaryId: String): Flow<List<ContactRequest>>
    fun getContactRequestsByDonor(donorId: String): Flow<List<ContactRequest>>
    suspend fun offerHelp(
        donorId: String,
        donorName: String,
        donorCity: String,
        beneficiaryId: String,
        requestId: String,
        introductionMessage: String
    ): Result<String>
    suspend fun cancelContactRequest(requestId: String): Result<Unit>
    suspend fun acceptContactRequest(
        requestId: String,
        channels: List<CommunicationChannel>,
        sharedContactInfo: String
    ): Result<Unit>
    suspend fun rejectContactRequest(requestId: String): Result<Unit>
    suspend fun revokeConsent(contactRequestId: String): Result<Unit>
    suspend fun getConsentForRequest(contactRequestId: String): ContactConsent?
    fun observeConsentForRequest(contactRequestId: String): Flow<ContactConsent?>
}

interface AssistanceRecordRepository {
    fun getAllRecords(): Flow<List<AssistanceRecord>>
    fun getRecordsByDonor(donorId: String): Flow<List<AssistanceRecord>>
    fun getRecordsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRecord>>
    suspend fun reportAssistanceProvided(
        assistanceRequestId: String,
        donorId: String,
        donorName: String,
        beneficiaryId: String,
        amount: Double,
        evidenceReference: String?
    ): Result<String>
    suspend fun respondToAssistanceConfirmation(
        recordId: String,
        status: ConfirmationStatus
    ): Result<Unit>
    suspend fun markAsIndependentlyDocumented(recordId: String): Result<Unit>
    fun getLeaderboard(
        scope: String = "National",
        category: String = "Assistance",
        period: String = "All time",
        location: String? = null
    ): Flow<List<LeaderboardEntry>>
    fun getHallOfFame(): Flow<List<com.example.domain.model.HallOfFameItem>>
}

interface NotificationRepository {
    fun getNotificationsForUser(userId: String): Flow<List<NotificationItem>>
    fun getUnreadCount(userId: String): Flow<Int>
    suspend fun sendNotification(
        userId: String,
        title: String,
        message: String,
        type: String,
        relatedId: String? = null
    )
    suspend fun markAsRead(id: String)
    suspend fun markAllAsRead(userId: String)
}

interface ModerationRepository {
    fun getAllReports(): Flow<List<UserReport>>
    suspend fun submitReport(
        reporterId: String,
        reportedUserId: String,
        requestId: String?,
        category: ReportCategory,
        description: String
    ): Result<Unit>
    suspend fun updateReportStatus(reportId: String, status: String): Result<Unit>
    fun getAllAuditEvents(): Flow<List<AuditEvent>>
    suspend fun logAuditEvent(
        actorId: String,
        actorName: String,
        type: com.example.domain.model.AuditEventType,
        targetId: String,
        description: String
    )
}
