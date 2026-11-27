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

class DocumentAccessException(
    val httpCode: Int,
    val errorCode: String?,
    message: String
) : Exception(message)

data class DownloadedDocument(
    val bytes: ByteArray,
    val mimeType: String,
    val filename: String? = null
) {
    val isPdf: Boolean
        get() = mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DownloadedDocument) return false
        return mimeType == other.mimeType && filename == other.filename && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + (filename?.hashCode() ?: 0)
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

enum class AttachmentUploadStatus {
    PENDING,
    UPLOADING,
    UPLOADED,
    FAILED,
    AWAITING_BACKEND_PDF_SUPPORT,
    UPLOADS_DISABLED
}

data class AttachmentUploadOutcome(
    val localId: String,
    val filename: String,
    val mimeType: String,
    val status: AttachmentUploadStatus,
    val message: String? = null,
    val uploadedMeta: RequestImageMeta? = null
)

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
        updateUserStatusResult(userId, status)
    }

    suspend fun updateUserStatusResult(userId: String, status: AccountStatus): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val response = api.adminUpdateUserStatus(userId, AdminUserStatusBody(status.name))
                if (response.isSuccessful) {
                    userDao.getUserById(userId)?.let { existing ->
                        userDao.insertUser(existing.copy(accountStatus = status.name))
                    }
                    Result.success(Unit)
                } else {
                    Result.failure(
                        Exception(
                            NetworkClient.parseApiError(
                                response.errorBody()?.string(),
                                "Failed to update user status."
                            )
                        )
                    )
                }
            } catch (_: IOException) {
                Result.failure(Exception("Cannot update user status while offline."))
            } catch (e: Exception) {
                Result.failure(e)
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
            val prefsBody = request.contactPreferences?.let { prefs ->
                ContactPreferencesBody(
                    whatsappNumber = prefs.whatsappNumber,
                    alternativeEmail = prefs.alternativeEmail,
                    instagramProfile = prefs.instagramUrl,
                    facebookProfile = prefs.facebookUrl
                )
            }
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
                    publicVisibility = request.publicVisibility.name,
                    helperBillVisibility = request.helperBillVisibility,
                    contactPreferences = prefsBody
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
                        RequestImageMeta(
                            id = it.id,
                            filename = it.filename,
                            mimeType = it.mimeType,
                            sizeBytes = it.sizeBytes,
                            uploadedAt = it.uploadedAt,
                            attachmentKind = it.attachmentKind ?: if (it.mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true) ||
                                it.filename.endsWith(".pdf", ignoreCase = true)
                            ) "PDF" else "IMAGE",
                            pdfPageCount = it.pdfPageCount
                        )
                    }
                )
            } else {
                val parsed = NetworkClient.parseApiErrorDetailed(
                    response.errorBody()?.string(),
                    "Bill image upload failed."
                )
                Result.failure(DocumentAccessException(response.code(), parsed.code, parsed.message))
            }
        } catch (_: IOException) {
            Result.failure(Exception("Connection interrupted during image upload. Please retry."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Uploads one prepared attachment using the existing multipart contract (`POST /v1/requests/{id}/images`)
     * and returns an explicit, truthful per-file status without masking HTTP 503 or 400 rejections.
     */
    suspend fun uploadAttachmentIndividual(
        requestId: String,
        prepared: PreparedDocument
    ): AttachmentUploadOutcome = withContext(Dispatchers.IO) {
        try {
            val response = api.uploadRequestImages(requestId, listOf(prepared.toMultipartPart("images")))
            val uploaded = response.body()?.images?.firstOrNull()
                ?: response.body()?.document
            if (response.isSuccessful && uploaded != null) {
                val meta = RequestImageMeta(
                    id = uploaded.id,
                    filename = uploaded.filename,
                    mimeType = uploaded.mimeType,
                    sizeBytes = uploaded.sizeBytes,
                    uploadedAt = uploaded.uploadedAt,
                    attachmentKind = uploaded.attachmentKind ?: if (uploaded.mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true) ||
                        uploaded.filename.endsWith(".pdf", ignoreCase = true)
                    ) "PDF" else "IMAGE",
                    pdfPageCount = uploaded.pdfPageCount
                )
                AttachmentUploadOutcome(
                    localId = prepared.localId,
                    filename = prepared.filename,
                    mimeType = prepared.mimeType,
                    status = AttachmentUploadStatus.UPLOADED,
                    message = "Uploaded",
                    uploadedMeta = meta
                )
            } else {
                val parsed = NetworkClient.parseApiErrorDetailed(
                    response.errorBody()?.string(),
                    "Attachment upload failed (HTTP ${response.code()})."
                )
                val code = parsed.code.orEmpty()
                when {
                    response.code() == 503 ||
                        code == "UPLOADS_DISABLED" ||
                        code == "EPHEMERAL_STORAGE_BLOCKED" ||
                        code == "STORAGE_NOT_CONFIGURED" -> AttachmentUploadOutcome(
                        localId = prepared.localId,
                        filename = prepared.filename,
                        mimeType = prepared.mimeType,
                        status = AttachmentUploadStatus.UPLOADS_DISABLED,
                        message = parsed.message.ifBlank {
                            "Bill uploads are currently disabled on the server until persistent private storage is enabled."
                        }
                    )
                    else -> AttachmentUploadOutcome(
                        localId = prepared.localId,
                        filename = prepared.filename,
                        mimeType = prepared.mimeType,
                        status = AttachmentUploadStatus.FAILED,
                        message = parsed.message
                    )
                }
            }
        } catch (_: IOException) {
            AttachmentUploadOutcome(
                localId = prepared.localId,
                filename = prepared.filename,
                mimeType = prepared.mimeType,
                status = AttachmentUploadStatus.FAILED,
                message = "Connection interrupted while uploading ${prepared.filename}. Tap Retry to try again."
            )
        } catch (e: Exception) {
            AttachmentUploadOutcome(
                localId = prepared.localId,
                filename = prepared.filename,
                mimeType = prepared.mimeType,
                status = AttachmentUploadStatus.FAILED,
                message = e.message ?: "Failed to upload ${prepared.filename}."
            )
        }
    }

    suspend fun uploadDocument(requestId: String, preparedDocument: PreparedDocument): Result<String> =
        uploadImages(requestId, listOf(preparedDocument)).map { list ->
            list.firstOrNull()?.filename ?: preparedDocument.filename
        }

    suspend fun fetchRequestImages(requestId: String): Result<List<RequestImageMeta>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getRequestImages(requestId)
            val body = res.body()
            if (res.isSuccessful && body != null) {
                Result.success(
                    body.images.map {
                        RequestImageMeta(
                            id = it.id,
                            filename = it.filename,
                            mimeType = it.mimeType,
                            sizeBytes = it.sizeBytes,
                            uploadedAt = it.uploadedAt,
                            attachmentKind = it.attachmentKind ?: if (it.mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true) ||
                                it.filename.endsWith(".pdf", ignoreCase = true)
                            ) "PDF" else "IMAGE",
                            pdfPageCount = it.pdfPageCount
                        )
                    }
                )
            } else {
                val parsed = NetworkClient.parseApiErrorDetailed(
                    res.errorBody()?.string(),
                    "Could not load bill attachments."
                )
                Result.failure(DocumentAccessException(res.code(), parsed.code, parsed.message))
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot load bill attachments while offline. Check your connection and retry."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteRequestImage(requestId: String, imageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val res = api.deleteRequestImage(requestId, imageId)
            if (res.isSuccessful) {
                getRequestById(requestId)
                Result.success(Unit)
            } else {
                val parsed = NetworkClient.parseApiErrorDetailed(
                    res.errorBody()?.string(),
                    "Could not remove bill attachment."
                )
                Result.failure(DocumentAccessException(res.code(), parsed.code, parsed.message))
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot remove attachment while offline."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadPrivateDocument(
        requestId: String,
        imageId: String? = null,
        variant: String? = null
    ): Result<DownloadedDocument> = withContext(Dispatchers.IO) {
        try {
            val res = if (!imageId.isNullOrBlank()) {
                api.downloadRequestImage(requestId, imageId, variant)
            } else {
                api.downloadRequestDocument(requestId)
            }
            val bytes = res.body()?.bytes()
            if (res.isSuccessful && bytes != null && bytes.isNotEmpty()) {
                val headerMime = res.headers()["Content-Type"]?.substringBefore(';')?.trim()
                val detectedMime = DocumentUploadHelper.detectDocumentMime(bytes)
                val effectiveMime = detectedMime ?: headerMime ?: "application/octet-stream"
                val disposition = res.headers()["Content-Disposition"]
                val headerFilename = disposition
                    ?.let { Regex("""filename="?([^";]+)"?""").find(it)?.groupValues?.getOrNull(1) }
                Result.success(
                    DownloadedDocument(
                        bytes = bytes,
                        mimeType = effectiveMime,
                        filename = headerFilename
                    )
                )
            } else {
                val parsed = NetworkClient.parseApiErrorDetailed(
                    res.errorBody()?.string(),
                    "Could not load private bill document."
                )
                Result.failure(DocumentAccessException(res.code(), parsed.code, parsed.message))
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot load bill document while offline."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadPrivateImage(requestId: String, imageId: String): Result<ByteArray> =
        downloadPrivateDocument(requestId, imageId).map { it.bytes }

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

    suspend fun fetchOwnerModerationHistory(requestId: String): Result<List<ModerationDecisionRecord>> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.getRequestModerationHistory(requestId)
                val items = res.body()?.items
                if (res.isSuccessful && items != null) {
                    Result.success(items.map { it.toDomain() })
                } else {
                    Result.failure(
                        Exception(
                            NetworkClient.parseApiError(
                                res.errorBody()?.string(),
                                "Could not load moderation history."
                            )
                        )
                    )
                }
            } catch (_: IOException) {
                Result.failure(Exception("Cannot load moderation history while offline."))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchOwnRequestContactPreferences(requestId: String): Result<RequestContactPreferences?> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.getOwnRequestContactPreferences(requestId)
                if (res.isSuccessful) {
                    Result.success(res.body()?.contactPreferences?.toDomain())
                } else {
                    Result.failure(
                        Exception(
                            NetworkClient.parseApiError(
                                res.errorBody()?.string(),
                                "Could not load your private contact preferences."
                            )
                        )
                    )
                }
            } catch (_: IOException) {
                Result.failure(Exception("Cannot load contact preferences while offline."))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchBillVisibility(requestId: String): Result<BillVisibilityResponse> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.getBillVisibility(requestId)
                val body = res.body()
                if (res.isSuccessful && body != null) {
                    requestDao.updateHelperBillVisibility(requestId, body.helperBillVisibility)
                    Result.success(body)
                } else {
                    val parsed = NetworkClient.parseApiErrorDetailed(
                        res.errorBody()?.string(),
                        "Could not load bill visibility preference."
                    )
                    Result.failure(DocumentAccessException(res.code(), parsed.code, parsed.message))
                }
            } catch (_: IOException) {
                Result.failure(Exception("Cannot load bill visibility preference while offline."))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun updateBillVisibility(
        requestId: String,
        helperBillVisibility: Boolean
    ): Result<BillVisibilityResponse> = withContext(Dispatchers.IO) {
        try {
            val res = api.updateBillVisibility(requestId, UpdateBillVisibilityBody(helperBillVisibility))
            val body = res.body()
            if (res.isSuccessful && body != null) {
                requestDao.updateHelperBillVisibility(requestId, body.helperBillVisibility)
                Result.success(body)
            } else {
                val parsed = NetworkClient.parseApiErrorDetailed(
                    res.errorBody()?.string(),
                    "Could not update helper bill visibility."
                )
                Result.failure(DocumentAccessException(res.code(), parsed.code, parsed.message))
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot update bill visibility while offline."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateRequest(request: AssistanceRequest): Result<Unit> =
        updateRequestFields(
            requestId = request.id,
            institutionName = request.institutionName,
            outstandingAmount = request.outstandingAmount,
            updatedDueDate = request.dueDate,
            description = request.description,
            city = request.city,
            state = request.state,
            publicVisibility = request.publicVisibility,
            helperBillVisibility = request.helperBillVisibility,
            contactPreferences = request.contactPreferences
        )

    /**
     * Patches editable request fields. `updatedDueDate` MUST remain null when the user has not
     * explicitly changed the due date so the exact backend timestamp is preserved without truncation.
     */
    suspend fun updateRequestFields(
        requestId: String,
        institutionName: String? = null,
        outstandingAmount: Double? = null,
        updatedDueDate: Long? = null,
        description: String? = null,
        city: String? = null,
        state: String? = null,
        publicVisibility: PublicVisibility? = null,
        helperBillVisibility: Boolean? = null,
        contactPreferences: RequestContactPreferences? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val prefsBody = contactPreferences?.let { prefs ->
                ContactPreferencesBody(
                    whatsappNumber = prefs.whatsappNumber,
                    alternativeEmail = prefs.alternativeEmail,
                    instagramProfile = prefs.instagramUrl,
                    facebookProfile = prefs.facebookUrl
                )
            }
            val res = api.updateRequest(
                requestId,
                UpdateRequestBody(
                    institutionName = institutionName,
                    outstandingAmount = outstandingAmount,
                    dueDate = updatedDueDate,
                    description = description,
                    city = city,
                    state = state,
                    publicVisibility = publicVisibility?.name,
                    helperBillVisibility = helperBillVisibility,
                    contactPreferences = prefsBody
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
        } catch (_: IOException) {
            Result.failure(Exception("Cannot update request while offline."))
        } catch (e: Exception) {
            Result.failure(e)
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
            VerificationStatus.VERIFIED, VerificationStatus.DOCUMENT_MATCHED ->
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
                    consentDao.upsertAuthoritativeConsent(it)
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

    /**
     * Step 1 of two-step consent: Accept a helper's offer WITHOUT automatically sharing contact details.
     */
    suspend fun acceptOfferOnly(contactRequestId: String): Result<ContactRequest> = withContext(Dispatchers.IO) {
        try {
            val res = api.acceptContactRequest(contactRequestId, AcceptContactBody())
            val dto = res.body()?.contactRequest
            if (res.isSuccessful && dto != null) {
                val domain = dto.toDomain()
                contactDao.insertContactRequest(domain.toEntity())
                Result.success(domain)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not accept offer."))
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot accept offer while offline."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Step 2 of two-step consent: Explicitly select which configured contact methods to share with one helper.
     */
    suspend fun grantContactConsent(
        contactRequestId: String,
        channels: List<CommunicationChannel>
    ): Result<ContactRequest> = withContext(Dispatchers.IO) {
        val mappedChannels = channels.mapNotNull { ch ->
            when (ch) {
                CommunicationChannel.WHATSAPP -> "WHATSAPP"
                CommunicationChannel.EMAIL -> "EMAIL"
                CommunicationChannel.INSTAGRAM -> "INSTAGRAM"
                CommunicationChannel.FACEBOOK -> "FACEBOOK"
                CommunicationChannel.PHONE_CALL, CommunicationChannel.OTHER -> null
            }
        }.distinct()
        if (mappedChannels.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Select at least one contact method to share."))
        }
        try {
            val res = api.grantContactConsent(contactRequestId, GrantConsentBody(selectedChannels = mappedChannels))
            val dto = res.body()?.contactRequest
            if (res.isSuccessful && dto != null) {
                val domain = dto.toDomain()
                contactDao.insertContactRequest(domain.toEntity())
                dto.consent?.let { consentDao.upsertAuthoritativeConsent(it.toDomain().toEntity()) }
                Result.success(domain)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not share selected contact methods."))
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot share contact details while offline."))
        } catch (e: Exception) {
            Result.failure(e)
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
                CommunicationChannel.INSTAGRAM -> "INSTAGRAM"
                CommunicationChannel.FACEBOOK -> "FACEBOOK"
                CommunicationChannel.OTHER -> "INSTITUTION_DETAILS"
            }
        }
        try {
            val res = api.acceptContactRequest(requestId, AcceptContactBody(mappedChannels, sharedContactInfo))
            val dto = res.body()?.contactRequest
            if (res.isSuccessful && dto != null) {
                contactDao.insertContactRequest(dto.toDomain().toEntity())
                dto.consent?.let { consentDao.upsertAuthoritativeConsent(it.toDomain().toEntity()) }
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
                dto.consent?.let { consentDao.upsertAuthoritativeConsent(it.toDomain().toEntity()) }
                Result.success(Unit)
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not revoke consent.")))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot revoke consent while offline."))
        }
    }

    /**
     * Strictly queries GET /v1/contacts/{id}/shared-contact (6-point server-side authorization).
     * Never exposes details when consent is revoked or offer/request is ineligible.
     * Immediately scrubs cached Room contact details if the server reports consent is no longer GRANTED.
     */
    suspend fun fetchAuthorizedSharedContact(contactRequestId: String): Result<SharedContactMethods?> =
        withContext(Dispatchers.IO) {
            try {
                val res = api.getAuthorizedSharedContact(contactRequestId)
                val body = res.body()
                if (res.isSuccessful && body != null) {
                    val active = body.consentStatus.equals("GRANTED", ignoreCase = true)
                    val shared = if (active) body.sharedContacts?.toDomain() else null
                    val existing = consentDao.getConsentByContactRequestId(contactRequestId)
                    val normalizedStatus = when {
                        active -> ConsentStatus.GRANTED.name
                        body.consentStatus.equals("REVOKED", ignoreCase = true) -> ConsentStatus.REVOKED.name
                        body.consentStatus.equals("EXPIRED", ignoreCase = true) -> ConsentStatus.EXPIRED.name
                        else -> ConsentStatus.REVOKED.name
                    }
                    val updatedEntity = if (existing != null) {
                        existing.copy(
                            consentStatus = normalizedStatus,
                            selectedChannelsCsv = if (active) body.selectedChannels.joinToString(",") else "",
                            sharedContactDetail = if (active) body.legacySharedContactDetail.orEmpty() else "",
                            revokedAt = if (normalizedStatus == ConsentStatus.REVOKED.name) {
                                existing.revokedAt ?: System.currentTimeMillis()
                            } else {
                                existing.revokedAt
                            },
                            sharedWhatsappNumber = shared?.whatsappNumber,
                            sharedWhatsappUrl = shared?.whatsappUrl,
                            sharedEmail = shared?.alternativeEmail,
                            sharedInstagramUrl = shared?.instagramUrl,
                            sharedFacebookUrl = shared?.facebookUrl
                        )
                    } else {
                        com.example.data.local.entities.ContactConsentEntity(
                            id = "consent-$contactRequestId",
                            contactRequestId = body.contactRequestId.ifBlank { contactRequestId },
                            beneficiaryId = "",
                            selectedChannelsCsv = if (active) body.selectedChannels.joinToString(",") else "",
                            sharedContactDetail = if (active) body.legacySharedContactDetail.orEmpty() else "",
                            consentStatus = normalizedStatus,
                            grantedAt = body.grantedAt,
                            revokedAt = if (normalizedStatus == ConsentStatus.REVOKED.name) System.currentTimeMillis() else null,
                            assistanceRequestId = body.assistanceRequestId,
                            helperId = "",
                            sharedWhatsappNumber = shared?.whatsappNumber,
                            sharedWhatsappUrl = shared?.whatsappUrl,
                            sharedEmail = shared?.alternativeEmail,
                            sharedInstagramUrl = shared?.instagramUrl,
                            sharedFacebookUrl = shared?.facebookUrl
                        )
                    }
                    consentDao.upsertAuthoritativeConsent(updatedEntity)
                    Result.success(shared)
                } else {
                    val parsed = NetworkClient.parseApiErrorDetailed(
                        res.errorBody()?.string(),
                        "Contact details are not currently available for this offer."
                    )
                    // If server denies access (403/404/410), scrub any cached contact details so stale data is never shown.
                    if (res.code() in setOf(403, 404, 410)) {
                        val existing = consentDao.getConsentByContactRequestId(contactRequestId)
                        val indicatesRevoked = parsed.code?.contains("REVOK", ignoreCase = true) == true ||
                            parsed.message.contains("revok", ignoreCase = true)
                        val indicatesExpired = parsed.code?.contains("EXPIR", ignoreCase = true) == true ||
                            parsed.message.contains("expir", ignoreCase = true) ||
                            parsed.code?.contains("CLOSED", ignoreCase = true) == true
                        val scrubbedStatus = when {
                            indicatesRevoked -> ConsentStatus.REVOKED.name
                            indicatesExpired -> ConsentStatus.EXPIRED.name
                            else -> ConsentStatus.REVOKED.name
                        }
                        if (existing != null) {
                            consentDao.upsertAuthoritativeConsent(
                                existing.copy(
                                    consentStatus = scrubbedStatus,
                                    selectedChannelsCsv = "",
                                    sharedContactDetail = "",
                                    revokedAt = if (scrubbedStatus == ConsentStatus.REVOKED.name) {
                                        existing.revokedAt ?: System.currentTimeMillis()
                                    } else {
                                        existing.revokedAt
                                    },
                                    sharedWhatsappNumber = null,
                                    sharedWhatsappUrl = null,
                                    sharedEmail = null,
                                    sharedInstagramUrl = null,
                                    sharedFacebookUrl = null
                                )
                            )
                        } else if (indicatesRevoked || indicatesExpired) {
                            consentDao.upsertAuthoritativeConsent(
                                com.example.data.local.entities.ContactConsentEntity(
                                    id = "consent-$contactRequestId",
                                    contactRequestId = contactRequestId,
                                    beneficiaryId = "",
                                    selectedChannelsCsv = "",
                                    sharedContactDetail = "",
                                    consentStatus = scrubbedStatus,
                                    grantedAt = System.currentTimeMillis(),
                                    revokedAt = if (scrubbedStatus == ConsentStatus.REVOKED.name) System.currentTimeMillis() else null
                                )
                            )
                        }
                    }
                    Result.failure(Exception(parsed.message))
                }
            } catch (_: IOException) {
                Result.failure(Exception("Cannot verify contact access while offline."))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun getConsentForRequest(contactRequestId: String): ContactConsent? {
        return try {
            val res = api.getConsentForContact(contactRequestId)
            val consent = res.body()?.contactRequest?.consent?.toDomain()
            if (res.isSuccessful && consent != null) {
                consentDao.upsertAuthoritativeConsent(consent.toEntity())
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

    suspend fun fetchServerUnreadCount(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val res = api.getUnreadCount()
            val count = res.body()?.unreadCount
            if (res.isSuccessful && count != null) {
                Result.success(count)
            } else {
                Result.failure(Exception("Could not fetch unread notification count."))
            }
        } catch (e: IOException) {
            Result.failure(e)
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
    ): Result<Unit> = submitReportWithReceipt(
        reporterId = reporterId,
        reportedUserId = reportedUserId,
        requestId = requestId,
        category = category,
        description = description
    ).map { Unit }

    suspend fun submitReportWithReceipt(
        reporterId: String,
        reportedUserId: String,
        requestId: String?,
        category: ReportCategory,
        description: String
    ): Result<CreatedReportReceipt> = withContext(Dispatchers.IO) {
        val apiCategory = category.toApiCategory()
        try {
            val res = api.submitReport(CreateReportBody(reportedUserId, requestId, apiCategory, description))
            val created = res.body()?.report
            if (res.isSuccessful && created != null) {
                val receipt = created.toDomain()
                reportDao.insertReport(
                    UserReport(
                        id = receipt.id,
                        reporterId = reporterId,
                        reportedUserId = reportedUserId,
                        assistanceRequestId = requestId,
                        reportCategory = category,
                        description = description,
                        status = receipt.status,
                        createdAt = receipt.createdAt
                    ).toEntity()
                )
                Result.success(receipt)
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Could not submit safety report."))
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot submit safety report while offline."))
        } catch (e: Exception) {
            Result.failure(e)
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
            } catch (_: IOException) {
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
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to fetch users.")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminRequests(
        moderationStatus: ModerationStatus? = null
    ): Result<List<AssistanceRequest>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminRequests(moderationStatus = moderationStatus?.name)
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                Result.success(items.map { it.toDomain() })
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to fetch moderation queue.")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRequestModerationHistory(
        requestId: String
    ): Result<List<ModerationDecisionRecord>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminRequestModerationHistory(requestId)
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                Result.success(items.map { it.toDomain() })
            } else {
                Result.failure(
                    Exception(
                        NetworkClient.parseApiError(
                            res.errorBody()?.string(),
                            "Failed to fetch moderation history."
                        )
                    )
                )
            }
        } catch (_: IOException) {
            Result.failure(Exception("Cannot fetch moderation history while offline."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminReports(): Result<List<UserReport>> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminReports()
            val items = res.body()?.items
            if (res.isSuccessful && items != null) {
                Result.success(items.map { it.toDomain() })
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to fetch safety reports.")))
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
                Result.success(items.map { it.toDomain() })
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to fetch audit logs.")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAdminAdsConfig(): Result<RemoteAdConfig> = withContext(Dispatchers.IO) {
        try {
            val res = api.getAdminAdsConfig()
            val cfg = res.body()?.config
            if (res.isSuccessful && cfg != null) {
                Result.success(cfg.toDomain())
            } else {
                Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to load remote ad configuration.")))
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
                    Result.failure(Exception(NetworkClient.parseApiError(res.errorBody()?.string(), "Failed to update remote ad config.")))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
