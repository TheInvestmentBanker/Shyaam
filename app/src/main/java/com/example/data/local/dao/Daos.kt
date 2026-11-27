package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.entities.AssistanceRecordEntity
import com.example.data.local.entities.AssistanceRequestEntity
import com.example.data.local.entities.AuditEventEntity
import com.example.data.local.entities.ContactConsentEntity
import com.example.data.local.entities.ContactRequestEntity
import com.example.data.local.entities.NotificationEntity
import com.example.data.local.entities.UserEntity
import com.example.data.local.entities.UserReportEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users")
    fun getAllUsers(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE id = :userId")
    suspend fun getUserById(userId: String): UserEntity?

    @Query("SELECT * FROM users WHERE id = :userId")
    fun observeUserById(userId: String): Flow<UserEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: UserEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsers(users: List<UserEntity>)

    @Update
    suspend fun updateUser(user: UserEntity)

    @Query("UPDATE users SET accountStatus = :status WHERE id = :userId")
    suspend fun updateUserStatus(userId: String, status: String)

    @Query("DELETE FROM users")
    suspend fun clearUsers()
}

@Dao
interface AssistanceRequestDao {
    @Query("SELECT * FROM assistance_requests ORDER BY isUrgent DESC, createdAt DESC")
    fun getAllRequests(): Flow<List<AssistanceRequestEntity>>

    @Query("SELECT * FROM assistance_requests WHERE id = :requestId")
    suspend fun getRequestById(requestId: String): AssistanceRequestEntity?

    @Query("SELECT * FROM assistance_requests WHERE id = :requestId")
    fun observeRequestById(requestId: String): Flow<AssistanceRequestEntity?>

    @Query("SELECT * FROM assistance_requests WHERE beneficiaryId = :beneficiaryId ORDER BY createdAt DESC")
    fun getRequestsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRequestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequest(request: AssistanceRequestEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequests(requests: List<AssistanceRequestEntity>)

    @Update
    suspend fun updateRequest(request: AssistanceRequestEntity)

    @Query("UPDATE assistance_requests SET assistanceStatus = :status, updatedAt = :updatedAt WHERE id = :requestId")
    suspend fun updateRequestStatus(requestId: String, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE assistance_requests SET verificationStatus = :vStatus, updatedAt = :updatedAt WHERE id = :requestId")
    suspend fun updateVerificationStatus(requestId: String, vStatus: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE assistance_requests SET helperBillVisibility = :visible, updatedAt = :updatedAt WHERE id = :requestId")
    suspend fun updateHelperBillVisibility(requestId: String, visible: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM assistance_requests WHERE id = :requestId")
    suspend fun deleteRequest(requestId: String)

    @Query("DELETE FROM assistance_requests")
    suspend fun clearRequests()
}

@Dao
interface ContactRequestDao {
    @Query("SELECT * FROM contact_requests ORDER BY createdAt DESC")
    fun getAllContactRequests(): Flow<List<ContactRequestEntity>>

    @Query("SELECT * FROM contact_requests WHERE id = :id")
    suspend fun getContactRequestById(id: String): ContactRequestEntity?

    @Query("SELECT * FROM contact_requests WHERE beneficiaryId = :beneficiaryId ORDER BY createdAt DESC")
    fun getContactRequestsForBeneficiary(beneficiaryId: String): Flow<List<ContactRequestEntity>>

    @Query("SELECT * FROM contact_requests WHERE donorId = :donorId ORDER BY createdAt DESC")
    fun getContactRequestsByDonor(donorId: String): Flow<List<ContactRequestEntity>>

    @Query("SELECT * FROM contact_requests WHERE donorId = :donorId AND assistanceRequestId = :requestId AND status = 'PENDING' LIMIT 1")
    suspend fun getPendingRequest(donorId: String, requestId: String): ContactRequestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContactRequest(request: ContactRequestEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContactRequests(requests: List<ContactRequestEntity>)

    @Update
    suspend fun updateContactRequest(request: ContactRequestEntity)

    @Query("DELETE FROM contact_requests")
    suspend fun clearContactRequests()
}

@Dao
interface ContactConsentDao {
    @Query("SELECT * FROM contact_consents")
    fun observeAllConsents(): Flow<List<ContactConsentEntity>>

    @Query("SELECT * FROM contact_consents WHERE contactRequestId = :requestId LIMIT 1")
    suspend fun getConsentByContactRequestId(requestId: String): ContactConsentEntity?

    @Query("SELECT * FROM contact_consents WHERE contactRequestId = :requestId LIMIT 1")
    fun observeConsentByContactRequestId(requestId: String): Flow<ContactConsentEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConsent(consent: ContactConsentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConsents(consents: List<ContactConsentEntity>)

    @Update
    suspend fun updateConsent(consent: ContactConsentEntity)

    @Query("DELETE FROM contact_consents WHERE contactRequestId = :contactRequestId")
    suspend fun deleteByContactRequestId(contactRequestId: String)

    @Transaction
    suspend fun upsertAuthoritativeConsent(consent: ContactConsentEntity) {
        deleteByContactRequestId(consent.contactRequestId)
        insertConsent(consent)
    }

    @Query("DELETE FROM contact_consents")
    suspend fun clearConsents()
}

@Dao
interface AssistanceRecordDao {
    @Query("SELECT * FROM assistance_records ORDER BY createdAt DESC")
    fun getAllRecords(): Flow<List<AssistanceRecordEntity>>

    @Query("SELECT * FROM assistance_records WHERE donorId = :donorId ORDER BY createdAt DESC")
    fun getRecordsByDonor(donorId: String): Flow<List<AssistanceRecordEntity>>

    @Query("SELECT * FROM assistance_records WHERE beneficiaryId = :beneficiaryId ORDER BY createdAt DESC")
    fun getRecordsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRecordEntity>>

    @Query("SELECT * FROM assistance_records WHERE id = :recordId")
    suspend fun getRecordById(recordId: String): AssistanceRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: AssistanceRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(records: List<AssistanceRecordEntity>)

    @Update
    suspend fun updateRecord(record: AssistanceRecordEntity)

    @Query("DELETE FROM assistance_records")
    suspend fun clearRecords()
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY createdAt DESC")
    fun getNotificationsForUser(userId: String): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE userId = :userId AND isRead = 0")
    fun getUnreadCount(userId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: NotificationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotifications(notifications: List<NotificationEntity>)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markAsRead(id: String)

    @Query("UPDATE notifications SET isRead = 1 WHERE userId = :userId")
    suspend fun markAllAsRead(userId: String)

    @Query("DELETE FROM notifications")
    suspend fun clearNotifications()
}

@Dao
interface UserReportDao {
    @Query("SELECT * FROM user_reports ORDER BY createdAt DESC")
    fun getAllReports(): Flow<List<UserReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: UserReportEntity)

    @Query("UPDATE user_reports SET status = :status WHERE id = :reportId")
    suspend fun updateReportStatus(reportId: String, status: String)

    @Query("DELETE FROM user_reports")
    suspend fun clearReports()
}

@Dao
interface AuditEventDao {
    @Query("SELECT * FROM audit_events ORDER BY timestamp DESC")
    fun getAllAuditEvents(): Flow<List<AuditEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditEvent(event: AuditEventEntity)

    @Query("DELETE FROM audit_events")
    suspend fun clearAuditEvents()
}
