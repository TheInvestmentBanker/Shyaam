package com.example

import com.example.data.local.mappers.toDomain
import com.example.data.local.mappers.toEntity
import com.example.data.remote.ContactConsentDto
import com.example.data.remote.ContactRequestDto
import com.example.data.remote.SharedContactsDto
import com.example.data.remote.toDomain
import com.example.domain.model.AuditEventType
import com.example.domain.model.CommunicationChannel
import com.example.domain.model.ConsentStatus
import com.example.util.ContactActionHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactConnectionTest {

    @Test
    fun whatsappNormalizationAndClickToChatUrlAreStrict() {
        assertEquals("+919876543210", ContactActionHelper.normalizeWhatsAppNumber("+91 98765-43210").getOrNull())
        assertEquals("+447700900123", ContactActionHelper.normalizeWhatsAppNumber("0044 (7700) 900.123").getOrNull())
        assertNull(ContactActionHelper.normalizeWhatsAppNumber("   ").getOrNull())

        val waUrl = ContactActionHelper.buildWhatsAppClickToChatUrl("+1 (415) 555-2671")
        assertEquals("https://wa.me/14155552671", waUrl)
        assertFalse(waUrl!!.contains("+"))
        assertFalse(waUrl.contains("?"))
        assertFalse(waUrl.contains(" "))

        assertTrue(ContactActionHelper.normalizeWhatsAppNumber("8123456789").isFailure)
        assertTrue(ContactActionHelper.normalizeWhatsAppNumber("+91abc999999").isFailure)
    }

    @Test
    fun alternativeEmailNormalizationAndMailtoUriHaveNoPrefilledSubjectOrBody() {
        assertEquals(
            "care.family@example.org",
            ContactActionHelper.normalizeAlternativeEmail("  Care.Family@Example.ORG ").getOrNull()
        )
        val mailto = ContactActionHelper.buildMailtoUriString("Care.Family@Example.ORG")
        assertEquals("mailto:care.family@example.org", mailto)
        assertFalse(mailto!!.contains("subject="))
        assertFalse(mailto.contains("body="))

        assertTrue(ContactActionHelper.normalizeAlternativeEmail("not-an-email").isFailure)
    }

    @Test
    fun instagramAndFacebookValidationNormalizeValidProfilesAndBlockUnsafeInputs() {
        assertEquals(
            "https://instagram.com/shyaam_helper.1",
            ContactActionHelper.normalizeInstagramProfile("@shyaam_helper.1").getOrNull()
        )
        assertEquals(
            "https://instagram.com/shyaam_user",
            ContactActionHelper.normalizeInstagramProfile("https://www.instagram.com/shyaam_user/").getOrNull()
        )
        assertTrue(ContactActionHelper.normalizeInstagramProfile("javascript:alert(1)").isFailure)
        assertTrue(ContactActionHelper.normalizeInstagramProfile("https://evil.example/shyaam_user").isFailure)
        assertTrue(ContactActionHelper.normalizeInstagramProfile("https://instagram.com/p/post123").isFailure)

        assertEquals(
            "https://facebook.com/shyaam.family",
            ContactActionHelper.normalizeFacebookProfile("https://www.facebook.com/shyaam.family/").getOrNull()
        )
        assertEquals(
            "https://facebook.com/profile.php?id=1000123456789",
            ContactActionHelper.normalizeFacebookProfile("m.facebook.com/profile.php?id=1000123456789").getOrNull()
        )
        assertTrue(ContactActionHelper.normalizeFacebookProfile("javascript:alert(1)").isFailure)
        assertTrue(ContactActionHelper.normalizeFacebookProfile("https://facebook.com/").isFailure)
        assertTrue(ContactActionHelper.normalizeFacebookProfile("https://facebook.com/sharer.php?u=x").isFailure)
        assertTrue(ContactActionHelper.normalizeFacebookProfile("https://notfb.com/user").isFailure)
    }

    @Test
    fun preferredContactDetailsRequireWhatsAppOrAlternativeEmail() {
        val waOnly = ContactActionHelper.validatePreferredContactDetails(
            whatsappRaw = "+91 9876543210",
            alternativeEmailRaw = "",
            instagramRaw = "",
            facebookRaw = ""
        )
        assertTrue(waOnly.isSuccess)
        assertEquals("+919876543210", waOnly.getOrNull()?.whatsappNumber)

        val emailOnly = ContactActionHelper.validatePreferredContactDetails(
            whatsappRaw = "",
            alternativeEmailRaw = "family@example.com",
            instagramRaw = "@family_care",
            facebookRaw = ""
        )
        assertTrue(emailOnly.isSuccess)
        assertEquals("family@example.com", emailOnly.getOrNull()?.alternativeEmail)
        assertEquals("https://instagram.com/family_care", emailOnly.getOrNull()?.instagramUrl)

        val socialOnly = ContactActionHelper.validatePreferredContactDetails(
            whatsappRaw = "",
            alternativeEmailRaw = "",
            instagramRaw = "@social_only",
            facebookRaw = "https://facebook.com/social.only"
        )
        assertTrue(socialOnly.isFailure)
    }

    @Test
    fun contactConsentDtoAndRoomMapperPreserveAuthorizedContactsAndStripWhenRevoked() {
        val dto = ContactRequestDto(
            id = "cr-1",
            donorId = "helper-1",
            donorDisplayName = "Rohan",
            donorCity = "Mumbai",
            beneficiaryId = "ben-1",
            beneficiaryPublicLabel = "Asha",
            assistanceRequestId = "req-1",
            institutionName = "City Hospital",
            category = "HEALTHCARE",
            introductionMessage = "",
            status = "ACCEPTED",
            availableContactChannels = listOf("WHATSAPP", "EMAIL", "INSTAGRAM", "FACEBOOK"),
            consent = ContactConsentDto(
                id = "consent-1",
                contactRequestId = "cr-1",
                assistanceRequestId = "req-1",
                beneficiaryId = "ben-1",
                helperId = "helper-1",
                selectedChannels = listOf("WHATSAPP", "INSTAGRAM"),
                sharedContactDetail = "",
                sharedContacts = SharedContactsDto(
                    whatsappNumber = "+919876543210",
                    whatsappUrl = "https://wa.me/919876543210",
                    instagramUrl = "https://instagram.com/asha_care"
                ),
                consentStatus = "GRANTED"
            )
        )

        val contactDomain = dto.toDomain()
        assertEquals(
            listOf(
                CommunicationChannel.WHATSAPP,
                CommunicationChannel.EMAIL,
                CommunicationChannel.INSTAGRAM,
                CommunicationChannel.FACEBOOK
            ),
            contactDomain.availableContactChannels
        )
        assertEquals(contactDomain.availableContactChannels, contactDomain.toEntity().toDomain().availableContactChannels)

        val activeConsent = dto.consent!!.toDomain()
        assertEquals(ConsentStatus.GRANTED, activeConsent.consentStatus)
        assertNotNull(activeConsent.sharedContacts)
        assertEquals("https://wa.me/919876543210", activeConsent.sharedContacts?.whatsappUrl)
        assertEquals("https://instagram.com/asha_care", activeConsent.sharedContacts?.instagramUrl)
        assertNull(activeConsent.sharedContacts?.alternativeEmail)

        val roundTrip = activeConsent.toEntity().toDomain()
        assertEquals(activeConsent.sharedContacts, roundTrip.sharedContacts)

        // Revoked consent MUST strip shared contact methods on mapping and Room storage
        val revokedConsent = dto.consent!!.copy(consentStatus = "REVOKED").toDomain()
        assertEquals(ConsentStatus.REVOKED, revokedConsent.consentStatus)
        assertNull(revokedConsent.sharedContacts)
        assertEquals("", revokedConsent.sharedContactDetail)
        assertNull(revokedConsent.toEntity().toDomain().sharedContacts)
    }

    @Test
    fun auditEventTypeMapsNewContactConnectionEvents() {
        assertEquals(AuditEventType.CONTACT_OFFERED, AuditEventType.fromApiEventType("CONTACT_OFFER_CREATED"))
        assertEquals(AuditEventType.CONTACT_OFFER_ACCEPTED, AuditEventType.fromApiEventType("CONTACT_OFFER_ACCEPTED"))
    }
}
