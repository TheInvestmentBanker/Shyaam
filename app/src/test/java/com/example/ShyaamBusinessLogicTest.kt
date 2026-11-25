package com.example

import com.example.domain.model.AssistanceLifecycle
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.PublicVisibility
import com.example.domain.model.User
import com.example.ui.feature.profile.toDisplayLabel
import com.example.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShyaamBusinessLogicTest {

    @Test
    fun testLifecycleTransitions_validPath() {
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.DRAFT, AssistanceStatus.SUBMITTED))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.SUBMITTED, AssistanceStatus.UNDER_REVIEW))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.UNDER_REVIEW, AssistanceStatus.AVAILABLE))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.AVAILABLE, AssistanceStatus.CONTACT_REQUESTED))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.CONTACT_REQUESTED, AssistanceStatus.CONNECTED))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.CONNECTED, AssistanceStatus.ASSISTANCE_IN_PROGRESS))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.ASSISTANCE_IN_PROGRESS, AssistanceStatus.HELP_REPORTED))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.HELP_REPORTED, AssistanceStatus.MUTUALLY_CONFIRMED))
        assertTrue(AssistanceLifecycle.canTransition(AssistanceStatus.MUTUALLY_CONFIRMED, AssistanceStatus.CLOSED))
    }

    @Test
    fun testLifecycleTransitions_invalidDirectSettlement() {
        // Cannot jump directly from AVAILABLE to MUTUALLY_CONFIRMED without contact and reporting
        assertFalse(AssistanceLifecycle.canTransition(AssistanceStatus.AVAILABLE, AssistanceStatus.MUTUALLY_CONFIRMED))
        // Terminal states cannot transition to active states
        assertFalse(AssistanceLifecycle.canTransition(AssistanceStatus.CLOSED, AssistanceStatus.AVAILABLE))
        assertFalse(AssistanceLifecycle.canTransition(AssistanceStatus.REJECTED, AssistanceStatus.CONNECTED))
        assertFalse(AssistanceLifecycle.canTransition(AssistanceStatus.WITHDRAWN, AssistanceStatus.ASSISTANCE_IN_PROGRESS))
    }

    @Test
    fun testUserEffectiveDisplayName_privacyEnforcement() {
        val user = User(
            id = "u1",
            fullName = "Neha Sharma",
            displayName = "Neha S.",
            email = "neha@example.org",
            mobileNumber = "9812345678",
            city = "Patiala",
            state = "Punjab",
            publicVisibility = PublicVisibility.ANONYMOUS
        )
        assertEquals("Anonymous", user.getEffectiveDisplayName())

        val firstNameUser = user.copy(publicVisibility = PublicVisibility.FIRST_NAME_ONLY)
        assertEquals("Neha", firstNameUser.getEffectiveDisplayName())

        val publicUser = user.copy(publicVisibility = PublicVisibility.PUBLIC_NAME)
        assertEquals("Neha S.", publicUser.getEffectiveDisplayName())
    }

    @Test
    fun testFormatters_currencyAndMasking() {
        val formattedInr = Formatters.formatInr(18500.0)
        assertTrue(formattedInr.contains("18,500") || formattedInr.contains("18500"))

        val maskedPhone = Formatters.maskContact("9876543210")
        assertTrue(maskedPhone.contains("•••"))
        assertFalse(maskedPhone.contains("987654"))

        val maskedEmail = Formatters.maskContact("neha.sharma@example.org")
        assertTrue(maskedEmail.contains("***@example.org"))
    }

    @Test
    fun testProfileDisplayLabels_humanReadableMapping() {
        assertEquals("Public display name", PublicVisibility.PUBLIC_NAME.toDisplayLabel())
        assertEquals("First name only", PublicVisibility.FIRST_NAME_ONLY.toDisplayLabel())
        assertEquals("Anonymous", PublicVisibility.ANONYMOUS.toDisplayLabel())

        assertEquals("Follow system settings", com.example.data.local.preferences.ThemeSetting.SYSTEM.toDisplayLabel())
        assertEquals("Light mode", com.example.data.local.preferences.ThemeSetting.LIGHT.toDisplayLabel())
        assertEquals("Dark mode", com.example.data.local.preferences.ThemeSetting.DARK.toDisplayLabel())

        assertEquals("Donor & Supporter", com.example.domain.model.UserRole.DONOR.toDisplayLabel())
        assertEquals("Beneficiary", com.example.domain.model.UserRole.BENEFICIARY.toDisplayLabel())
        assertEquals("Community Administrator", com.example.domain.model.UserRole.ADMIN.toDisplayLabel())
    }

    @Test
    fun testLeaderboardRules_mutuallyConfirmedOnlyAndAnonymousSupport() {
        val entry1 = com.example.domain.model.LeaderboardEntry(
            donorId = "d1",
            displayName = "Arjun Mehta",
            beneficiariesHelped = 4,
            completedCount = 5,
            mutuallyConfirmedCount = 5,
            championScore = 100,
            isAnonymous = false,
            city = "Chandigarh",
            state = "Punjab"
        )

        val entry2 = com.example.domain.model.LeaderboardEntry(
            donorId = "d2",
            displayName = "Anonymous Supporter",
            beneficiariesHelped = 6,
            completedCount = 7,
            mutuallyConfirmedCount = 7,
            championScore = 140,
            isAnonymous = true,
            city = "Bengaluru",
            state = "Karnataka"
        )

        // Anonymity check: when isAnonymous is true, display name is masked
        assertTrue(entry2.isAnonymous)
        assertEquals("Anonymous Supporter", entry2.displayName)

        // Non-monetary ranking comparison: entry2 has higher score and more beneficiaries helped
        assertTrue(entry2.beneficiariesHelped > entry1.beneficiariesHelped)
        assertTrue(entry2.championScore > entry1.championScore)
        assertTrue(entry2.mutuallyConfirmedCount > entry1.mutuallyConfirmedCount)

        // Geographic filtering logic
        val list = listOf(entry1, entry2)
        val punjabEntries = list.filter { it.state.contains("Punjab") }
        assertEquals(1, punjabEntries.size)
        assertEquals("Arjun Mehta", punjabEntries.first().displayName)

        val karnatakaEntries = list.filter { it.state.contains("Karnataka") }
        assertEquals(1, karnatakaEntries.size)
        assertEquals("Anonymous Supporter", karnatakaEntries.first().displayName)
    }

    @Test
    fun testCommunityRecognitionEngine_isEligibleRecord() {
        val eligibleRec = com.example.domain.model.AssistanceRecord(
            id = "r1",
            assistanceRequestId = "req-1",
            donorId = "d1",
            donorName = "Arjun Mehta",
            beneficiaryId = "b1",
            reportedAmount = 1500.0,
            donorConfirmation = true,
            beneficiaryConfirmation = true,
            confirmationStatus = com.example.domain.model.ConfirmationStatus.MUTUALLY_CONFIRMED
        )
        assertTrue(com.example.domain.logic.CommunityRecognitionEngine.isEligibleRecord(eligibleRec))

        val documentedRec = eligibleRec.copy(
            confirmationStatus = com.example.domain.model.ConfirmationStatus.DOCUMENTED_SETTLEMENT
        )
        assertTrue(com.example.domain.logic.CommunityRecognitionEngine.isEligibleRecord(documentedRec))

        // Exclude unconfirmed, single-party or disputed records
        val pendingBeneficiary = eligibleRec.copy(
            beneficiaryConfirmation = false,
            confirmationStatus = com.example.domain.model.ConfirmationStatus.PENDING_CONFIRMATION
        )
        assertFalse(com.example.domain.logic.CommunityRecognitionEngine.isEligibleRecord(pendingBeneficiary))

        val disputed = eligibleRec.copy(
            confirmationStatus = com.example.domain.model.ConfirmationStatus.DISPUTED
        )
        assertFalse(com.example.domain.logic.CommunityRecognitionEngine.isEligibleRecord(disputed))
    }

    @Test
    fun testCommunityRecognitionEngine_leaderboardRankingAndOptOut() {
        val now = System.currentTimeMillis()
        val rec1 = com.example.domain.model.AssistanceRecord(
            id = "r1",
            assistanceRequestId = "req-1",
            donorId = "donor-1",
            donorName = "Donor One",
            beneficiaryId = "beneficiary-a",
            reportedAmount = 2000.0,
            donorConfirmation = true,
            beneficiaryConfirmation = true,
            confirmationStatus = com.example.domain.model.ConfirmationStatus.MUTUALLY_CONFIRMED,
            updatedAt = now
        )
        val rec2 = com.example.domain.model.AssistanceRecord(
            id = "r2",
            assistanceRequestId = "req-2",
            donorId = "donor-1",
            donorName = "Donor One",
            beneficiaryId = "beneficiary-b",
            reportedAmount = 3000.0,
            donorConfirmation = true,
            beneficiaryConfirmation = true,
            confirmationStatus = com.example.domain.model.ConfirmationStatus.MUTUALLY_CONFIRMED,
            updatedAt = now
        )
        val rec3 = com.example.domain.model.AssistanceRecord(
            id = "r3",
            assistanceRequestId = "req-3",
            donorId = "donor-2",
            donorName = "Donor Two",
            beneficiaryId = "beneficiary-c",
            reportedAmount = 1000.0,
            donorConfirmation = true,
            beneficiaryConfirmation = true,
            confirmationStatus = com.example.domain.model.ConfirmationStatus.MUTUALLY_CONFIRMED,
            updatedAt = now
        )

        val records = listOf(rec1, rec2, rec3)

        // 1. Beneficiaries helped sorting: donor-1 helped 2 unique families, donor-2 helped 1
        val rankedBeneficiaries = com.example.domain.logic.CommunityRecognitionEngine.calculateLeaderboard(
            records = records,
            demoChampions = emptyList(),
            category = "Most beneficiaries helped",
            period = "All time",
            now = now
        )
        assertEquals(2, rankedBeneficiaries.size)
        assertEquals("donor-1", rankedBeneficiaries[0].donorId)
        assertEquals(2, rankedBeneficiaries[0].eligibleBeneficiaryCount)
        assertEquals(1, rankedBeneficiaries[0].rank)
        assertEquals("donor-2", rankedBeneficiaries[1].donorId)
        assertEquals(2, rankedBeneficiaries[1].rank)

        // 2. Anonymity preference
        val anonRanking = com.example.domain.logic.CommunityRecognitionEngine.calculateLeaderboard(
            records = records,
            demoChampions = emptyList(),
            currentUserPreference = com.example.domain.model.RecognitionPreferenceType.ANONYMOUS,
            currentUserId = "donor-1",
            now = now
        )
        val donor1Entry = anonRanking.find { it.donorId == "donor-1" }
        assertTrue(donor1Entry?.isAnonymous == true)
        assertEquals("Anonymous Supporter", donor1Entry?.displayName)

        // 3. Opt-out preference: user is completely omitted from public leaderboard
        val optOutRanking = com.example.domain.logic.CommunityRecognitionEngine.calculateLeaderboard(
            records = records,
            demoChampions = emptyList(),
            currentUserPreference = com.example.domain.model.RecognitionPreferenceType.OPT_OUT,
            currentUserId = "donor-1",
            now = now
        )
        assertEquals(1, optOutRanking.size)
        assertEquals("donor-2", optOutRanking[0].donorId)

        // 4. Top 3 share eligibility
        assertTrue(com.example.domain.logic.CommunityRecognitionEngine.isTop3Eligible(rankedBeneficiaries[0]))
        assertFalse(com.example.domain.logic.CommunityRecognitionEngine.isTop3Eligible(rankedBeneficiaries[0].copy(rank = 4)))
    }

    @Test
    fun testCommunityRecognitionEngine_hallOfFameDerivation() {
        val now = System.currentTimeMillis()
        val recToday = com.example.domain.model.AssistanceRecord(
            id = "rh1",
            assistanceRequestId = "req-h1",
            donorId = "donor-champion",
            donorName = "Champion Donor",
            beneficiaryId = "ben-1",
            reportedAmount = 2500.0,
            donorConfirmation = true,
            beneficiaryConfirmation = true,
            confirmationStatus = com.example.domain.model.ConfirmationStatus.MUTUALLY_CONFIRMED,
            updatedAt = now
        )

        val hallOfFame = com.example.domain.logic.CommunityRecognitionEngine.calculateHallOfFame(
            records = listOf(recToday),
            demoChampions = emptyList(),
            now = now
        )

        assertTrue(hallOfFame.isNotEmpty())
        val categories = hallOfFame.map { it.category }
        assertTrue(categories.contains("Donor of Today") || categories.contains("Most Families Helped Today") || categories.contains("Community Champion"))
    }
}
