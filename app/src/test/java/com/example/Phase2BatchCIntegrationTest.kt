package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.database.AppDatabase
import com.example.data.local.entities.ContactConsentEntity
import com.example.data.local.entities.ContactRequestEntity
import com.example.data.local.mappers.toEntity
import com.example.data.local.preferences.UserPreferencesRepository
import com.example.data.remote.NetworkClient
import com.example.data.remote.PreparedDocument
import com.example.data.remote.TokenStorage
import com.example.data.repository.AuthRepository
import com.example.data.repository.RemoteAssistanceRepository
import com.example.data.repository.RemoteContactRepository
import com.example.data.repository.RemoteModerationRepository
import com.example.data.repository.RemoteUserRepository
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.ConsentStatus
import com.example.domain.model.ContactRequestStatus
import com.example.domain.model.ModerationStatus
import com.example.domain.model.PublicVisibility
import com.example.domain.model.RequestLifecyclePolicy
import com.example.domain.model.User
import com.example.domain.model.UserRole
import com.example.ui.viewmodels.AdminDashboardViewModel
import com.example.ui.viewmodels.RequestDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2BatchCIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefsRepo: UserPreferencesRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsRepo = UserPreferencesRepository(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun sampleJpegBytes(): ByteArray = ByteArray(64).apply {
        this[0] = 0xff.toByte()
        this[1] = 0xd8.toByte()
        this[2] = 0xff.toByte()
        this[3] = 0xe0.toByte()
    }

    private fun samplePdfBytes(): ByteArray =
        "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF\n".toByteArray(Charsets.US_ASCII)

    private fun sampleUser(id: String, roles: List<UserRole>) = User(
        id = id,
        fullName = "User $id",
        displayName = "User $id",
        email = "$id@example.org",
        mobileNumber = "+919876543210",
        city = "Jaipur",
        state = "Rajasthan",
        userRoles = roles
    )

    private fun sampleRequest(
        id: String = "req-100",
        beneficiaryId: String = "owner-1",
        moderationStatus: ModerationStatus = ModerationStatus.APPROVED,
        assistanceStatus: AssistanceStatus = AssistanceStatus.AVAILABLE
    ) = AssistanceRequest(
        id = id,
        beneficiaryId = beneficiaryId,
        beneficiaryDisplayName = "Asha",
        category = AssistanceCategory.ELECTRICITY,
        institutionName = "State Electricity Board",
        billReference = "ACC-100200",
        billAmount = 5000.0,
        outstandingAmount = 5000.0,
        dueDate = System.currentTimeMillis() + 5 * 86_400_000L,
        description = "Household electricity bill overdue for this billing cycle.",
        city = "Jaipur",
        state = "Rajasthan",
        moderationStatus = moderationStatus,
        assistanceStatus = assistanceStatus
    )

    private fun requestJson(
        id: String,
        beneficiaryId: String = "owner-1",
        moderationStatus: String = "APPROVED",
        assistanceStatus: String = "AVAILABLE",
        imageCount: Int = 0
    ): String = """
        {"request":{
            "id":"$id",
            "beneficiaryId":"$beneficiaryId",
            "beneficiaryPublicLabel":"Asha",
            "category":"ELECTRICITY",
            "institutionName":"State Electricity Board",
            "billReference":"ACC-100200",
            "billAmount":5000,
            "outstandingAmount":5000,
            "amountConfirmedSoFar":0,
            "dueDate":1800000000000,
            "description":"Household electricity bill overdue for this billing cycle.",
            "city":"Jaipur",
            "state":"Rajasthan",
            "hasDocument":${imageCount > 0},
            "imageCount":$imageCount,
            "images":[],
            "publicVisibility":"FIRST_NAME_ONLY",
            "moderationStatus":"$moderationStatus",
            "verificationStatus":"SUBMITTED",
            "assistanceStatus":"$assistanceStatus",
            "urgencyTier":"NORMAL",
            "urgencyScore":10,
            "createdAt":1700000000000,
            "updatedAt":1700000000000
        }}
    """.trimIndent()

    private fun createMockApi(handler: (Request) -> Response) =
        NetworkClient.createUnauthenticatedApiService(
            baseUrl = "https://mock.shyaam.test/",
            client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain -> handler(chain.request()) })
                .build()
        )

    private fun jsonResponse(req: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Mock")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()

    private suspend fun awaitUntil(timeoutMs: Long = 3000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition() && (System.currentTimeMillis() - start) < timeoutMs) {
            delay(20L)
        }
    }

    @Test
    fun attachmentVisibility_enforcesStatusAndRoleMatrixAndRespectsBackend403() = runBlocking {
        val states = listOf(
            sampleRequest(moderationStatus = ModerationStatus.PENDING_REVIEW, assistanceStatus = AssistanceStatus.UNDER_REVIEW),
            sampleRequest(moderationStatus = ModerationStatus.NEEDS_CHANGES, assistanceStatus = AssistanceStatus.UNDER_REVIEW),
            sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.AVAILABLE),
            sampleRequest(moderationStatus = ModerationStatus.REJECTED, assistanceStatus = AssistanceStatus.REJECTED),
            sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.WITHDRAWN),
            sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.EXPIRED)
        )

        // Helpers ONLY see documents UI on APPROVED + active (index 2); NEVER on pending/needs-changes/rejected/withdrawn/expired
        states.forEachIndexed { idx, req ->
            val helperAllowed = RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(req, viewerId = "helper-1", viewerIsAdmin = false)
            assertEquals("Helper visibility mismatch for index $idx", idx == 2, helperAllowed)
            // Owner and authenticated admin retain authorized access across all states
            assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(req, viewerId = "owner-1", viewerIsAdmin = false))
            assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(req, viewerId = "admin-1", viewerIsAdmin = true))
        }

        // Now verify RequestDetailViewModel enforces backend 403 for helper on an APPROVED request
        val helperUser = sampleUser("helper-1", listOf(UserRole.DONOR))
        db.userDao().insertUser(helperUser.toEntity())
        prefsRepo.setCurrentUserId("helper-1")

        val imageCalls = AtomicInteger(0)
        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-approved" ->
                    jsonResponse(req, 200, requestJson("req-approved", moderationStatus = "APPROVED", assistanceStatus = "AVAILABLE", imageCount = 1))
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-approved/images" -> {
                    imageCalls.incrementAndGet()
                    jsonResponse(req, 403, """{"error":{"code":"DOCUMENT_ACCESS_DENIED","message":"Private bill images are restricted to owner and moderators."}}""")
                }
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-pending" ->
                    jsonResponse(req, 200, requestJson("req-pending", moderationStatus = "PENDING_REVIEW", assistanceStatus = "UNDER_REVIEW", imageCount = 1))
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-pending/images" -> {
                    imageCalls.incrementAndGet()
                    jsonResponse(req, 200, """{"images":[]}""")
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        // Helper on PENDING_REVIEW -> Hidden, never even calls /images
        val pendingVm = RequestDetailViewModel("req-pending", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        awaitUntil { !pendingVm.isLoading.value }
        assertTrue(pendingVm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Hidden)
        assertEquals(0, imageCalls.get())

        // Helper on APPROVED with visibility disabled -> queries backend and surfaces 403 Unauthorized cleanly
        val approvedVm = RequestDetailViewModel("req-approved", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        awaitUntil { !approvedVm.isLoading.value }
        assertEquals(1, imageCalls.get())
        val unauthState = approvedVm.attachmentsState.value as? RequestDetailViewModel.AttachmentsUiState.Unauthorized
        assertNotNull("Expected Unauthorized state when backend denies helper access with 403", unauthState)
        assertTrue(unauthState!!.message.contains("restricted", ignoreCase = true) || unauthState.message.contains("private", ignoreCase = true))
        assertFalse("Obsolete Phase 3 placeholder message must not appear", unauthState.message.contains("Phase 3"))
    }

    @Test
    fun ownerAttachmentManagementAndTerminalStates_blocksMutationsInTerminalLifecycle() = runBlocking {
        val ownerUser = sampleUser("owner-1", listOf(UserRole.BENEFICIARY))
        db.userDao().insertUser(ownerUser.toEntity())
        prefsRepo.setCurrentUserId("owner-1")

        // Policy matrix for owner management across active & terminal states
        assertTrue(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.PENDING_REVIEW, assistanceStatus = AssistanceStatus.UNDER_REVIEW), "owner-1"))
        assertTrue(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.NEEDS_CHANGES, assistanceStatus = AssistanceStatus.UNDER_REVIEW), "owner-1"))
        assertTrue(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.AVAILABLE), "owner-1"))
        assertFalse(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.REJECTED, assistanceStatus = AssistanceStatus.REJECTED), "owner-1"))
        assertFalse(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.WITHDRAWN), "owner-1"))
        assertFalse(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.EXPIRED), "owner-1"))
        assertFalse(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.CLOSED), "owner-1"))
        // Non-owner can never manage attachments
        assertFalse(RequestLifecyclePolicy.canOwnerManageAttachments(sampleRequest(moderationStatus = ModerationStatus.APPROVED, assistanceStatus = AssistanceStatus.AVAILABLE), "helper-1"))

        val mutationCalls = AtomicInteger(0)
        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-expired" ->
                    jsonResponse(req, 200, requestJson("req-expired", moderationStatus = "APPROVED", assistanceStatus = "EXPIRED", imageCount = 1))
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-expired/images" ->
                    jsonResponse(req, 200, """{"images":[{"id":"img-1","filename":"old_bill.jpg","mimeType":"image/jpeg","sizeBytes":64,"uploadedAt":1700000000000}]}""")
                req.method in setOf("POST", "PUT", "PATCH", "DELETE") -> {
                    mutationCalls.incrementAndGet()
                    jsonResponse(req, 200, """{"success":true}""")
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        val expiredVm = RequestDetailViewModel("req-expired", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        awaitUntil { !expiredVm.isLoading.value && expiredVm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Loaded }
        // Owner can still view their own expired bill metadata
        assertTrue(expiredVm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Loaded)

        // Attempting upload, delete, or edit on terminal EXPIRED request must be blocked without calling mutation endpoints
        expiredVm.uploadAdditionalAttachments(listOf(Result.success(PreparedDocument("new.jpg", "image/jpeg", sampleJpegBytes()))))
        awaitUntil { expiredVm.errorMessage.value != null }
        assertTrue(expiredVm.errorMessage.value!!.contains("editable"))
        expiredVm.dismissResult()

        expiredVm.deleteAttachment("img-1")
        awaitUntil { expiredVm.errorMessage.value != null }
        assertTrue(expiredVm.errorMessage.value!!.contains("cannot be removed"))
        expiredVm.dismissResult()

        expiredVm.updateOwnRequest("Board", 4500.0, 5L, "Jaipur", "Rajasthan", "Updated description text over 15 chars.", PublicVisibility.FIRST_NAME_ONLY)
        awaitUntil { expiredVm.errorMessage.value != null }
        assertTrue(expiredVm.errorMessage.value!!.contains("no longer be edited"))

        assertEquals("No HTTP mutation endpoints should be called on terminal requests", 0, mutationCalls.get())
    }

    @Test
    fun attachmentRefreshAndDeletion_loadsDeletesAndRefreshesAndHandles503() = runBlocking {
        val ownerUser = sampleUser("owner-1", listOf(UserRole.BENEFICIARY))
        db.userDao().insertUser(ownerUser.toEntity())
        prefsRepo.setCurrentUserId("owner-1")

        var deletedImg1 = false
        var simulate503 = false
        val deleteCalls = AtomicInteger(0)

        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-edit" ->
                    jsonResponse(req, 200, requestJson("req-edit", moderationStatus = "NEEDS_CHANGES", assistanceStatus = "UNDER_REVIEW", imageCount = if (deletedImg1) 1 else 2))
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-edit/images" -> {
                    if (simulate503) {
                        jsonResponse(req, 503, """{"error":{"code":"UPLOADS_DISABLED","message":"Storage temporarily disabled."}}""")
                    } else if (!deletedImg1) {
                        jsonResponse(
                            req,
                            200,
                            """{"images":[
                                {"id":"img-1","filename":"bill_front.jpg","mimeType":"image/jpeg","sizeBytes":64,"uploadedAt":1700000001000},
                                {"id":"pdf-1","filename":"statement.pdf","mimeType":"application/pdf","sizeBytes":120,"uploadedAt":1700000002000}
                            ]}"""
                        )
                    } else {
                        jsonResponse(
                            req,
                            200,
                            """{"images":[
                                {"id":"pdf-1","filename":"statement.pdf","mimeType":"application/pdf","sizeBytes":120,"uploadedAt":1700000002000}
                            ]}"""
                        )
                    }
                }
                req.method == "DELETE" && req.url.encodedPath == "/v1/requests/req-edit/images/img-1" -> {
                    deleteCalls.incrementAndGet()
                    deletedImg1 = true
                    jsonResponse(req, 200, """{"success":true}""")
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        val vm = RequestDetailViewModel("req-edit", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        awaitUntil { !vm.isLoading.value && vm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Loaded }

        val initialLoaded = vm.attachmentsState.value as RequestDetailViewModel.AttachmentsUiState.Loaded
        assertEquals(2, initialLoaded.items.size)

        // Delete img-1 and verify automatic refresh removes it from state
        vm.deleteAttachment("img-1")
        awaitUntil {
            val state = vm.attachmentsState.value as? RequestDetailViewModel.AttachmentsUiState.Loaded
            state != null && state.items.size == 1 && !vm.attachmentActionBusy.value
        }
        assertEquals(1, deleteCalls.get())
        val afterDelete = vm.attachmentsState.value as RequestDetailViewModel.AttachmentsUiState.Loaded
        assertEquals(1, afterDelete.items.size)
        assertEquals("pdf-1", afterDelete.items.first().id)

        // Verify 503 during refresh surfaces Unavailable cleanly
        simulate503 = true
        vm.refreshAttachments()
        awaitUntil { vm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Unavailable }
        assertTrue(vm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Unavailable)
    }

    @Test
    fun contactAuthorizationRefreshAndRevocation_scrubsCachedContactWhenRevoked() = runBlocking {
        val helperUser = sampleUser("helper-1", listOf(UserRole.DONOR))
        db.userDao().insertUser(helperUser.toEntity())
        prefsRepo.setCurrentUserId("helper-1")

        // Seed cached ACCEPTED offer + previously GRANTED contact consent in Room
        db.contactRequestDao().insertContactRequest(
            ContactRequestEntity(
                id = "cr-55",
                donorId = "helper-1",
                donorName = "Helper",
                donorCity = "Jaipur",
                beneficiaryId = "owner-1",
                assistanceRequestId = "req-55",
                introductionMessage = "Happy to help",
                status = ContactRequestStatus.ACCEPTED.name,
                createdAt = 1700000000000L,
                acceptedAt = 1700000001000L,
                rejectedAt = null
            )
        )
        db.contactConsentDao().insertConsent(
            ContactConsentEntity(
                id = "consent-55",
                contactRequestId = "cr-55",
                beneficiaryId = "owner-1",
                selectedChannelsCsv = "WHATSAPP,EMAIL",
                sharedContactDetail = "+919876543210",
                consentStatus = ConsentStatus.GRANTED.name,
                grantedAt = 1700000002000L,
                revokedAt = null,
                assistanceRequestId = "req-55",
                helperId = "helper-1",
                sharedWhatsappNumber = "+919876543210",
                sharedWhatsappUrl = "https://wa.me/919876543210",
                sharedEmail = "asha@example.org"
            )
        )

        var serverRevokedWith403 = false
        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-55" ->
                    jsonResponse(req, 200, requestJson("req-55", moderationStatus = "APPROVED", assistanceStatus = "CONNECTED"))
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-55/images" ->
                    jsonResponse(req, 403, """{"error":{"code":"DOCUMENT_ACCESS_DENIED","message":"Private"}}""")
                req.method == "GET" && req.url.encodedPath == "/v1/contacts" ->
                    jsonResponse(req, 200, """{"items":[]}""")
                req.method == "GET" && req.url.encodedPath == "/v1/contacts/cr-55/shared-contact" -> {
                    if (!serverRevokedWith403) {
                        jsonResponse(
                            req,
                            200,
                            """{
                                "contactRequestId":"cr-55",
                                "assistanceRequestId":"req-55",
                                "consentStatus":"GRANTED",
                                "selectedChannels":["WHATSAPP","EMAIL"],
                                "grantedAt":1700000002000,
                                "sharedContacts":{
                                    "whatsappNumber":"+919876543210",
                                    "whatsappUrl":"https://wa.me/919876543210",
                                    "alternativeEmail":"asha@example.org"
                                }
                            }"""
                        )
                    } else {
                        jsonResponse(
                            req,
                            403,
                            """{"error":{"code":"CONSENT_REVOKED","message":"Contact consent has been revoked by the beneficiary."}}"""
                        )
                    }
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        // Verify live GRANTED refresh preserves authorized channels
        val grantedResult = contactRepo.fetchAuthorizedSharedContact("cr-55")
        assertTrue(grantedResult.isSuccess)
        assertEquals("+919876543210", grantedResult.getOrThrow()?.whatsappNumber)

        // Now beneficiary revokes consent on the server; helper explicitly taps Refresh Access
        serverRevokedWith403 = true
        val vm = RequestDetailViewModel("req-55", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        awaitUntil { !vm.isLoading.value }

        vm.refreshAuthorizedSharedContact("cr-55")
        awaitUntil { !vm.isRefreshingSharedContact.value && vm.sharedContactRefreshError.value != null }

        assertTrue(vm.sharedContactRefreshError.value!!.contains("revoked", ignoreCase = true))

        // Cached Room consent MUST be scrubbed immediately so stale contact details are never displayed
        val scrubbed = db.contactConsentDao().getConsentByContactRequestId("cr-55")
        assertNotNull(scrubbed)
        assertEquals(ConsentStatus.REVOKED.name, scrubbed!!.consentStatus)
        assertEquals("", scrubbed.sharedContactDetail)
        assertNull(scrubbed.sharedWhatsappNumber)
        assertNull(scrubbed.sharedWhatsappUrl)
        assertNull(scrubbed.sharedEmail)
        assertNull(scrubbed.sharedInstagramUrl)
        assertNull(scrubbed.sharedFacebookUrl)
    }

    @Test
    fun adminDocumentViewerState_handlesReadyImageAndPdfEmpty403And503AndClose() = runBlocking {
        val jpegPayload = sampleJpegBytes()
        val pdfPayload = samplePdfBytes()

        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-ready/images" ->
                    jsonResponse(
                        req,
                        200,
                        """{"images":[
                            {"id":"img-a","filename":"bill.jpg","mimeType":"image/jpeg","sizeBytes":${jpegPayload.size},"uploadedAt":1700000001000},
                            {"id":"pdf-b","filename":"hospital.pdf","mimeType":"application/pdf","sizeBytes":${pdfPayload.size},"uploadedAt":1700000002000}
                        ]}"""
                    )
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-ready/images/pdf-b" ->
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/pdf")
                        .header("Content-Disposition", "inline; filename=\"hospital.pdf\"")
                        .body(pdfPayload.toResponseBody("application/pdf".toMediaType()))
                        .build()
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-empty/images" ->
                    jsonResponse(req, 200, """{"images":[]}""")
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-403/images" ->
                    jsonResponse(req, 403, """{"error":{"code":"ADMIN_REQUIRED","message":"Administrator authorization required."}}""")
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-503/images" ->
                    jsonResponse(req, 503, """{"error":{"code":"UPLOADS_DISABLED","message":"Document storage is currently disabled."}}""")
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())
        val authRepo = AuthRepository(api, TokenStorage(context), prefsRepo, db)

        val adminVm = AdminDashboardViewModel(moderationRepo, assistanceRepo, userRepo, authRepo)
        awaitUntil { !adminVm.isLoading.value }

        // 1. Ready state with both image and PDF + authenticated PDF download
        adminVm.openAdminDocumentViewer(sampleRequest(id = "req-ready"))
        awaitUntil { adminVm.documentViewerState.value is AdminDashboardViewModel.AdminDocumentViewerState.Ready }
        val ready = adminVm.documentViewerState.value as AdminDashboardViewModel.AdminDocumentViewerState.Ready
        assertEquals(2, ready.items.size)
        val downloadedPdf = adminVm.loadPrivateDocument("req-ready", "pdf-b").getOrThrow()
        assertTrue(downloadedPdf.isPdf)
        assertEquals("application/pdf", downloadedPdf.mimeType)
        assertEquals("hospital.pdf", downloadedPdf.filename)

        // 2. Empty state
        adminVm.openAdminDocumentViewer(sampleRequest(id = "req-empty"))
        awaitUntil { adminVm.documentViewerState.value is AdminDashboardViewModel.AdminDocumentViewerState.Empty }
        assertTrue(adminVm.documentViewerState.value is AdminDashboardViewModel.AdminDocumentViewerState.Empty)

        // 3. 403 unauthorized error state
        adminVm.openAdminDocumentViewer(sampleRequest(id = "req-403"))
        awaitUntil { adminVm.documentViewerState.value is AdminDashboardViewModel.AdminDocumentViewerState.Error }
        val err403 = adminVm.documentViewerState.value as AdminDashboardViewModel.AdminDocumentViewerState.Error
        assertTrue(err403.message.contains("Administrator", ignoreCase = true))

        // 4. 503 storage unavailable error state
        adminVm.openAdminDocumentViewer(sampleRequest(id = "req-503"))
        awaitUntil { adminVm.documentViewerState.value is AdminDashboardViewModel.AdminDocumentViewerState.Error }
        val err503 = adminVm.documentViewerState.value as AdminDashboardViewModel.AdminDocumentViewerState.Error
        assertTrue(err503.message.contains("disabled", ignoreCase = true))

        // 5. Close resets cleanly
        adminVm.closeAdminDocumentViewer()
        assertTrue(adminVm.documentViewerState.value is AdminDashboardViewModel.AdminDocumentViewerState.Closed)
    }
}
