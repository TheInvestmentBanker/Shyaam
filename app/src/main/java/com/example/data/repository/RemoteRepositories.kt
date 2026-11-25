package com.example.data.repository

import com.example.data.local.dao.*
import com.example.data.local.mappers.toDomain
import com.example.data.local.mappers.toEntity
import com.example.data.remote.*
import com.example.domain.model.*
import com.example.domain.repositories.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException

class RemoteUserRepository(
    private val api: ShyaamApiService,
    private val userDao: UserDao
) : UserRepository {
    override fun getAllUsers(): Flow<List<User>> =
        userDao.getAllUsers().map { list -> list.map { it.toDomain() } }

    override suspend fun getUserById(userId: String): User? =
        userDao.getUserById(userId)?.toDomain()

    override fun observeUserById(userId: String): Flow<User?> =
        userDao.observeUserById(userId).map { it?.toDomain() }

    override suspend fun saveUser(user: User) {
        userDao.insertUser(user.toEntity())
    }

    override suspend fun updateUserStatus(userId: String, status: AccountStatus) {
        val response = api.adminUpdateUserStatus(userId, AdminUserStatusBody(status.name))
        if (response.isSuccessful) {
            userDao.getUserById(userId)?.let { existing ->
                userDao.insertUser(existing.copy(accountStatus = status.name))
            }
        }
    }

    override suspend fun resetDemoUsers() {
        // Production builds never seed demo users
    }
}

class RemoteAssistanceRepository(
    private val api: ShyaamApiService,
    private val requestDao: AssistanceRequestDao
) : AssistanceRepository {

    override fun getAllRequests(): Flow<List<AssistanceRequest>> =
        requestDao.getAllRequests().map { list ->
            list.map { it.toDomain() }
                .sortedWith(compareByDescending<AssistanceRequest> { it.urgencyScore }.thenBy { it.dueDate })
        }

    override suspend fun getRequestById(requestId: String): AssistanceRequest? {
        return try {
            val res = api.getRequestById(requestId)
            val dto = res.body()?.request
            if (res.isSuccessful && dto != null) {
                val domain = dto.toDomain()
                requestDao.insertRequest(domain.toEntity())
                domain
            } else {
                requestDao.getRequestById(requestId)?.toDomain()
            }
        } catch (_: Exception) {
            requestDao.getRequestById(requestId)?.toDomain()
        }
    }

    override fun observeRequestById(requestId: String): Flow<AssistanceRequest?> =
        requestDao.observeRequestById(requestId).map { it?.toDomain() }

    override fun getRequestsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRequest>> =
        requestDao.getRequestsByBeneficiary(beneficiaryId).map { list -> list.map { it.toDomain() } }

    data class PaginatedFeedResult(
        val items: List<AssistanceRequest>,
        val hasMore: Boolean,
        val total: Int,
        val page: Int
    )

    suspend fun fetchRequestByIdResult(requestId: String): Result<AssistanceRequest> = withContext(Dispatchers.IO) {
        try {
            val res = api.getRequestById(requestId)
            val dto = res.body()?.request
            if (res.isSuccessful && dto != null) {
                val domain = dto.toDomain()
                requestDao.insertRequest(domain.toEntity())
                Result.success(domain)
            } else {
                val cached = requestDao.getRequestById(requestId)?.toDomain()
                if (cached != null) {
                    Result.success(cached)
                } else {
                    Result.failure(
                        Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not load assistance request."))
                    )
                }
            }
        } catch (_: IOException) {
            val cached = requestDao.getRequestById(requestId)?.toDomain()
            if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(Exception("Cannot connect to Shyaam server right now. Check your connection and retry."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshFeed(
        category: String? = null,
        state: String? = null,
        city: String? = null,
        urgencyTier: String? = null,
        searchQuery: String? = null,
        page: Int = 1,
        limit: Int = 25
    ): Result<PaginatedFeedResult> = withContext(Dispatchers.IO) {
        try {
            val res = api.getRequests(
                page = page,
                limit = limit,
                category = category,
                state = state,
                city = city,
                urgencyTier = urgencyTier,
                searchQuery = searchQuery
            )
            val body = res.body()
            if (res.isSuccessful && body != null) {
                val items = body.items.map { it.toDomain() }
                if (page == 1 && category == null && state == null && city == null && urgencyTier == null && searchQuery.isNullOrBlank()) {
                    requestDao.clearRequests()
                }
                requestDao.insertRequests(items.map { it.toEntity() })
                Result.success(
                    PaginatedFeedResult(
                        items = items,
                        hasMore = body.hasMore,
                        total = body.total,
                        page = body.page
                    )
                )
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to load assistance requests."))
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot connect to Shyaam server. Pull to retry when online."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshMyRequests(): Result<List<AssistanceRequest>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getRequests(page = 1, limit = 50, mine = true)
            val body = res.body()
            if (res.isSuccessful && body != null) {
                val items = body.items.map { it.toDomain() }
                requestDao.insertRequests(items.map { it.toEntity() })
                Result.success(items)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not load your requests."))
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Offline: could not refresh your submitted requests."))
        }
    }

    override suspend fun createRequest(request: AssistanceRequest): Result<String> =
        createRequestWithIdempotency(request, idempotencyKey = null)

    suspend fun createRequestWithIdempotency(
        request: AssistanceRequest,
        idempotencyKey: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val response = api.createRequest(
                body = CreateRequestBody(
                    category = request.category.name,
                    institutionName = request.institutionName,
                    billReference = request.billReference,
                    billAmount = request.billAmount,
                    outstandingAmount = request.outstandingAmount,
                    dueDate = request.dueDate,
                    description = request.description,
                    city = request.city,
                    state = request.state,
                    publicVisibility = request.publicVisibility.name
                ),
                idempotencyKey = idempotencyKey
            )
            val created = response.body()?.request
            if (response.isSuccessful && created != null) {
                val domain = created.toDomain()
                requestDao.insertRequest(domain.toEntity())
                Result.success(domain.id)
            } else {
                Result.failure(
                    Exception(
                        NetworkClient.parseApiError(
                            response.errorBody()?.string(),
                            "Could not submit assistance request."
                        )
                    )
                )
            }
        } catch (_: IOException) {
            Result.failure(
                Exception("No connection to server. Your draft is preserved—please retry once online.")
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadImages(
        requestId: String,
        preparedImages: List<PreparedDocument>
    ): Result<List<RequestImageMeta>> = withContext(Dispatchers.IO) {
        if (preparedImages.isEmpty()) return@withContext Result.success(emptyList())
        if (preparedImages.size > DocumentUploadHelper.MAX_IMAGES_PER_REQUEST) {
            return@withContext Result.failure(
                IllegalArgumentException("You can upload at most ${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST} bill images per request.")
            )
        }
        try {
            val parts = preparedImages.map { it.toMultipartPart("images") }
            val response = api.uploadRequestImages(requestId, parts)
            val uploaded = response.body()?.images.orEmpty()
            if (response.isSuccessful) {
                getRequestById(requestId)
                Result.success(
                    uploaded.map {
                        RequestImageMeta(it.id, it.filename, it.mimeType, it.sizeBytes, it.uploadedAt)
                    }
                )
            } else {
                Result.failure(
                    Exception(
                        NetworkClient.parseApiError(
                            response.errorBody()?.string(),
                            "Bill image upload failed."
                        )
                    )
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Connection interrupted during image upload. Please retry."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadDocument(requestId: String, preparedDocument: PreparedDocument): Result<String> =
        uploadImages(requestId, listOf(preparedDocument)).map { list ->
            list.firstOrNull()?.filename ?: preparedDocument.filename
        }

    suspend fun downloadPrivateImage(requestId: String, imageId: String): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.downloadRequestImage(requestId, imageId)
                val bytes = res.body()?.bytes()
                if (res.isSuccessful && bytes != null && bytes.isNotEmpty()) {
                    Result.success(bytes)
                } else {
                    Result.failure(
                        Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not load private bill image."))
                    )
                }
            } catch (_: IOException) {
                Result.failure(Exception("Cannot load bill image while offline."))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun checkBoostEligibility(requestId: String): Result<BoostEligibility> = withContext(Dispatchers.IO) {
        try {
            val res = api.getBoostEligibility(requestId)
            val body = res.body()
            if (res.isSuccessful && body != null) {
                Result.success(body.toDomain())
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not check boost eligibility."))
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateRequest(request: AssistanceRequest): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.updateRequest(
                request.id,
                UpdateRequestBody(
                    institutionName = request.institutionName,
                    outstandingAmount = request.outstandingAmount,
                    dueDate = request.dueDate,
                    description = request.description,
                    city = request.city,
                    state = request.state,
                    publicVisibility = request.publicVisibility.name
                )
            )
            val updated = res.body()?.request
            if (res.isSuccessful && updated != null) {
                requestDao.insertRequest(updated.toDomain().toEntity())
                Result.success(Unit)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not update request."))
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot update request while offline."))
        }
    }

    override suspend fun updateRequestStatus(requestId: String, status: AssistanceStatus): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val closeStatus = if (status == AssistanceStatus.WITHDRAWN) "WITHDRAWN" else "CLOSED"
                val res = api.closeRequest(requestId, CloseRequestBody(closeStatus))
                val updated = res.body()?.request
                if (res.isSuccessful && updated != null) {
                    requestDao.insertRequest(updated.toDomain().toEntity())
                    Result.success(Unit)
                } else {
                    Result.failure(
                        Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not update status."))
                    )
                }
            } catch (e: IOException) {
                Result.failure(Exception("Cannot update request status while offline."))
            }
        }

    suspend fun moderateRequest(
        requestId: String,
        decision: ModerationStatus,
        note: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.adminModerateRequest(
                requestId,
                AdminModerateRequestBody(
                    decision = decision.name,
                    note = note?.trim()?.takeIf { it.isNotBlank() }
                )
            )
            if (res.isSuccessful) {
                getRequestById(requestId)
                Result.success(Unit)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Moderation update failed."))
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot moderate while offline."))
        }
    }

    override suspend fun updateVerificationStatus(requestId: String, status: VerificationStatus): Result<Unit> =
        when (status) {
            VerificationStatus.VERIFIED_DEMO, VerificationStatus.DOCUMENT_MATCHED ->
                moderateRequest(requestId, ModerationStatus.APPROVED)
            VerificationStatus.REJECTED ->
                moderateRequest(requestId, ModerationStatus.REJECTED)
            else ->
                moderateRequest(requestId, ModerationStatus.PENDING_REVIEW)
        }

    override suspend fun deleteRequest(requestId: String): Result<Unit> =
        updateRequestStatus(requestId, AssistanceStatus.WITHDRAWN)

    override suspend fun markRequestPaidIndependently(requestId: String): Result<Unit> =
        updateRequestStatus(requestId, AssistanceStatus.CLOSED)
}

class RemoteContactRepository(
    private val api: ShyaamApiService,
    private val contactDao: ContactRequestDao,
    private val consentDao: ContactConsentDao
) : ContactRepository {

    override fun getAllContactRequests(): Flow<List<ContactRequest>> =
        contactDao.getAllContactRequests().map { list -> list.map { it.toDomain() } }

    override suspend fun getContactRequestById(id: String): ContactRequest? =
        contactDao.getContactRequestById(id)?.toDomain()

    override fun getContactRequestsForBeneficiary(beneficiaryId: String): Flow<List<ContactRequest>> =
        contactDao.getContactRequestsForBeneficiary(beneficiaryId).map { list -> list.map { it.toDomain() } }

    override fun getContactRequestsByDonor(donorId: String): Flow<List<ContactRequest>> =
        contactDao.getContactRequestsByDonor(donorId).map { list -> list.map { it.toDomain() } }

    suspend fun refreshContacts(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sentRes = api.getSentContactRequests()
            val recvRes = api.getReceivedContactRequests()
            val allDtos = buildList {
                if (sentRes.isSuccessful) addAll(sentRes.body()?.items.orEmpty())
                if (recvRes.isSuccessful) addAll(recvRes.body()?.items.orEmpty())
            }.distinctBy { it.id }

            if (sentRes.isSuccessful || recvRes.isSuccessful) {
                contactDao.clearContactRequests()
                consentDao.clearConsents()
                contactDao.insertContactRequests(allDtos.map { it.toDomain().toEntity() })
                allDtos.mapNotNull { it.consent?.toDomain()?.toEntity() }.forEach {
                    consentDao.insertConsent(it)
                }
                Result.success(Unit)
            } else {
                Result.failure(Exception("Could not load contact activity."))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot reach server to refresh contacts."))
        }
    }

    override suspend fun offerHelp(
        donorId: String,
        donorName: String,
        donorCity: String,
        beneficiaryId: String,
        requestId: String,
        introductionMessage: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val res = api.createContactRequest(CreateContactBody(requestId, introductionMessage))
            val dto = res.body()?.contactRequest
            if (res.isSuccessful && dto != null) {
                contactDao.insertContactRequest(dto.toDomain().toEntity())
                Result.success(dto.id)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not send help offer."))
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot send help offer while offline."))
        }
    }

    override suspend fun cancelContactRequest(requestId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.cancelContactRequest(requestId)
            if (res.isSuccessful) {
                refreshContacts()
                Result.success(Unit)
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not cancel offer.")))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot cancel offer while offline."))
        }
    }

    override suspend fun acceptContactRequest(
        requestId: String,
        channels: List<CommunicationChannel>,
        sharedContactInfo: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val mappedChannels = channels.map { ch ->
            when (ch) {
                CommunicationChannel.PHONE_CALL -> "PHONE"
                CommunicationChannel.WHATSAPP -> "WHATSAPP"
                CommunicationChannel.EMAIL -> "EMAIL"
                CommunicationChannel.OTHER -> "INSTITUTION_DETAILS"
            }
        }
        try {
            val res = api.acceptContactRequest(requestId, AcceptContactBody(mappedChannels, sharedContactInfo))
            val dto = res.body()?.contactRequest
            if (res.isSuccessful && dto != null) {
                contactDao.insertContactRequest(dto.toDomain().toEntity())
                dto.consent?.let { consentDao.insertConsent(it.toDomain().toEntity()) }
                Result.success(Unit)
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not grant consent.")))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot grant contact consent while offline."))
        }
    }

    override suspend fun rejectContactRequest(requestId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.rejectContactRequest(requestId)
            if (res.isSuccessful) {
                res.body()?.contactRequest?.let { contactDao.insertContactRequest(it.toDomain().toEntity()) }
                Result.success(Unit)
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not decline request.")))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot decline request while offline."))
        }
    }

    override suspend fun revokeConsent(contactRequestId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.revokeConsent(contactRequestId)
            val dto = res.body()?.contactRequest
            if (res.isSuccessful && dto != null) {
                contactDao.insertContactRequest(dto.toDomain().toEntity())
                dto.consent?.let { consentDao.insertConsent(it.toDomain().toEntity()) }
                Result.success(Unit)
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not revoke consent.")))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot revoke consent while offline."))
        }
    }

    override suspend fun getConsentForRequest(contactRequestId: String): ContactConsent? {
        return try {
            val res = api.getConsentForContact(contactRequestId)
            val consent = res.body()?.contactRequest?.consent?.toDomain()
            if (res.isSuccessful && consent != null) {
                consentDao.insertConsent(consent.toEntity())
                consent
            } else {
                consentDao.getConsentByContactRequestId(contactRequestId)?.toDomain()
            }
        } catch (_: Exception) {
            consentDao.getConsentByContactRequestId(contactRequestId)?.toDomain()
        }
    }

    override fun observeConsentForRequest(contactRequestId: String): Flow<ContactConsent?> =
        consentDao.observeConsentByContactRequestId(contactRequestId).map { it?.toDomain() }

    fun observeAllConsents(): Flow<List<ContactConsent>> =
        consentDao.observeAllConsents().map { list -> list.map { it.toDomain() } }
}

class RemoteAssistanceRecordRepository(
    private val api: ShyaamApiService,
    private val recordDao: AssistanceRecordDao
) : AssistanceRecordRepository {

    override fun getAllRecords(): Flow<List<AssistanceRecord>> =
        recordDao.getAllRecords().map { list -> list.map { it.toDomain() } }

    override fun getRecordsByDonor(donorId: String): Flow<List<AssistanceRecord>> =
        recordDao.getRecordsByDonor(donorId).map { list -> list.map { it.toDomain() } }

    override fun getRecordsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRecord>> =
        recordDao.getRecordsByBeneficiary(beneficiaryId).map { list -> list.map { it.toDomain() } }

    suspend fun refreshRecords(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAssistanceRecords()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                recordDao.clearRecords()
                recordDao.insertRecords(items.map { it.toDomain().toEntity() })
                Result.success(Unit)
            } else {
                Result.failure(Exception("Could not load assistance records."))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Offline: could not refresh assistance records."))
        }
    }

    override suspend fun reportAssistanceProvided(
        assistanceRequestId: String,
        donorId: String,
        donorName: String,
        beneficiaryId: String,
        amount: Double,
        evidenceReference: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val res = api.reportAssistance(ReportAssistanceBody(assistanceRequestId, amount, evidenceReference))
            val rec = res.body()?.record
            if (res.isSuccessful && rec != null) {
                recordDao.insertRecord(rec.toDomain().toEntity())
                Result.success(rec.id)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not report assistance."))
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot report assistance while offline."))
        }
    }

    override suspend fun respondToAssistanceConfirmation(
        recordId: String,
        status: ConfirmationStatus
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val action = if (status == ConfirmationStatus.DISPUTED) "DISPUTE" else "CONFIRM"
        try {
            val res = api.respondToAssistance(recordId, RespondAssistanceBody(action = action))
            val rec = res.body()?.record
            if (res.isSuccessful && rec != null) {
                recordDao.insertRecord(rec.toDomain().toEntity())
                Result.success(Unit)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not submit confirmation."))
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot confirm assistance while offline."))
        }
    }

    override suspend fun markAsIndependentlyDocumented(recordId: String): Result<Unit> =
        respondToAssistanceConfirmation(recordId, ConfirmationStatus.MUTUALLY_CONFIRMED)

    override fun getLeaderboard(
        scope: String,
        category: String,
        period: String,
        location: String?
    ): Flow<List<LeaderboardEntry>> = flow {
        val apiScope = when (scope.lowercase()) {
            "city" -> "CITY"
            "state" -> "STATE"
            else -> "NATIONAL"
        }
        val apiCategory = when {
            category.contains("Beneficiaries", ignoreCase = true) -> "BENEFICIARIES_HELPED"
            category.contains("Confirmed", ignoreCase = true) -> "CONFIRMED_ASSISTANCE"
            category.contains("Completed", ignoreCase = true) -> "COMPLETED_REQUESTS"
            else -> "COMMUNITY_CHAMPIONS"
        }
        val apiPeriod = when (period.lowercase()) {
            "today" -> "TODAY"
            "this week" -> "THIS_WEEK"
            "this month" -> "THIS_MONTH"
            else -> "ALL_TIME"
        }
        try {
            val res = api.getLeaderboard(
                scope = apiScope,
                category = apiCategory,
                period = apiPeriod,
                state = if (apiScope == "STATE") location else null,
                city = if (apiScope == "CITY") location else null
            )
            val items = res.body()?.items.orEmpty()
            emit(
                items.map { dto ->
                    LeaderboardEntry(
                        donorId = dto.userId,
                        displayName = dto.displayName,
                        geographicalScope = scope,
                        geographicalLocation = listOf(dto.city, dto.state).filter { it.isNotBlank() }.joinToString(", "),
                        rankingCategory = category,
                        rankingPeriod = period,
                        rank = dto.rank,
                        eligibleBeneficiaryCount = dto.beneficiariesHelped,
                        eligibleAssistanceCount = dto.mutuallyConfirmedCount,
                        eligibleAssistanceValue = 0.0,
                        isAnonymous = dto.isAnonymous,
                        beneficiariesHelped = dto.beneficiariesHelped,
                        completedCount = dto.completedRequestsCount,
                        mutuallyConfirmedCount = dto.mutuallyConfirmedCount,
                        championScore = dto.rankingScore,
                        state = dto.state,
                        city = dto.city
                    )
                }
            )
        } catch (_: Exception) {
            emit(emptyList())
        }
    }

    override fun getHallOfFame(): Flow<List<HallOfFameItem>> = flow {
        try {
            val res = api.getHallOfFame()
            val items = res.body()?.items.orEmpty()
            emit(
                items.mapIndexed { idx, dto ->
                    HallOfFameItem(
                        category = dto.categoryTitle,
                        donorId = "hof_$idx",
                        donorDisplayName = dto.displayName,
                        eligibleBeneficiariesHelped = dto.beneficiariesHelped,
                        eligibleAssistanceCount = dto.mutuallyConfirmedCount,
                        eligibleAssistanceValue = 0.0,
                        recognitionPeriod = dto.subtitle,
                        isAnonymous = dto.isAnonymous
                    )
                }
            )
        } catch (_: Exception) {
            emit(emptyList())
        }
    }

    suspend fun fetchMyAchievements(donorId: String): Result<List<DonorAchievement>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getMyAchievements()
            val body = res.body()
            if (res.isSuccessful && body != null) {
                val list = body.achievements.mapIndexed { index, dto ->
                    DonorAchievement(
                        id = dto.id,
                        donorId = donorId,
                        achievementType = dto.title,
                        rankingScope = "Community",
                        rankingPeriod = "All time",
                        rank = index + 1,
                        beneficiaryHouseholdsHelped = dto.beneficiariesHelped,
                        mutuallyConfirmedAssistanceCount = dto.confirmedCount,
                        mutuallyConfirmedAssistanceValue = 0.0
                    )
                }
                Result.success(list)
            } else {
                Result.success(emptyList())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

class RemoteNotificationRepository(
    private val api: ShyaamApiService,
    private val notificationDao: NotificationDao
) : NotificationRepository {

    override fun getNotificationsForUser(userId: String): Flow<List<NotificationItem>> =
        notificationDao.getNotificationsForUser(userId).map { list -> list.map { it.toDomain() } }

    override fun getUnreadCount(userId: String): Flow<Int> =
        notificationDao.getUnreadCount(userId)

    suspend fun refreshNotifications(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.getNotifications()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                notificationDao.clearNotifications()
                notificationDao.insertNotifications(items.map { it.toDomain().toEntity() })
                Result.success(Unit)
            } else {
                Result.failure(Exception("Could not load notifications."))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Offline: could not refresh notifications."))
        }
    }

    override suspend fun sendNotification(
        userId: String,
        title: String,
        message: String,
        type: String,
        relatedId: String?
    ) {
        // Server creates authoritative notifications on business events
    }

    override suspend fun markAsRead(id: String) {
        withContext(Dispatchers.IO) {
            runCatching { api.markNotificationRead(id) }
            notificationDao.markAsRead(id)
        }
    }

    override suspend fun markAllAsRead(userId: String) {
        withContext(Dispatchers.IO) {
            runCatching { api.markAllNotificationsRead() }
            notificationDao.markAllAsRead(userId)
        }
    }
}

class RemoteModerationRepository(
    private val api: ShyaamApiService,
    private val reportDao: UserReportDao,
    private val auditDao: AuditEventDao
) : ModerationRepository {

    override fun getAllReports(): Flow<List<UserReport>> =
        reportDao.getAllReports().map { list -> list.map { it.toDomain() } }

    override suspend fun submitReport(
        reporterId: String,
        reportedUserId: String,
        requestId: String?,
        category: ReportCategory,
        description: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val apiCategory = when (category) {
            ReportCategory.DUPLICATE_BILL -> "DUPLICATE_REQUEST"
            ReportCategory.ALTERED_DOCUMENT -> "FORGED_DOCUMENT"
            ReportCategory.HARASSMENT, ReportCategory.REPEATED_CONTACT -> "HARASSMENT"
            ReportCategory.MONEY_MULE_ATTEMPT -> "PAYMENT_SOLICITATION"
            ReportCategory.SUSPICIOUS_ACCOUNT, ReportCategory.IMPERSONATION -> "SUSPECTED_FRAUD"
            ReportCategory.OTHER -> "OTHER"
        }
        try {
            val res = api.submitReport(CreateReportBody(reportedUserId, requestId, apiCategory, description))
            if (res.isSuccessful) {
                Result.success(Unit)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not submit safety report."))
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot submit safety report while offline."))
        }
    }

    override suspend fun updateReportStatus(reportId: String, status: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.adminUpdateReportStatus(reportId, AdminReportStatusBody(status))
                if (res.isSuccessful) {
                    Result.success(Unit)
                } else {
                    Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to update report.")))
                }
            } catch (e: IOException) {
                Result.failure(Exception("Cannot update report while offline."))
            }
        }

    override fun getAllAuditEvents(): Flow<List<AuditEvent>> =
        auditDao.getAllAuditEvents().map { list -> list.map { it.toDomain() } }

    override suspend fun logAuditEvent(
        actorId: String,
        actorName: String,
        type: AuditEventType,
        targetId: String,
        description: String
    ) {
        // Server records authoritative append-only audit events
    }

    suspend fun fetchAdminOverview(): Result<AdminOverviewMetrics> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminOverview()
            val metrics = res.body()?.metrics
            if (res.isSuccessful && metrics != null) {
                Result.success(metrics.toDomain())
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Admin access required.")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminUsers(): Result<List<User>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminUsers()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                Result.success(items.map { it.toDomain() })
            } else {
                Result.failure(Exception("Failed to fetch users."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminRequests(): Result<List<AssistanceRequest>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminRequests()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                Result.success(items.map { it.toDomain() })
            } else {
                Result.failure(Exception("Failed to fetch moderation queue."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminReports(): Result<List<UserReport>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminReports()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                val mapped = items.map { dto ->
                    UserReport(
                        id = dto.id,
                        reporterId = dto.reporterName.ifBlank { dto.reporterId },
                        reportedUserId = dto.reportedName.ifBlank { dto.reportedUserId },
                        assistanceRequestId = dto.assistanceRequestId,
                        reportCategory = runCatching { ReportCategory.valueOf(dto.reportCategory) }
                            .getOrDefault(ReportCategory.OTHER),
                        description = dto.description,
                        status = dto.status,
                        createdAt = dto.createdAt
                    )
                }
                Result.success(mapped)
            } else {
                Result.failure(Exception("Failed to fetch safety reports."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminAuditLogs(): Result<List<AuditEvent>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminAuditLogs()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                Result.success(
                    items.map { dto ->
                        AuditEvent(
                            id = dto.id,
                            actorId = dto.actorId ?: "system",
                            actorName = dto.actorRole,
                            eventType = runCatching { AuditEventType.valueOf(dto.eventType) }
                                .getOrDefault(AuditEventType.REQUEST_CREATED),
                            targetId = dto.targetId,
                            timestamp = dto.createdAt,
                            description = "${dto.eventType} on ${dto.targetType} (${dto.targetId})"
                        )
                    }
                )
            } else {
                Result.failure(Exception("Failed to fetch audit logs."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateRemoteAdsConfig(patch: AdminAdsConfigPatchBody): Result<RemoteAdConfig> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.adminUpdateAdsConfig(patch)
                val cfg = res.body()?.config
                if (res.isSuccessful && cfg != null) {
                    Result.success(cfg.toDomain())
                } else {
                    Result.failure(Exception("Failed to update remote ad config."))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
