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
import com.example.data.repository.DocumentAccessException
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
import com.example.domain.model.RequestContactPreferences
import com.example.domain.model.RequestLifecyclePolicy
import com.example.domain.model.User
import com.example.domain.model.UserRole
import com.example.ui.components.ViewerDocumentItem
import com.example.ui.viewmodels.CreateRequestViewModel
import com.example.ui.viewmodels.DiscoverViewModel
import com.example.ui.viewmodels.RequestDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2And3BillVisibilityAndContractTest {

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

    private fun sampleUser(id: String, roles: List<UserRole>) = User(
        id = id,
        fullName = "User $id",
        displayName = "User $id",
        email = "$id@example.org",
        mobileNumber = "+919876543210",
        city = "Pune",
        state = "Maharashtra",
        userRoles = roles
    )

    private fun samplePdfBytes(): ByteArray =
        "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF\n".toByteArray(Charsets.US_ASCII)

    private fun sampleWebpBytes(): ByteArray = ByteArray(24).apply {
        this[0] = 'R'.code.toByte()
        this[1] = 'I'.code.toByte()
        this[2] = 'F'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[8] = 'W'.code.toByte()
        this[9] = 'E'.code.toByte()
        this[10] = 'B'.code.toByte()
        this[11] = 'P'.code.toByte()
        this[12] = 'V'.code.toByte()
        this[13] = 'P'.code.toByte()
        this[14] = '8'.code.toByte()
        this[15] = ' '.code.toByte()
    }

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

    private fun requestBodyText(req: Request): String {
        val body = req.body ?: return ""
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private suspend fun awaitUntil(timeoutMs: Long = 3000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition() && (System.currentTimeMillis() - start) < timeoutMs) {
            delay(20L)
        }
    }

    @Test
    fun beneficiaryBillVisibilityAndRevocation_updatesServerAndImmediatelyBlocksHelper() = runBlocking {
        val owner = sampleUser("owner-1", listOf(UserRole.BENEFICIARY))
        val helper = sampleUser("helper-1", listOf(UserRole.DONOR))
        db.userDao().insertUsers(listOf(owner.toEntity(), helper.toEntity()))

        var billVisibility = false
        val capturedPatchPayloads = mutableListOf<String>()

        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-vis" -> jsonResponse(
                    req,
                    200,
                    """{"request":{
                        "id":"req-vis","beneficiaryId":"owner-1","beneficiaryPublicLabel":"Asha",
                        "category":"HEALTHCARE","institutionName":"City Hospital","billReference":"BILL-99",
                        "billAmount":6000,"outstandingAmount":6000,"amountConfirmedSoFar":0,
                        "dueDate":1800000000000,"description":"Medical bill invoice.",
                        "city":"Pune","state":"Maharashtra","hasDocument":true,"imageCount":2,"images":[],
                        "helperBillVisibility":$billVisibility,"publicVisibility":"FIRST_NAME_ONLY",
                        "moderationStatus":"APPROVED","verificationStatus":"VERIFIED",
                        "assistanceStatus":"AVAILABLE","urgencyTier":"NORMAL","urgencyScore":100
                    }}"""
                )
                req.method == "PATCH" && req.url.encodedPath == "/v1/requests/req-vis/bill-visibility" -> {
                    val body = requestBodyText(req)
                    capturedPatchPayloads.add(body)
                    billVisibility = body.contains("true")
                    jsonResponse(
                        req,
                        200,
                        """{"requestId":"req-vis","helperBillVisibility":$billVisibility,"moderationStatus":"APPROVED","assistanceStatus":"AVAILABLE","helpersCanCurrentlyView":$billVisibility}"""
                    )
                }
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-vis/images" -> {
                    if (!billVisibility) {
                        jsonResponse(
                            req,
                            403,
                            """{"error":{"code":"BILL_VISIBILITY_DISABLED","message":"The beneficiary has kept supporting bill documents private for this request."}}"""
                        )
                    } else {
                        jsonResponse(
                            req,
                            200,
                            """{"images":[
                                {"id":"img-1","filename":"bill.webp","mimeType":"image/webp","sizeBytes":24,"attachmentKind":"IMAGE","uploadedAt":1700000000000},
                                {"id":"pdf-1","filename":"invoice.pdf","mimeType":"application/pdf","sizeBytes":38,"attachmentKind":"PDF","pdfPageCount":3,"uploadedAt":1700000001000}
                            ]}"""
                        )
                    }
                }
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-vis/images/pdf-1" -> {
                    if (!billVisibility) {
                        jsonResponse(
                            req,
                            403,
                            """{"error":{"code":"BILL_VISIBILITY_DISABLED","message":"The beneficiary has kept supporting bill documents private for this request."}}"""
                        )
                    } else {
                        val pdfBytes = samplePdfBytes()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "application/pdf")
                            .header("Content-Disposition", "inline; filename=\"invoice.pdf\"")
                            .body(pdfBytes.toResponseBody("application/pdf".toMediaType()))
                            .build()
                    }
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        // 1. Beneficiary toggles bill visibility ON
        prefsRepo.setCurrentUserId("owner-1")
        val ownerVm = RequestDetailViewModel("req-vis", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        val ownerSub = launch { ownerVm.request.collect {} }
        try {
            awaitUntil { !ownerVm.isLoading.value && ownerVm.request.value != null }
            assertFalse(ownerVm.request.value!!.helperBillVisibility)

            ownerVm.setHelperBillVisibility(true)
            awaitUntil { !ownerVm.billVisibilityUpdating.value && ownerVm.request.value?.helperBillVisibility == true }
            assertTrue(ownerVm.request.value!!.helperBillVisibility)
            assertTrue(capturedPatchPayloads.single().contains("\"helperBillVisibility\":true"))

            // 2. Helper accesses images + PDF metadata and downloads PDF
            prefsRepo.setCurrentUserId("helper-1")
            val helperVm = RequestDetailViewModel("req-vis", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
            awaitUntil { !helperVm.isLoading.value && helperVm.attachmentsState.value is RequestDetailViewModel.AttachmentsUiState.Loaded }
            val loaded = helperVm.attachmentsState.value as RequestDetailViewModel.AttachmentsUiState.Loaded
            assertEquals(2, loaded.items.size)
            val pdfItem = loaded.items[1]
            assertEquals(3, pdfItem.pdfPageCount)
            val viewerPdf = ViewerDocumentItem.fromRemote(pdfItem)
            assertTrue(viewerPdf.isPdf)
            assertEquals(3, viewerPdf.pageCount)

            val downloadedPdf = helperVm.downloadPrivateDocument("pdf-1").getOrThrow()
            assertTrue(downloadedPdf.isPdf)

            // 3. Beneficiary revokes visibility -> helper cache invalidated & next fetch/stream returns Unauthorized immediately
            prefsRepo.setCurrentUserId("owner-1")
            ownerVm.setHelperBillVisibility(false)
            awaitUntil { !ownerVm.billVisibilityUpdating.value && ownerVm.request.value?.helperBillVisibility == false }

            prefsRepo.setCurrentUserId("helper-1")
            val revokedDownload = helperVm.downloadPrivateDocument("pdf-1")
            assertTrue(revokedDownload.isFailure)
            assertTrue(revokedDownload.exceptionOrNull() is DocumentAccessException)
            val unauthState = helperVm.attachmentsState.value as? RequestDetailViewModel.AttachmentsUiState.Unauthorized
            assertNotNull(unauthState)
            assertFalse(unauthState!!.message.contains("Phase 3"))
        } finally {
            ownerSub.cancel()
        }
    }

    @Test
    fun approvedRequestEditing_preservesExactDueDateAndUpdatesPrivateContactPreferences() = runBlocking {
        val owner = sampleUser("owner-1", listOf(UserRole.BENEFICIARY))
        db.userDao().insertUser(owner.toEntity())
        prefsRepo.setCurrentUserId("owner-1")

        val exactExistingDueDate = 1_800_123_456_789L
        val capturedPatchBodies = mutableListOf<String>()
        var serverDescription = "Initial electricity bill description over fifteen chars."
        var serverWhatsapp = "+919876543210"
        var serverAltEmail = "initial@example.org"

        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-approved" -> jsonResponse(
                    req,
                    200,
                    """{"request":{
                        "id":"req-approved","beneficiaryId":"owner-1","beneficiaryPublicLabel":"Asha",
                        "category":"ELECTRICITY","institutionName":"State Power","billReference":"PWR-101",
                        "billAmount":3000,"outstandingAmount":3000,"amountConfirmedSoFar":0,
                        "dueDate":$exactExistingDueDate,"description":"$serverDescription",
                        "city":"Jaipur","state":"Rajasthan","hasDocument":false,"imageCount":0,"images":[],
                        "helperBillVisibility":false,"publicVisibility":"FIRST_NAME_ONLY",
                        "moderationStatus":"APPROVED","verificationStatus":"VERIFIED",
                        "assistanceStatus":"AVAILABLE","urgencyTier":"NORMAL","urgencyScore":500
                    }}"""
                )
                req.method == "GET" && req.url.encodedPath == "/v1/requests/req-approved/contact-preferences" -> jsonResponse(
                    req,
                    200,
                    """{"contactPreferences":{
                        "whatsappNumber":"$serverWhatsapp",
                        "alternativeEmail":"$serverAltEmail",
                        "instagramUrl":"https://instagram.com/asha_care",
                        "facebookUrl":null,
                        "availableChannels":["WHATSAPP","EMAIL","INSTAGRAM"]
                    }}"""
                )
                req.method == "PATCH" && req.url.encodedPath == "/v1/requests/req-approved" -> {
                    val body = requestBodyText(req)
                    capturedPatchBodies.add(body)
                    serverDescription = "Updated electricity bill description staying approved."
                    serverWhatsapp = "+919111222333"
                    serverAltEmail = "updated@example.org"
                    jsonResponse(
                        req,
                        200,
                        """{"request":{
                            "id":"req-approved","beneficiaryId":"owner-1","beneficiaryPublicLabel":"Asha",
                            "category":"ELECTRICITY","institutionName":"State Power","billReference":"PWR-101",
                            "billAmount":3000,"outstandingAmount":3000,"amountConfirmedSoFar":0,
                            "dueDate":$exactExistingDueDate,"description":"$serverDescription",
                            "city":"Jaipur","state":"Rajasthan","hasDocument":false,"imageCount":0,"images":[],
                            "helperBillVisibility":false,"publicVisibility":"FIRST_NAME_ONLY",
                            "moderationStatus":"APPROVED","verificationStatus":"VERIFIED",
                            "assistanceStatus":"AVAILABLE","urgencyTier":"NORMAL","urgencyScore":500
                        }}"""
                    )
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        val vm = RequestDetailViewModel("req-approved", assistanceRepo, contactRepo, moderationRepo, prefsRepo, userRepo)
        val vmSub = launch { vm.request.collect {} }
        try {
            awaitUntil { !vm.isLoading.value && vm.ownContactPreferences.value != null && vm.request.value != null }

            // Own private contact preferences were fetched automatically for the request owner
            assertEquals("+919876543210", vm.ownContactPreferences.value?.whatsappNumber)
            assertEquals("initial@example.org", vm.ownContactPreferences.value?.alternativeEmail)

            // Edit approved request description + contact preferences WITHOUT changing due date (`updatedDueDateMs = null`)
            val newPrefs = RequestContactPreferences(
                whatsappNumber = "+919111222333",
                alternativeEmail = "updated@example.org",
                instagramUrl = "https://instagram.com/asha_care",
                facebookUrl = null
            )
            var succeeded = false
            vm.updateOwnRequestDetails(
                institutionName = "State Power",
                outstandingAmount = 3000.0,
                updatedDueDateMs = null,
                city = "Jaipur",
                state = "Rajasthan",
                description = "Updated electricity bill description staying approved.",
                publicVisibility = PublicVisibility.FIRST_NAME_ONLY,
                contactPreferences = newPrefs
            ) {
                succeeded = true
            }
            awaitUntil { succeeded && !vm.isSubmitting.value }

            assertEquals(1, capturedPatchBodies.size)
            val patchPayload = capturedPatchBodies.single()
            // Exact dueDate preservation: dueDate MUST NOT be sent when unchanged
            assertFalse("Unchanged dueDate must not be sent or truncated in PATCH body", patchPayload.contains("dueDate"))
            assertTrue(patchPayload.contains("+919111222333"))
            assertTrue(patchPayload.contains("updated@example.org"))
            assertEquals(exactExistingDueDate, vm.request.value?.dueDate)
            assertEquals(ModerationStatus.APPROVED, vm.request.value?.moderationStatus)
        } finally {
            vmSub.cancel()
        }
    }

    @Test
    fun roomContactConsent_replacesSyntheticRowWithBackendUuidWithoutDuplicatesAndScrubsRevoked() = runBlocking {
        db.contactRequestDao().insertContactRequest(
            ContactRequestEntity(
                id = "cr-dedup",
                donorId = "helper-1",
                donorName = "Helper",
                donorCity = "Pune",
                beneficiaryId = "owner-1",
                assistanceRequestId = "req-1",
                introductionMessage = "Ready to help",
                status = ContactRequestStatus.ACCEPTED.name,
                createdAt = 1_700_000_000_000L,
                acceptedAt = 1_700_000_001_000L,
                rejectedAt = null
            )
        )

        var step = 0
        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/contacts/cr-dedup/shared-contact" -> {
                    if (step < 2) {
                        jsonResponse(
                            req,
                            200,
                            """{
                                "contactRequestId":"cr-dedup",
                                "assistanceRequestId":"req-1",
                                "consentStatus":"GRANTED",
                                "selectedChannels":["WHATSAPP"],
                                "grantedAt":1700000002000,
                                "sharedContacts":{"whatsappNumber":"+919876543210","whatsappUrl":"https://wa.me/919876543210"}
                            }"""
                        )
                    } else {
                        jsonResponse(
                            req,
                            403,
                            """{"error":{"code":"CONSENT_REVOKED","message":"Contact consent revoked."}}"""
                        )
                    }
                }
                req.method == "GET" && req.url.encodedPath == "/v1/contacts/cr-dedup/consent" -> jsonResponse(
                    req,
                    200,
                    """{"contactRequest":{
                        "id":"cr-dedup","donorId":"helper-1","donorDisplayName":"Helper","donorCity":"Pune",
                        "beneficiaryId":"owner-1","beneficiaryPublicLabel":"Asha","assistanceRequestId":"req-1",
                        "institutionName":"College","category":"EDUCATION","introductionMessage":"",
                        "status":"ACCEPTED","createdAt":1700000000000,
                        "consent":{
                            "id":"uuid-consent-authoritative-1",
                            "contactRequestId":"cr-dedup",
                            "assistanceRequestId":"req-1",
                            "beneficiaryId":"owner-1",
                            "helperId":"helper-1",
                            "selectedChannels":["WHATSAPP"],
                            "consentStatus":"GRANTED",
                            "grantedAt":1700000002000,
                            "sharedContacts":{"whatsappNumber":"+919876543210","whatsappUrl":"https://wa.me/919876543210"}
                        }
                    }}"""
                )
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())

        // 1. First fetch before consent record exists creates temporary synthetic ID
        assertTrue(contactRepo.fetchAuthorizedSharedContact("cr-dedup").isSuccess)
        val afterSynthetic = db.contactConsentDao().observeAllConsents().first()
        assertEquals(1, afterSynthetic.size)
        assertEquals("consent-cr-dedup", afterSynthetic[0].id)

        // 2. Backend consent sync brings authoritative UUID -> synthetic row MUST be replaced, keeping exactly 1 row!
        step = 1
        val synced = contactRepo.getConsentForRequest("cr-dedup")
        assertNotNull(synced)
        assertEquals("uuid-consent-authoritative-1", synced?.id)
        val afterAuthoritative = db.contactConsentDao().observeAllConsents().first()
        assertEquals("Synthetic consent row must be replaced cleanly without duplicates", 1, afterAuthoritative.size)
        assertEquals("uuid-consent-authoritative-1", afterAuthoritative[0].id)

        // 3. Revocation scrubs all shared contact fields while retaining exactly 1 row
        step = 2
        assertTrue(contactRepo.fetchAuthorizedSharedContact("cr-dedup").isFailure)
        val afterRevoke = db.contactConsentDao().observeAllConsents().first()
        assertEquals(1, afterRevoke.size)
        assertEquals(ConsentStatus.REVOKED.name, afterRevoke[0].consentStatus)
        assertNull(afterRevoke[0].sharedWhatsappNumber)
        assertNull(afterRevoke[0].sharedWhatsappUrl)
        assertEquals("", afterRevoke[0].sharedContactDetail)
    }

    @Test
    fun helpReportedLifecycleAndFeedVisibility_remainConsistentAcrossBackendContractAndAndroid() = runBlocking {
        val approvedHelpReported = AssistanceRequest(
            id = "req-hr",
            beneficiaryId = "owner-1",
            beneficiaryDisplayName = "Asha",
            category = AssistanceCategory.HEALTHCARE,
            institutionName = "District Hospital",
            billReference = "HOSP-22",
            billAmount = 5000.0,
            outstandingAmount = 2000.0,
            dueDate = System.currentTimeMillis() + 86_400_000L,
            description = "Help reported partial settlement pending confirmation.",
            city = "Pune",
            state = "Maharashtra",
            moderationStatus = ModerationStatus.APPROVED,
            assistanceStatus = AssistanceStatus.HELP_REPORTED
        )

        assertFalse(RequestLifecyclePolicy.isTerminal(approvedHelpReported))
        assertTrue(RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(approvedHelpReported, "helper-1", false))
        assertTrue(RequestLifecyclePolicy.canHelperOfferHelp(approvedHelpReported, "helper-1"))

        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/requests" -> jsonResponse(
                    req,
                    200,
                    """{"items":[
                        {
                            "id":"req-hr","beneficiaryId":"owner-1","beneficiaryPublicLabel":"Asha",
                            "category":"HEALTHCARE","institutionName":"District Hospital","billReference":"HOSP-****22",
                            "billAmount":5000,"outstandingAmount":2000,"amountConfirmedSoFar":3000,
                            "dueDate":1800000000000,"description":"Help reported pending confirmation.",
                            "city":"Pune","state":"Maharashtra","hasDocument":false,"imageCount":0,"images":[],
                            "helperBillVisibility":false,"publicVisibility":"FIRST_NAME_ONLY",
                            "moderationStatus":"APPROVED","verificationStatus":"VERIFIED",
                            "assistanceStatus":"HELP_REPORTED","urgencyTier":"NORMAL","urgencyScore":520
                        }
                    ],"page":1,"limit":25,"total":1,"hasMore":false}"""
                )
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val discoverVm = DiscoverViewModel(assistanceRepo)
        val approvedFeed = withTimeout(3_000L) {
            discoverVm.approvedRequests.first { it.isNotEmpty() }
        }
        assertEquals(1, approvedFeed.size)
        assertEquals(AssistanceStatus.HELP_REPORTED, approvedFeed[0].assistanceStatus)

        // CreateRequestViewModel defaults helperBillVisibility to false (explicit privacy default)
        val createVm = CreateRequestViewModel(
            assistanceRepo = assistanceRepo,
            userPrefsRepo = prefsRepo,
            userRepo = RemoteUserRepository(api, db.userDao())
        )
        assertFalse(createVm.helperBillVisibility.value)
        // Also verify sample WebP byte detector works for viewer integration
        assertEquals("image/webp", com.example.data.remote.DocumentUploadHelper.detectDocumentMime(sampleWebpBytes()))
    }
}
