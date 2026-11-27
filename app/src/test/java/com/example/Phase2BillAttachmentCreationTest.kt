package com.example

import com.example.data.local.dao.AssistanceRequestDao
import com.example.data.local.entities.AssistanceRequestEntity
import com.example.data.remote.DocumentUploadHelper
import com.example.data.remote.NetworkClient
import com.example.data.remote.PreparedDocument
import com.example.data.repository.AttachmentUploadStatus
import com.example.data.repository.DocumentAccessException
import com.example.data.repository.RemoteAssistanceRepository
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.ModerationStatus
import com.example.domain.model.RequestImageMeta
import com.example.domain.model.RequestLifecyclePolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class Phase2BillAttachmentCreationTest {

    private fun sampleJpegBytes(size: Int = 64): ByteArray = ByteArray(size).apply {
        this[0] = 0xff.toByte()
        this[1] = 0xd8.toByte()
        this[2] = 0xff.toByte()
        this[3] = 0xe0.toByte()
    }

    private fun samplePngBytes(size: Int = 64): ByteArray = ByteArray(size).apply {
        val header = byteArrayOf(
            0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
            0x00, 0x00, 0x00, 0x0d, 'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte()
        )
        header.copyInto(this)
    }

    private fun sampleWebpBytes(size: Int = 64): ByteArray = ByteArray(size).apply {
        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(this, 0)
        "WEBP".toByteArray(Charsets.US_ASCII).copyInto(this, 8)
        "VP8 ".toByteArray(Charsets.US_ASCII).copyInto(this, 12)
    }

    private fun samplePdfBytes(version: String = "1.7", extraSize: Int = 32): ByteArray {
        val header = "%PDF-$version\n1 0 obj\n<<>>\nendobj\n%%EOF\n".toByteArray(Charsets.US_ASCII)
        return header + ByteArray(extraSize)
    }

    private fun sampleRequest(
        id: String = "req-001",
        beneficiaryId: String = "owner-1",
        moderationStatus: ModerationStatus = ModerationStatus.APPROVED,
        assistanceStatus: AssistanceStatus = AssistanceStatus.AVAILABLE
    ): AssistanceRequest = AssistanceRequest(
        id = id,
        beneficiaryId = beneficiaryId,
        beneficiaryDisplayName = "Asha",
        category = AssistanceCategory.ELECTRICITY,
        institutionName = "State Electricity Board",
        billReference = "ACC-998877",
        billAmount = 4200.0,
        outstandingAmount = 4200.0,
        dueDate = System.currentTimeMillis() + 5 * 86_400_000L,
        description = "Household electricity bill overdue for this month.",
        city = "Jaipur",
        state = "Rajasthan",
        moderationStatus = moderationStatus,
        assistanceStatus = assistanceStatus
    )

    @Test
    fun validateImageBytes_preservesStrictImageOnlyCompatibilityAndRejectsPdf() {
        val pdfBytes = samplePdfBytes()
        assertNull(DocumentUploadHelper.detectImageMime(pdfBytes))
        assertTrue(DocumentUploadHelper.validateImageBytes(pdfBytes, "application/pdf", "bill.pdf").isFailure)
        assertTrue(DocumentUploadHelper.validateImageBytes(pdfBytes, "image/jpeg", "disguised.jpg").isFailure)

        assertTrue(DocumentUploadHelper.validateImageBytes(sampleJpegBytes(), "image/jpeg", "bill.jpg").isSuccess)
        assertTrue(DocumentUploadHelper.validateImageBytes(samplePngBytes(), "image/png", "bill.png").isSuccess)
        assertTrue(DocumentUploadHelper.validateImageBytes(sampleWebpBytes(), "image/webp", "bill.webp").isSuccess)
    }

    @Test
    fun detectDocumentMimeAndValidateDocumentBytes_acceptsJpegPngWebpAndPdfByMagicBytes() {
        assertEquals("image/jpeg", DocumentUploadHelper.detectDocumentMime(sampleJpegBytes()))
        assertEquals("image/png", DocumentUploadHelper.detectDocumentMime(samplePngBytes()))
        assertEquals("image/webp", DocumentUploadHelper.detectDocumentMime(sampleWebpBytes()))
        assertEquals("application/pdf", DocumentUploadHelper.detectDocumentMime(samplePdfBytes("1.4")))
        assertEquals("application/pdf", DocumentUploadHelper.detectDocumentMime(samplePdfBytes("2.0")))

        val validatedPdf = DocumentUploadHelper.validateDocumentBytes(
            rawBytes = samplePdfBytes(),
            declaredMime = "application/pdf",
            originalFilename = "hospital_invoice.pdf",
            pdfPageCount = 3
        )
        assertTrue(validatedPdf.isSuccess)
        val doc = validatedPdf.getOrThrow()
        assertEquals("application/pdf", doc.mimeType)
        assertEquals("hospital_invoice.pdf", doc.filename)
        assertEquals(3, doc.pageCount)
        assertTrue(doc.isPdf)
        assertFalse(doc.isImage)
    }

    @Test
    fun validateDocumentBytes_rejectsSpoofedFilesVideosEmptyAndOversizedOver5Mb() {
        // Spoofed PDF extension with plain text bytes
        val spoofedPdf = "This is not a real PDF document".toByteArray(Charsets.UTF_8)
        assertNull(DocumentUploadHelper.detectDocumentMime(spoofedPdf))
        assertTrue(DocumentUploadHelper.validateDocumentBytes(spoofedPdf, "application/pdf", "fake.pdf").isFailure)

        // Empty file
        assertTrue(DocumentUploadHelper.validateDocumentBytes(ByteArray(0), "image/jpeg", "empty.jpg").isFailure)

        // Video declared MIME
        assertTrue(DocumentUploadHelper.validateDocumentBytes(sampleJpegBytes(), "video/mp4", "clip.mp4").isFailure)

        // Oversized (> 5 MB) image and PDF
        val over5MbImage = sampleJpegBytes(DocumentUploadHelper.MAX_UPLOAD_BYTES + 1)
        assertTrue(DocumentUploadHelper.validateDocumentBytes(over5MbImage, "image/jpeg", "huge.jpg").isFailure)

        val over5MbPdf = samplePdfBytes(extraSize = DocumentUploadHelper.MAX_UPLOAD_BYTES)
        assertTrue(DocumentUploadHelper.validateDocumentBytes(over5MbPdf, "application/pdf", "huge.pdf", 2).isFailure)

        // Exact 5 MB boundary accepted
        val exact5MbImage = sampleJpegBytes(DocumentUploadHelper.MAX_UPLOAD_BYTES)
        assertTrue(DocumentUploadHelper.validateDocumentBytes(exact5MbImage, "image/jpeg", "exact5mb.jpg").isSuccess)
    }

    @Test
    fun validatePdfPageCount_enforcesBetween1And10Pages() {
        assertTrue(DocumentUploadHelper.validatePdfPageCount(0).isFailure)
        assertTrue(DocumentUploadHelper.validatePdfPageCount(-2).isFailure)
        assertTrue(DocumentUploadHelper.validatePdfPageCount(1).isSuccess)
        assertTrue(DocumentUploadHelper.validatePdfPageCount(10).isSuccess)
        assertTrue(DocumentUploadHelper.validatePdfPageCount(11).isFailure)

        // validateDocumentBytes rejects >10 page PDF
        assertTrue(
            DocumentUploadHelper.validateDocumentBytes(
                rawBytes = samplePdfBytes(),
                declaredMime = "application/pdf",
                originalFilename = "long.pdf",
                pdfPageCount = 12
            ).isFailure
        )
    }

    @Test
    fun validateAttachmentQuotas_enforcesMax4TotalMax3ImagesMax1Pdf() {
        val img1 = PreparedDocument("a.jpg", "image/jpeg", sampleJpegBytes())
        val img2 = PreparedDocument("b.png", "image/png", samplePngBytes())
        val img3 = PreparedDocument("c.webp", "image/webp", sampleWebpBytes())
        val img4 = PreparedDocument("d.jpg", "image/jpeg", sampleJpegBytes())
        val pdf1 = PreparedDocument("bill.pdf", "application/pdf", samplePdfBytes(), pageCount = 2)
        val pdf2 = PreparedDocument("bill2.pdf", "application/pdf", samplePdfBytes(), pageCount = 1)

        // Up to 3 images allowed
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(listOf(img1, img2), img3).isSuccess)
        // 4th image rejected even when total < 4
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(listOf(img1, img2, img3), img4).isFailure)
        // 1 PDF alongside 3 images allowed (reaches total = 4)
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(listOf(img1, img2, img3), pdf1).isSuccess)
        // 2nd PDF rejected even when total < 4
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(listOf(img1, pdf1), pdf2).isFailure)
        // 5th attachment rejected when 3 images + 1 PDF already exist
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(listOf(img1, img2, img3, pdf1), img4).isFailure)

        // Combined local + remote quota enforcement
        val remoteMeta = listOf(
            RequestImageMeta("r1", "r1.jpg", "image/jpeg", 1024, 1L),
            RequestImageMeta("r2", "r2.png", "image/png", 1024, 2L),
            RequestImageMeta("r3", "r3.webp", "image/webp", 1024, 3L)
        )
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(emptyList(), img1, existingRemote = remoteMeta).isFailure)
        assertTrue(DocumentUploadHelper.validateAttachmentQuotas(emptyList(), pdf1, existingRemote = remoteMeta).isSuccess)
    }

    @Test
    fun requestLifecyclePolicy_enforcesTerminalStatesAndApprovedOnlyHelperVisibility() {
        val approvedActive = sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.AVAILABLE)
        val pending = sampleRequest(moderationStatus = ModerationStatus.PENDING_REVIEW, assistanceStatus = AssistanceStatus.UNDER_REVIEW)
        val needsChanges = sampleRequest(moderationStatus = ModerationStatus.NEEDS_CHANGES, assistanceStatus = AssistanceStatus.UNDER_REVIEW)
        val rejected = sampleRequest(moderationStatus = ModerationStatus.REJECTED, assistanceStatus = AssistanceStatus.REJECTED)
        val withdrawn = sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.WITHDRAWN)
        val expired = sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.EXPIRED)

        assertFalse(RequestLifecyclePolicy.isTerminal(approvedActive))
        assertFalse(RequestLifecyclePolicy.isTerminal(pending))
        assertFalse(RequestLifecyclePolicy.isTerminal(needsChanges))
        assertTrue(RequestLifecyclePolicy.isTerminal(rejected))
        assertTrue(RequestLifecyclePolicy.isTerminal(withdrawn))
        assertTrue(RequestLifecyclePolicy.isTerminal(expired))

        // Helper document visibility: ONLY approved + active
        assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(approvedActive, viewerId = "helper-1", viewerIsAdmin = false))
        assertFalse(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(pending, viewerId = "helper-1", viewerIsAdmin = false))
        assertFalse(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(needsChanges, viewerId = "helper-1", viewerIsAdmin = false))
        assertFalse(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(rejected, viewerId = "helper-1", viewerIsAdmin = false))
        assertFalse(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(withdrawn, viewerId = "helper-1", viewerIsAdmin = false))
        assertFalse(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(expired, viewerId = "helper-1", viewerIsAdmin = false))

        // Owner and admin retain authorized access across states
        assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(pending, viewerId = "owner-1", viewerIsAdmin = false))
        assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(rejected, viewerId = "owner-1", viewerIsAdmin = false))
        assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(rejected, viewerId = "admin-1", viewerIsAdmin = true))

        // Terminal requests disallow owner edits and helper offers
        assertTrue(RequestLifecyclePolicy.canOwnerEditRequest(needsChanges, "owner-1"))
        assertFalse(RequestLifecyclePolicy.canOwnerEditRequest(withdrawn, "owner-1"))
        assertFalse(RequestLifecyclePolicy.canOwnerEditRequest(expired, "owner-1"))
        assertTrue(RequestLifecyclePolicy.canHelperOfferHelp(approvedActive, "helper-1"))
        assertFalse(RequestLifecyclePolicy.canHelperOfferHelp(expired, "helper-1"))
        assertFalse(RequestLifecyclePolicy.canHelperOfferHelp(pending, "helper-1"))
    }

    @Test
    fun repositoryUploadAndRetry_handlesSuccess_503Disabled_400PdfUnsupported_andRetryWithoutDuplicateRequest() = runBlocking {
        val createCalls = AtomicInteger(0)
        val uploadCalls = AtomicInteger(0)

        val api = createMockApi { req ->
            val path = req.url.encodedPath
            when {
                req.method == "POST" && path == "/v1/requests" -> {
                    createCalls.incrementAndGet()
                    jsonResponse(
                        req,
                        201,
                        """{"request":{"id":"req-created-123","beneficiaryId":"owner-1","beneficiaryPublicLabel":"Asha","category":"ELECTRICITY","institutionName":"State Electricity Board","billReference":"ACC-998877","billAmount":4200,"outstandingAmount":4200,"amountConfirmedSoFar":0,"dueDate":1800000000000,"description":"Household electricity bill overdue for this month.","city":"Jaipur","state":"Rajasthan","hasDocument":false,"imageCount":0,"images":[],"publicVisibility":"FIRST_NAME_ONLY","moderationStatus":"PENDING_REVIEW","verificationStatus":"SUBMITTED","assistanceStatus":"UNDER_REVIEW","urgencyTier":"NORMAL","urgencyScore":10,"createdAt":1700000000000,"updatedAt":1700000000000}}"""
                    )
                }
                req.method == "POST" && path == "/v1/requests/req-created-123/images" -> {
                    val attempt = uploadCalls.incrementAndGet()
                    when (attempt) {
                        1 -> jsonResponse(
                            req,
                            503,
                            """{"error":{"code":"UPLOADS_DISABLED","message":"Bill document uploads are currently disabled until approved persistent private storage is configured."}}"""
                        )
                        2 -> jsonResponse(
                            req,
                            400,
                            """{"error":{"code":"MALFORMED_PDF","message":"The uploaded PDF appears malformed or exceeds page limits."}}"""
                        )
                        else -> jsonResponse(
                            req,
                            201,
                            """{"images":[{"id":"doc-1","filename":"bill_statement.pdf","mimeType":"application/pdf","sizeBytes":64,"attachmentKind":"PDF","pdfPageCount":2,"uploadedAt":1700000001000}]}"""
                        )
                    }
                }
                else -> jsonResponse(req, 404, """{"error":{"code":"NOT_FOUND","message":"Not found"}}""")
            }
        }

        val repo = RemoteAssistanceRepository(api, FakeAssistanceRequestDao())

        // Step 1: Create request once
        val createdId = repo.createRequestWithIdempotency(sampleRequest(), "idem-key-0001").getOrThrow()
        assertEquals("req-created-123", createdId)
        assertEquals(1, createCalls.get())

        val imageDoc = PreparedDocument("bill_photo.jpg", "image/jpeg", sampleJpegBytes())
        val pdfDoc = PreparedDocument("bill_statement.pdf", "application/pdf", samplePdfBytes(), pageCount = 2)

        // Step 2: 503 UPLOADS_DISABLED handled truthfully (NOT marked UPLOADED)
        val disabledOutcome = repo.uploadAttachmentIndividual(createdId, imageDoc)
        assertEquals(AttachmentUploadStatus.UPLOADS_DISABLED, disabledOutcome.status)
        assertNull(disabledOutcome.uploadedMeta)

        // Step 3: 400 validation rejection for PDF surfaces cleanly as FAILED without obsolete Phase 3 notice
        val pdfFailOutcome = repo.uploadAttachmentIndividual(createdId, pdfDoc)
        assertEquals(AttachmentUploadStatus.FAILED, pdfFailOutcome.status)
        assertNull(pdfFailOutcome.uploadedMeta)
        assertFalse(pdfFailOutcome.message.orEmpty().contains("Phase 3"))

        // Step 4: Retry PDF upload using preserved request ID without recreating request
        val retryOutcome = repo.uploadAttachmentIndividual(createdId, pdfDoc)
        assertEquals(AttachmentUploadStatus.UPLOADED, retryOutcome.status)
        assertNotNull(retryOutcome.uploadedMeta)
        assertEquals("doc-1", retryOutcome.uploadedMeta?.id)
        assertEquals("PDF", retryOutcome.uploadedMeta?.attachmentKind)
        assertEquals(2, retryOutcome.uploadedMeta?.pdfPageCount)
        assertEquals(1, createCalls.get())
    }

    @Test
    fun repositoryFetchDeleteAndDownload_preserves403UnauthorizedAndDetectsMime() = runBlocking {
        val pngPayload = samplePngBytes()
        val api = createMockApi { req ->
            val path = req.url.encodedPath
            when {
                req.method == "GET" && path == "/v1/requests/req-unauth/images" ->
                    jsonResponse(req, 403, """{"error":{"code":"DOCUMENT_ACCESS_DENIED","message":"Original bill images are strictly private."}}""")
                req.method == "GET" && path == "/v1/requests/req-ok/images" ->
                    jsonResponse(req, 200, """{"images":[{"id":"img-9","filename":"bill.png","mimeType":"image/png","sizeBytes":64,"uploadedAt":1700000000000}]}""")
                req.method == "GET" && path == "/v1/requests/req-ok/images/img-9" ->
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/octet-stream")
                        .header("Content-Disposition", "inline; filename=\"bill.png\"")
                        .body(pngPayload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                req.method == "DELETE" && path == "/v1/requests/req-ok/images/img-9" ->
                    jsonResponse(req, 200, """{"success":true}""")
                else -> jsonResponse(req, 404, """{"error":{"code":"NOT_FOUND","message":"Not found"}}""")
            }
        }

        val repo = RemoteAssistanceRepository(api, FakeAssistanceRequestDao())

        // Unauthorized fetch surfaces typed DocumentAccessException(403)
        val unauthResult = repo.fetchRequestImages("req-unauth")
        assertTrue(unauthResult.isFailure)
        val accessErr = unauthResult.exceptionOrNull() as? DocumentAccessException
        assertNotNull(accessErr)
        assertEquals(403, accessErr?.httpCode)
        assertEquals("DOCUMENT_ACCESS_DENIED", accessErr?.errorCode)

        // Authorized fetch returns metadata
        val listResult = repo.fetchRequestImages("req-ok")
        assertTrue(listResult.isSuccess)
        assertEquals(1, listResult.getOrThrow().size)
        assertEquals("bill.png", listResult.getOrThrow().first().filename)

        // Download resolves magic-byte MIME even if Content-Type was octet-stream
        val downloaded = repo.downloadPrivateDocument("req-ok", "img-9").getOrThrow()
        assertEquals("image/png", downloaded.mimeType)
        assertEquals("bill.png", downloaded.filename)
        assertFalse(downloaded.isPdf)

        // Delete succeeds via existing DELETE contract
        assertTrue(repo.deleteRequestImage("req-ok", "img-9").isSuccess)
    }

    private fun createMockApi(handler: (okhttp3.Request) -> Response) =
        NetworkClient.createUnauthenticatedApiService(
            baseUrl = "https://mock.shyaam.test/",
            client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain -> handler(chain.request()) })
                .build()
        )

    private fun jsonResponse(req: okhttp3.Request, code: Int, json: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Mock")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()

    private class FakeAssistanceRequestDao : AssistanceRequestDao {
        private val store = MutableStateFlow<Map<String, AssistanceRequestEntity>>(emptyMap())

        override fun getAllRequests(): Flow<List<AssistanceRequestEntity>> =
            store.map { it.values.toList() }

        override suspend fun getRequestById(requestId: String): AssistanceRequestEntity? =
            store.value[requestId]

        override fun observeRequestById(requestId: String): Flow<AssistanceRequestEntity?> =
            store.map { it[requestId] }

        override fun getRequestsByBeneficiary(beneficiaryId: String): Flow<List<AssistanceRequestEntity>> =
            store.map { it.values.filter { r -> r.beneficiaryId == beneficiaryId } }

        override suspend fun insertRequest(request: AssistanceRequestEntity) {
            store.value = store.value + (request.id to request)
        }

        override suspend fun insertRequests(requests: List<AssistanceRequestEntity>) {
            store.value = store.value + requests.associateBy { it.id }
        }

        override suspend fun updateRequest(request: AssistanceRequestEntity) {
            store.value = store.value + (request.id to request)
        }

        override suspend fun updateRequestStatus(requestId: String, status: String, updatedAt: Long) {
            store.value[requestId]?.let { existing ->
                store.value = store.value + (requestId to existing.copy(assistanceStatus = status, updatedAt = updatedAt))
            }
        }

        override suspend fun updateVerificationStatus(requestId: String, vStatus: String, updatedAt: Long) {
            store.value[requestId]?.let { existing ->
                store.value = store.value + (requestId to existing.copy(verificationStatus = vStatus, updatedAt = updatedAt))
            }
        }

        override suspend fun updateHelperBillVisibility(requestId: String, visible: Boolean, updatedAt: Long) {
            store.value[requestId]?.let { existing ->
                store.value = store.value + (requestId to existing.copy(helperBillVisibility = visible, updatedAt = updatedAt))
            }
        }

        override suspend fun deleteRequest(requestId: String) {
            store.value = store.value - requestId
        }

        override suspend fun clearRequests() {
            store.value = emptyMap()
        }
    }
}
