package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ads.AdManager
import com.example.data.local.database.AppDatabase
import com.example.data.local.preferences.UserPreferencesRepository
import com.example.data.remote.NetworkClient
import com.example.data.remote.PreparedDocument
import com.example.data.remote.UserDto
import com.example.data.remote.toDomain
import com.example.data.repository.AttachmentUploadStatus
import com.example.data.repository.DocumentAccessException
import com.example.data.repository.RemoteAssistanceRepository
import com.example.data.repository.RemoteContactRepository
import com.example.data.repository.RemoteModerationRepository
import com.example.data.repository.RemoteUserRepository
import com.example.domain.model.ModerationStatus
import com.example.domain.model.RemoteAdConfig
import com.example.domain.model.UserRole
import com.example.ui.viewmodels.RequestDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class Phase5EndToEndContractTest {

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

    private fun bytesResponse(req: Request, bytes: ByteArray, contentType: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", contentType)
            .header("Cache-Control", "private, no-store")
            .header("X-Content-Type-Options", "nosniff")
            .body(bytes.toResponseBody(contentType.toMediaType()))
            .build()

    private fun samplePngBytes(): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01
    )

    private fun samplePdfBytes(): ByteArray =
        "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF\n".toByteArray(Charsets.US_ASCII)

    private suspend fun awaitUntil(timeoutMs: Long = 3000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition() && (System.currentTimeMillis() - start) < timeoutMs) {
            delay(20L)
        }
    }

    @Test
    fun userDtoAdminRole_andRemoteAdConfigAll12Fields_syncToAdManagerCorrectly() = runBlocking {
        val opsDtoJson = """
            {
              "id":"ops-1",
              "email":"ops@shyaam.org",
              "mobileNumber":"+919999900001",
              "fullName":"Ops Coordinator",
              "displayName":"Ops Lead",
              "city":"Delhi",
              "state":"Delhi",
              "publicVisibility":"FIRST_NAME_ONLY",
              "recognitionPreference":"OPT_OUT",
              "isAdmin":true,
              "adminRole":"OPERATIONS",
              "roles":["USER","ADMIN"],
              "emailVerified":true,
              "accountStatus":"ACTIVE",
              "createdAt":1760000000000
            }
        """.trimIndent()
        val userAdapter = NetworkClient.moshi.adapter(UserDto::class.java)
        val opsUser = userAdapter.fromJson(opsDtoJson)!!
        assertTrue(opsUser.isAdmin)
        assertEquals("OPERATIONS", opsUser.adminRole)
        assertTrue(opsUser.toDomain().userRoles.contains(UserRole.ADMIN))

        val api = createMockApi { req ->
            when {
                req.method == "GET" && req.url.encodedPath == "/v1/ads/config" -> jsonResponse(
                    req,
                    200,
                    """{
                      "config":{
                        "liveAdsEnabled":false,
                        "appOpenEnabled":false,
                        "nativeFeedEnabled":true,
                        "interstitialEnabled":true,
                        "bannerEnabled":false,
                        "rewardedUrgencyBoostEnabled":false,
                        "appOpenFrequencyMinutes":180,
                        "interstitialCooldownSeconds":420,
                        "interstitialTabSwitchEveryN":12,
                        "nativeAdEveryNOrganicCards":5,
                        "rewardedFrequencyMinutes":300,
                        "urgencyBoostDurationMinutes":15
                      }
                    }""".trimIndent()
                )
                else -> jsonResponse(req, 404, """{"error":{"message":"Not found"}}""")
            }
        }

        val response = api.getAdsConfig()
        assertTrue(response.isSuccessful)
        val remoteConfig: RemoteAdConfig = response.body()!!.config.toDomain()
        assertFalse(remoteConfig.liveAdsEnabled)
        assertFalse(remoteConfig.appOpenEnabled)
        assertFalse(remoteConfig.bannerEnabled)
        assertFalse(remoteConfig.rewardedUrgencyBoostEnabled)
        assertEquals(180, remoteConfig.appOpenFrequencyMinutes)
        assertEquals(420, remoteConfig.interstitialCooldownSeconds)
        assertEquals(12, remoteConfig.interstitialTabSwitchEveryN)
        assertEquals(5, remoteConfig.nativeAdEveryNOrganicCards)
        assertEquals(300, remoteConfig.rewardedFrequencyMinutes)
        assertEquals(15, remoteConfig.urgencyBoostDurationMinutes)

        val adManager = AdManager(context)
        adManager.updateRemoteConfig(remoteConfig)
        assertEquals(remoteConfig, adManager.remoteConfig.value)
    }

    @Test
    fun requestDetailViewModel_loadsMaskedOwnerModerationHistory_handlesUpload503_andStreamsHelperAttachmentsOnVisibilityToggle() = runBlocking {
        prefsRepo.setCurrentUserId("owner-1")
        prefsRepo.setCurrentRole(UserRole.BENEFICIARY)

        var visibilityEnabled = false
        val pngBytes = samplePngBytes()
        val pdfBytes = samplePdfBytes()

        val api = createMockApi { req ->
            val path = req.url.encodedPath
            when {
                req.method == "POST" && path == "/v1/requests/req-p5/images" -> jsonResponse(
                    req,
                    503,
                    """{"error":{"code":"UPLOADS_DISABLED","message":"Bill uploads are currently disabled on the server."}}"""
                )
                req.method == "GET" && path == "/v1/requests/req-p5" -> {
                    val imagesJson = if (visibilityEnabled) {
                        """[
                            {"id":"doc-img-1","filename":"bill.png","mimeType":"image/png","sizeBytes":${pngBytes.size},"attachmentKind":"IMAGE"},
                            {"id":"doc-pdf-1","filename":"invoice.pdf","mimeType":"application/pdf","sizeBytes":${pdfBytes.size},"attachmentKind":"PDF","pdfPageCount":3}
                        ]"""
                    } else {
                        "[]"
                    }
                    jsonResponse(
                        req,
                        200,
                        """{
                          "request":{
                            "id":"req-p5",
                            "beneficiaryId":"owner-1",
                            "beneficiaryPublicLabel":"Asha",
                            "category":"HEALTHCARE",
                            "institutionName":"Pune Care Hospital",
                            "billReference":"PCH-****44",
                            "billAmount":6000,
                            "outstandingAmount":6000,
                            "amountConfirmedSoFar":0,
                            "dueDate":1800000000000,
                            "description":"Hospital invoice verification.",
                            "city":"Pune",
                            "state":"Maharashtra",
                            "hasDocument":true,
                            "imageCount":${if (visibilityEnabled) 2 else 0},
                            "images":$imagesJson,
                            "helperBillVisibility":$visibilityEnabled,
                            "publicVisibility":"FIRST_NAME_ONLY",
                            "moderationStatus":"APPROVED",
                            "moderationNote":"Approved cleanly after invoice clarification.",
                            "verificationStatus":"VERIFIED",
                            "assistanceStatus":"AVAILABLE",
                            "urgencyTier":"NORMAL",
                            "urgencyScore":500
                          }
                        }""".trimIndent()
                    )
                }
                req.method == "GET" && path == "/v1/requests/req-p5/moderation-history" -> jsonResponse(
                    req,
                    200,
                    """{
                      "items":[
                        {
                          "id":"mh-2",
                          "requestId":"req-p5",
                          "adminId":null,
                          "adminName":"Shyaam Moderator",
                          "previousStatus":"PENDING_REVIEW",
                          "decision":"APPROVED",
                          "note":"Approved cleanly after invoice clarification.",
                          "createdAt":1760001000000
                        },
                        {
                          "id":"mh-1",
                          "requestId":"req-p5",
                          "adminId":null,
                          "adminName":"Shyaam Moderator",
                          "previousStatus":"PENDING_REVIEW",
                          "decision":"NEEDS_CHANGES",
                          "note":"Please upload clear bill page.",
                          "createdAt":1760000000000
                        }
                      ]
                    }""".trimIndent()
                )
                req.method == "GET" && path == "/v1/requests/req-p5/images" -> {
                    if (visibilityEnabled) {
                        jsonResponse(
                            req,
                            200,
                            """{"images":[
                                {"id":"doc-img-1","filename":"bill.png","mimeType":"image/png","sizeBytes":${pngBytes.size},"attachmentKind":"IMAGE"},
                                {"id":"doc-pdf-1","filename":"invoice.pdf","mimeType":"application/pdf","sizeBytes":${pdfBytes.size},"attachmentKind":"PDF","pdfPageCount":3}
                            ]}"""
                        )
                    } else {
                        jsonResponse(req, 403, """{"error":{"code":"BILL_VISIBILITY_DISABLED","message":"Beneficiary has not enabled helper bill visibility."}}""")
                    }
                }
                req.method == "GET" && path == "/v1/requests/req-p5/images/doc-pdf-1" -> {
                    if (visibilityEnabled) bytesResponse(req, pdfBytes, "application/pdf")
                    else jsonResponse(req, 403, """{"error":{"code":"BILL_VISIBILITY_DISABLED","message":"Hidden"}}""")
                }
                else -> jsonResponse(req, 200, """{"items":[]}""")
            }
        }

        val assistanceRepo = RemoteAssistanceRepository(api, db.assistanceRequestDao())
        val contactRepo = RemoteContactRepository(api, db.contactRequestDao(), db.contactConsentDao())
        val moderationRepo = RemoteModerationRepository(api, db.userReportDao(), db.auditEventDao())
        val userRepo = RemoteUserRepository(api, db.userDao())

        // 1. Upload fails cleanly with UPLOADS_DISABLED when server returns 503
        val prepared = PreparedDocument(
            filename = "bill.png",
            mimeType = "image/png",
            bytes = pngBytes
        )
        val outcome = assistanceRepo.uploadAttachmentIndividual("req-p5", prepared)
        assertEquals(AttachmentUploadStatus.UPLOADS_DISABLED, outcome.status)

        // 2. RequestDetailViewModel loads owner moderation history with masked moderator name
        val vm = RequestDetailViewModel(
            requestId = "req-p5",
            assistanceRepo = assistanceRepo,
            contactRepo = contactRepo,
            moderationRepo = moderationRepo,
            userPrefsRepo = prefsRepo,
            userRepo = userRepo
        )
        awaitUntil { vm.moderationHistory.value.size == 2 }
        val history = vm.moderationHistory.value
        assertEquals(2, history.size)
        assertNull(history[0].adminId)
        assertEquals("Shyaam Moderator", history[0].adminName)
        assertEquals(ModerationStatus.APPROVED, history[0].decision)
        assertEquals(ModerationStatus.NEEDS_CHANGES, history[1].decision)

        // 3. Switch session to helper & toggle visibility true -> PDF proxy download succeeds; toggle false -> 403
        visibilityEnabled = true
        val helperPdf = assistanceRepo.downloadPrivateDocument("req-p5", "doc-pdf-1")
        assertTrue(helperPdf.isSuccess)
        assertEquals("application/pdf", helperPdf.getOrNull()?.mimeType)
        assertTrue(helperPdf.getOrNull()!!.bytes.contentEquals(pdfBytes))

        visibilityEnabled = false
        val revokedPdf = assistanceRepo.downloadPrivateDocument("req-p5", "doc-pdf-1")
        assertTrue(revokedPdf.isFailure)
        val accessErr = revokedPdf.exceptionOrNull() as DocumentAccessException
        assertEquals(403, accessErr.httpCode)
        assertEquals("BILL_VISIBILITY_DISABLED", accessErr.errorCode)
    }
}
