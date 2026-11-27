package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ads.AdConfig
import com.example.data.local.database.AppDatabase
import com.example.data.local.entities.AssistanceRequestEntity
import com.example.data.local.entities.ContactConsentEntity
import com.example.data.local.mappers.toDomain
import com.example.data.remote.*
import com.example.domain.model.ConsentStatus
import com.example.domain.model.ModerationStatus
import com.example.domain.model.RemoteAdConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreBackendReadinessTest {

    private class CapturingChain(private val initialRequest: Request) : Interceptor.Chain {
        var proceededRequest: Request? = null
        override fun request(): Request = initialRequest
        override fun proceed(request: Request): Response {
            proceededRequest = request
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }
        override fun connection(): Connection? = null
        override fun call(): Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 10_000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 10_000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 10_000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }

    @Test
    fun documentUploadHelper_acceptsOnlyJpegPngWebpAndRejectsPdfVideoAndOversized() {
        assertEquals(7, DocumentUploadHelper.MAX_IMAGES_PER_REQUEST)
        assertEquals(5 * 1024 * 1024, DocumentUploadHelper.MAX_UPLOAD_BYTES)

        val validJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
            0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x00, 0x00
        )
        assertEquals("image/jpeg", DocumentUploadHelper.detectImageMime(validJpeg))
        assertTrue(DocumentUploadHelper.validateImageBytes(validJpeg, "image/jpeg", "bill.jpg").isSuccess)

        val validPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )
        assertEquals("image/png", DocumentUploadHelper.detectImageMime(validPng))
        assertTrue(DocumentUploadHelper.validateImageBytes(validPng, "image/png", "bill.png").isSuccess)

        val validWebp = byteArrayOf(
            0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00,
            0x57, 0x45, 0x42, 0x50, 0x56, 0x50, 0x38, 0x4C
        )
        assertEquals("image/webp", DocumentUploadHelper.detectImageMime(validWebp))
        assertTrue(DocumentUploadHelper.validateImageBytes(validWebp, "image/webp", "bill.webp").isSuccess)

        // PDF rejected (both declared MIME and magic bytes)
        val pdfBytes = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\n".toByteArray()
        assertNull(DocumentUploadHelper.detectImageMime(pdfBytes))
        assertTrue(DocumentUploadHelper.validateImageBytes(pdfBytes, "application/pdf", "bill.pdf").isFailure)
        assertTrue(DocumentUploadHelper.validateImageBytes(pdfBytes, "image/jpeg", "spoofed.jpg").isFailure)

        // MP4 video rejected
        val mp4Bytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70,
            0x69, 0x73, 0x6F, 0x6D, 0x00, 0x00, 0x02, 0x00
        )
        assertNull(DocumentUploadHelper.detectImageMime(mp4Bytes))
        assertTrue(DocumentUploadHelper.validateImageBytes(mp4Bytes, "video/mp4", "clip.mp4").isFailure)
        assertTrue(DocumentUploadHelper.validateImageBytes(mp4Bytes, "image/jpeg", "spoofed_video.jpg").isFailure)

        // Oversized > 5 MB rejected
        val oversized = ByteArray(DocumentUploadHelper.MAX_UPLOAD_BYTES + 16)
        validJpeg.copyInto(oversized)
        assertTrue(DocumentUploadHelper.validateImageBytes(oversized, "image/jpeg", "huge.jpg").isFailure)
    }

    @Test
    fun roomDatabase_v3StoresModerationFieldsAndObservesConsents() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val entity = AssistanceRequestEntity(
                id = "req-mod-1",
                beneficiaryId = "user-1",
                beneficiaryDisplayName = "Asha",
                category = "HEALTHCARE",
                institutionName = "District Hospital",
                billReference = "HOSP-****1234",
                billAmount = 8000.0,
                outstandingAmount = 6000.0,
                dueDate = 2_000_000_000_000L,
                description = "Surgery invoice bill assistance request.",
                city = "Lucknow",
                state = "Uttar Pradesh",
                documentReference = "bill_1.jpg",
                imageCount = 3,
                publicVisibility = "FIRST_NAME_ONLY",
                verificationStatus = "UNDER_REVIEW",
                moderationStatus = "NEEDS_CHANGES",
                moderationNote = "Please upload a clearer photo of the bill due date.",
                assistanceStatus = "UNDER_REVIEW",
                urgencyTier = "URGENT",
                urgencyScore = 720.0,
                boostUsed = false,
                boostActive = false,
                boostActiveUntil = null,
                isUrgent = true,
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_000_000L
            )
            db.assistanceRequestDao().insertRequest(entity)
            val fetched = db.assistanceRequestDao().getRequestById("req-mod-1")?.toDomain()
            assertNotNull(fetched)
            assertEquals(ModerationStatus.NEEDS_CHANGES, fetched!!.moderationStatus)
            assertEquals("Please upload a clearer photo of the bill due date.", fetched.moderationNote)
            assertEquals(3, fetched.imageCount)

            db.contactConsentDao().insertConsent(
                ContactConsentEntity(
                    id = "consent-1",
                    contactRequestId = "cr-1",
                    beneficiaryId = "user-1",
                    selectedChannelsCsv = "WHATSAPP,PHONE_CALL",
                    sharedContactDetail = "+91-9876543210",
                    consentStatus = ConsentStatus.GRANTED.name,
                    grantedAt = 1_700_000_000_000L,
                    revokedAt = null
                )
            )
            val allConsents = db.contactConsentDao().observeAllConsents().first()
            assertEquals(1, allConsents.size)
            assertEquals("+91-9876543210", allConsents[0].sharedContactDetail)
        } finally {
            db.close()
        }
    }

    @Test
    fun assistanceRequestDto_mapsModerationStatusImagesAndNotesAccurately() {
        val dto = AssistanceRequestDto(
            id = "req-dto-1",
            beneficiaryId = "user-1",
            beneficiaryPublicLabel = "Asha",
            category = "EDUCATION",
            institutionName = "State University",
            billReference = "UNI-****5678",
            billAmount = 12000.0,
            outstandingAmount = 10000.0,
            dueDate = 1_796_083_200_000L,
            description = "Semester tuition fees.",
            city = "Pune",
            state = "Maharashtra",
            publicVisibility = "FIRST_NAME_ONLY",
            verificationStatus = "UNDER_REVIEW",
            moderationStatus = "PENDING_REVIEW",
            moderationNote = "Queued for review",
            assistanceStatus = "UNDER_REVIEW",
            imageCount = 2,
            images = listOf(
                UploadedDocumentDto(
                    id = "img-1",
                    filename = "tuition_1.jpg",
                    mimeType = "image/jpeg",
                    sizeBytes = 94210,
                    uploadedAt = 1_795_514_400_000L
                )
            )
        )
        val domain = dto.toDomain()
        assertEquals(ModerationStatus.PENDING_REVIEW, domain.moderationStatus)
        assertEquals("Queued for review", domain.moderationNote)
        assertEquals(2, domain.imageCount)
        assertEquals(1, domain.images.size)
        assertEquals("tuition_1.jpg", domain.images[0].filename)
    }

    private fun createTestAesGcmCipher(): AesGcmTokenCipher {
        val generator = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }
        val secretKey = generator.generateKey()
        val keyProvider = object : TokenKeyProvider {
            override fun getExistingKey() = secretKey
            override fun getOrCreateKey() = secretKey
            override fun recreateKey() = secretKey
        }
        return AesGcmTokenCipher(keyProvider = keyProvider)
    }

    @Test
    fun tokenStorage_savesReadsAndClearsSessionCleanly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TokenStorage(context, createTestAesGcmCipher())
        storage.clearTokens()
        assertNull(storage.getAccessTokenSync())
        assertNull(storage.getRefreshTokenSync())

        storage.saveTokens("access-token-abc", "refresh-token-xyz")
        assertEquals("access-token-abc", storage.getAccessTokenSync())
        assertEquals("refresh-token-xyz", storage.getRefreshTokenSync())

        storage.clearTokens()
        assertNull(storage.getAccessTokenSync())
        assertNull(storage.getRefreshTokenSync())
    }

    @Test
    fun adConfig_remainsInSafeTestModeByDefault() {
        assertTrue(BuildConfig.USE_TEST_ADS)
        val defaultCfg = RemoteAdConfig()
        assertFalse(defaultCfg.liveAdsEnabled)
        assertFalse(defaultCfg.rewardedUrgencyBoostEnabled)
        assertEquals(AdConfig.TEST_BANNER_ID, AdConfig.bannerUnitId(defaultCfg))
    }

    @Test
    fun authInterceptor_skipsPublicAuthPathsAndAttachesBearerOnProtectedPaths() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = TokenStorage(context, createTestAesGcmCipher())
        storage.saveTokens("my-jwt-token", "my-refresh-token")
        val interceptor = AuthInterceptor(storage)
        try {
            val resetChain = CapturingChain(
                Request.Builder().url("https://api.shyaam.org/v1/auth/reset-password").build()
            )
            interceptor.intercept(resetChain)
            assertNull(
                "Reset password should not send Authorization header",
                resetChain.proceededRequest?.header("Authorization")
            )

            val protectedChain = CapturingChain(
                Request.Builder().url("https://api.shyaam.org/v1/requests").build()
            )
            interceptor.intercept(protectedChain)
            assertEquals(
                "Bearer my-jwt-token",
                protectedChain.proceededRequest?.header("Authorization")
            )
        } finally {
            storage.clearTokens()
        }
    }
}
