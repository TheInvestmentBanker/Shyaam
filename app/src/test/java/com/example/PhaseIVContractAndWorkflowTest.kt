package com.example

import com.example.data.remote.*
import com.example.domain.model.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.*
import org.junit.Test

/**
 * Pure-JVM contract & workflow verification tests for Phase IV:
 * validates Moshi JSON deserialization, symmetric API enum mappings,
 * moderation history, family-member beneficiary encoding, and enriched
 * contact/assistance record models against the deployed Render backend contracts.
 */
class PhaseIVContractAndWorkflowTest {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    @Test
    fun createReportResponse_deserializesWrappedBackendContract() {
        val json = """
            {
              "report": {
                "id": "rep-987654321",
                "status": "PENDING_REVIEW",
                "createdAt": 1732500000000
              }
            }
        """.trimIndent()

        val adapter = moshi.adapter(CreateReportResponse::class.java)
        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        val receipt = parsed!!.report.toDomain()
        assertEquals("rep-987654321", receipt.id)
        assertEquals("PENDING_REVIEW", receipt.status)
        assertEquals(1732500000000L, receipt.createdAt)
    }

    @Test
    fun reportCategory_symmetricRoundTripCoversAllBackendCategories() {
        val backendCategories = mapOf(
            "DUPLICATE_REQUEST" to ReportCategory.DUPLICATE_BILL,
            "FORGED_DOCUMENT" to ReportCategory.ALTERED_DOCUMENT,
            "PAYMENT_SOLICITATION" to ReportCategory.MONEY_MULE_ATTEMPT,
            "SUSPECTED_FRAUD" to ReportCategory.SUSPICIOUS_ACCOUNT,
            "HARASSMENT" to ReportCategory.HARASSMENT,
            "OTHER" to ReportCategory.OTHER
        )

        backendCategories.forEach { (apiCode, expectedDomain) ->
            val domain = ReportCategory.fromApiCategory(apiCode)
            assertEquals("Expected $apiCode -> $expectedDomain", expectedDomain, domain)
            assertEquals("Expected $domain -> $apiCode", apiCode, domain.toApiCategory())
        }

        // Additional UI-level categories still map to valid backend enum values
        assertEquals("HARASSMENT", ReportCategory.REPEATED_CONTACT.toApiCategory())
        assertEquals("SUSPECTED_FRAUD", ReportCategory.IMPERSONATION.toApiCategory())
    }

    @Test
    fun adminAuditEvent_deserializesBackendEventTypesAndMetadata() {
        val json = """
            {
              "items": [
                {
                  "id": "aud-1",
                  "actorId": "admin-42",
                  "actorRole": "ADMIN",
                  "eventType": "ADMIN_MODERATION_NEEDS_CHANGES",
                  "targetType": "ASSISTANCE_REQUEST",
                  "targetId": "req-1234567890",
                  "metadata": {
                    "previousStatus": "PENDING_REVIEW",
                    "decision": "NEEDS_CHANGES",
                    "note": "Clarify due date"
                  },
                  "createdAt": 1732500100000
                },
                {
                  "id": "aud-2",
                  "actorId": "user-9",
                  "actorRole": "USER",
                  "eventType": "CONTACT_CONSENT_GRANTED",
                  "targetType": "CONTACT_REQUEST",
                  "targetId": "cr-99",
                  "metadata": null,
                  "createdAt": 1732500200000
                }
              ]
            }
        """.trimIndent()

        val parsed = moshi.adapter(AdminAuditLogsResponse::class.java).fromJson(json)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.items.size)

        val first = parsed.items[0].toDomain()
        assertEquals(AuditEventType.REQUEST_NEEDS_CHANGES, first.eventType)
        assertEquals("ADMIN_MODERATION_NEEDS_CHANGES", first.rawEventType)
        assertNotNull(first.metadataSummary)
        assertTrue(first.description.contains("Clarify due date"))

        val second = parsed.items[1].toDomain()
        assertEquals(AuditEventType.CONTACT_ACCEPTED, second.eventType)
        assertEquals("CONTACT_CONSENT_GRANTED", second.rawEventType)
        assertNull(second.metadataSummary)

        // Spot check additional real backend event strings
        assertEquals(AuditEventType.REQUEST_CREATED, AuditEventType.fromApiEventType("REQUEST_CREATED_PENDING_REVIEW"))
        assertEquals(AuditEventType.REQUEST_VERIFIED, AuditEventType.fromApiEventType("ADMIN_MODERATION_APPROVED"))
        assertEquals(AuditEventType.REQUEST_REJECTED, AuditEventType.fromApiEventType("ADMIN_MODERATION_REJECTED"))
        assertEquals(AuditEventType.REPORT_SUBMITTED, AuditEventType.fromApiEventType("SAFETY_REPORT_SUBMITTED"))
        assertEquals(AuditEventType.REPORT_STATUS_UPDATED, AuditEventType.fromApiEventType("ADMIN_REPORT_INVESTIGATING"))
        assertEquals(AuditEventType.USER_SUSPENDED, AuditEventType.fromApiEventType("ADMIN_USER_STATUS_SUSPENDED"))
        assertEquals(AuditEventType.ADS_CONFIG_UPDATED, AuditEventType.fromApiEventType("ADMIN_UPDATED_ADS_CONFIG"))
        assertEquals(AuditEventType.URGENCY_BOOST_GRANTED, AuditEventType.fromApiEventType("URGENCY_BOOST_GRANTED_SSV"))
    }

    @Test
    fun adminRequestsAndModerationHistory_deserializeCleanly() {
        val requestsJson = """
            {
              "items": [
                {
                  "id": "req-101",
                  "beneficiaryId": "user-5",
                  "beneficiaryPublicLabel": "Asha",
                  "category": "HEALTHCARE",
                  "institutionName": "City General Hospital",
                  "billReference": "INV-2026-88",
                  "billAmount": 12000.0,
                  "outstandingAmount": 8500.0,
                  "amountConfirmedSoFar": 3500.0,
                  "dueDate": 1733000000000,
                  "description": "Hospitalization bill for father.",
                  "city": "Pune",
                  "state": "Maharashtra",
                  "moderationStatus": "APPROVED",
                  "moderationNote": "Verified invoice.",
                  "moderatedAt": 1732510000000,
                  "verificationStatus": "VERIFIED",
                  "assistanceStatus": "AVAILABLE",
                  "urgencyTier": "URGENT",
                  "urgencyScore": 82.5,
                  "createdAt": 1732500000000,
                  "updatedAt": 1732510000000
                }
              ]
            }
        """.trimIndent()

        val reqList = moshi.adapter(AdminRequestsListResponse::class.java).fromJson(requestsJson)
        assertNotNull(reqList)
        assertEquals(1, reqList!!.items.size)
        val domainReq = reqList.items[0].toDomain()
        assertEquals(VerificationStatus.VERIFIED, domainReq.verificationStatus)
        assertEquals(ModerationStatus.APPROVED, domainReq.moderationStatus)
        assertEquals(AssistanceStatus.AVAILABLE, domainReq.assistanceStatus)
        assertEquals(1732510000000L, domainReq.moderatedAt)
        assertEquals(3500.0, domainReq.amountConfirmedSoFar, 0.01)

        val historyJson = """
            {
              "items": [
                {
                  "id": "mh-1",
                  "requestId": "req-101",
                  "adminId": "admin-1",
                  "adminName": "Moderator Priya",
                  "previousStatus": "PENDING_REVIEW",
                  "decision": "APPROVED",
                  "note": "Verified invoice.",
                  "createdAt": 1732510000000
                }
              ]
            }
        """.trimIndent()

        val history = moshi.adapter(ModerationHistoryResponse::class.java).fromJson(historyJson)
        assertNotNull(history)
        assertEquals(1, history!!.items.size)
        val record = history.items[0].toDomain()
        assertEquals(ModerationStatus.PENDING_REVIEW, record.previousStatus)
        assertEquals(ModerationStatus.APPROVED, record.decision)
        assertEquals("Moderator Priya", record.adminName)
        assertEquals("Verified invoice.", record.note)
    }

    @Test
    fun canonicalStatusParsers_handleProductionAndLegacyValues() {
        assertEquals(VerificationStatus.SUBMITTED, VerificationStatus.fromApi("SUBMITTED"))
        assertEquals(VerificationStatus.SUBMITTED, VerificationStatus.fromApi("SUBMITTED_DEMO"))
        assertEquals(VerificationStatus.VERIFIED, VerificationStatus.fromApi("VERIFIED"))
        assertEquals(VerificationStatus.VERIFIED, VerificationStatus.fromApi("VERIFIED_DEMO"))
        assertEquals(VerificationStatus.DOCUMENT_MATCHED, VerificationStatus.fromApi("DOCUMENT_MATCHED"))
        assertEquals(VerificationStatus.REJECTED, VerificationStatus.fromApi("REJECTED"))

        assertEquals(AssistanceStatus.VERIFIED, AssistanceStatus.fromApi("VERIFIED"))
        assertEquals(AssistanceStatus.VERIFIED, AssistanceStatus.fromApi("VERIFIED_DEMO"))
        assertEquals(AssistanceStatus.WITHDRAWN, AssistanceStatus.fromApi("WITHDRAWN"))
        assertEquals(AssistanceStatus.MUTUALLY_CONFIRMED, AssistanceStatus.fromApi("MUTUALLY_CONFIRMED"))
    }

    @Test
    fun beneficiaryRelationFormat_encodesAndParsesFamilyMemberTransparently() {
        val selfEncoded = BeneficiaryRelationFormat.encode(
            relation = BeneficiaryRelation.SELF,
            familyMemberLabel = "",
            rawDescription = "Need help paying my electricity bill before disconnection."
        )
        assertEquals("Need help paying my electricity bill before disconnection.", selfEncoded)
        val selfParsed = BeneficiaryRelationFormat.parse(selfEncoded)
        assertNull(selfParsed.relationSummary)
        assertEquals("Need help paying my electricity bill before disconnection.", selfParsed.body)

        val familyEncoded = BeneficiaryRelationFormat.encode(
            relation = BeneficiaryRelation.PARENT,
            familyMemberLabel = "Father - Ramesh",
            rawDescription = "Urgent hospital bill for father's cataract surgery."
        )
        assertTrue(familyEncoded.startsWith("[Beneficiary Relationship: Parent (Father - Ramesh)]"))
        val familyParsed = BeneficiaryRelationFormat.parse(familyEncoded)
        assertEquals("Parent (Father - Ramesh)", familyParsed.relationSummary)
        assertEquals("Urgent hospital bill for father's cataract surgery.", familyParsed.body)
    }

    @Test
    fun contactAndAssistanceRecordDtos_preserveInstitutionAndBeneficiaryLabels() {
        val contactDto = ContactRequestDto(
            id = "cr-1",
            donorId = "donor-1",
            donorDisplayName = "Karan",
            donorCity = "Delhi",
            beneficiaryId = "ben-1",
            beneficiaryPublicLabel = "Meera",
            assistanceRequestId = "req-55",
            institutionName = "St. Mary College",
            category = "EDUCATION",
            introductionMessage = "Happy to settle the semester tuition bill directly.",
            status = "ACCEPTED"
        )
        val contactDomain = contactDto.toDomain()
        assertEquals("St. Mary College", contactDomain.institutionName)
        assertEquals("Meera", contactDomain.beneficiaryPublicLabel)
        assertEquals(AssistanceCategory.EDUCATION, contactDomain.category)
        assertEquals(ContactRequestStatus.ACCEPTED, contactDomain.status)

        val recordDto = AssistanceRecordDto(
            id = "ar-1",
            assistanceRequestId = "req-55",
            institutionName = "St. Mary College",
            donorId = "donor-1",
            donorDisplayName = "Karan",
            beneficiaryId = "ben-1",
            beneficiaryPublicLabel = "Meera",
            reportedAmount = 5000.0,
            confirmationStatus = "PENDING_CONFIRMATION"
        )
        val recordDomain = recordDto.toDomain()
        assertEquals("St. Mary College", recordDomain.institutionName)
        assertEquals("Meera", recordDomain.beneficiaryPublicLabel)
        assertEquals(ConfirmationStatus.PENDING_CONFIRMATION, recordDomain.confirmationStatus)
    }

    @Test
    fun testingReleaseCandidate_usesHttpsProductionBackendAndTestAds() {
        assertEquals("https://shyaam-api.onrender.com/", BuildConfig.API_BASE_URL)
        assertTrue(BuildConfig.API_BASE_URL.startsWith("https://"))
        assertFalse(BuildConfig.API_BASE_URL.contains("10.0.2.2"))
        assertFalse(BuildConfig.API_BASE_URL.contains("localhost"))
        assertTrue(BuildConfig.USE_TEST_ADS)
    }
}
