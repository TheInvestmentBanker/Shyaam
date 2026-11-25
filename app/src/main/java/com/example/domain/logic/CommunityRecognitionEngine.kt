package com.example.domain.logic

import com.example.domain.model.AssistanceRecord
import com.example.domain.model.ConfirmationStatus
import com.example.domain.model.DonorAchievement
import com.example.domain.model.EvidenceCategory
import com.example.domain.model.HallOfFameItem
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.RecognitionPreferenceType
import java.util.Calendar

object CommunityRecognitionEngine {

    /**
     * Determines whether an assistance record meets the strict criteria for community recognition.
     * Only MUTUALLY_CONFIRMED and DOCUMENTED_SETTLEMENT records are eligible.
     * Pending, unconfirmed, donor-only, or disputed records are excluded.
     */
    fun isEligibleRecord(record: AssistanceRecord): Boolean {
        return (record.confirmationStatus == ConfirmationStatus.MUTUALLY_CONFIRMED ||
                record.confirmationStatus == ConfirmationStatus.DOCUMENTED_SETTLEMENT) &&
                record.beneficiaryConfirmation &&
                record.donorConfirmation
    }

    /**
     * Calculates the start timestamp (epoch ms) for a given ranking period.
     */
    fun getPeriodStartTimestamp(period: String, now: Long = System.currentTimeMillis()): Long {
        return when (period.lowercase()) {
            "today" -> {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }
            "this week" -> {
                now - (7L * 24 * 60 * 60 * 1000)
            }
            "this month" -> {
                now - (30L * 24 * 60 * 60 * 1000)
            }
            else -> 0L // "all time"
        }
    }

    /**
     * Calculates the Hall of Fame items for Home Screen:
     * 1. Donor of Today
     * 2. Most Families Helped Today
     * 3. Rising Star (Past 7 days)
     * 4. Community Champion (Longer period)
     */
    fun calculateHallOfFame(
        records: List<AssistanceRecord>,
        demoChampions: List<LeaderboardEntry> = emptyList(),
        currentUserPreference: RecognitionPreferenceType = RecognitionPreferenceType.PUBLIC_DISPLAY_NAME,
        currentUserId: String = "",
        now: Long = System.currentTimeMillis()
    ): List<HallOfFameItem> {
        val eligible = records.filter { isEligibleRecord(it) }
        val todayStart = getPeriodStartTimestamp("today", now)
        val sevenDaysStart = getPeriodStartTimestamp("this week", now)

        val items = mutableListOf<HallOfFameItem>()

        // 1. Donor of Today (highest confirmed assistance count today)
        val todayRecords = eligible.filter { it.updatedAt >= todayStart }
        val todayDonorGroups = todayRecords.groupBy { it.donorId }

        val donorOfToday = todayDonorGroups.maxByOrNull { it.value.size }
        if (donorOfToday != null) {
            val donorId = donorOfToday.key
            val donorRecs = donorOfToday.value
            val isAnon = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.ANONYMOUS else donorId == "user-donor-anon"
            val isOptOut = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.OPT_OUT else false
            if (!isOptOut) {
                items.add(
                    HallOfFameItem(
                        category = "Donor of Today",
                        donorId = donorId,
                        donorDisplayName = if (isAnon) "Anonymous Supporter" else (donorRecs.firstOrNull()?.donorName ?: "Supporter"),
                        avatar = null,
                        eligibleBeneficiariesHelped = donorRecs.map { it.beneficiaryId }.distinct().size,
                        eligibleAssistanceCount = donorRecs.size,
                        eligibleAssistanceValue = donorRecs.sumOf { it.reportedAmount },
                        recognitionPeriod = "Today",
                        isAnonymous = isAnon
                    )
                )
            }
        }

        // Fallback for Donor of Today if today's local test data is sparse
        if (items.none { it.category == "Donor of Today" }) {
            val topDemo = demoChampions.firstOrNull()
            if (topDemo != null) {
                items.add(
                    HallOfFameItem(
                        category = "Donor of Today",
                        donorId = topDemo.donorId,
                        donorDisplayName = topDemo.displayName,
                        avatar = topDemo.avatar,
                        eligibleBeneficiariesHelped = (topDemo.beneficiariesHelped / 2).coerceAtLeast(1),
                        eligibleAssistanceCount = (topDemo.completedCount / 2).coerceAtLeast(1),
                        eligibleAssistanceValue = topDemo.confirmedAmount * 0.4,
                        recognitionPeriod = "Today",
                        isAnonymous = topDemo.isAnonymous
                    )
                )
            }
        }

        // 2. Most Families Helped Today (unique beneficiary households today)
        val mostFamiliesToday = todayDonorGroups.maxByOrNull { it.value.map { r -> r.beneficiaryId }.distinct().size }
        if (mostFamiliesToday != null) {
            val donorId = mostFamiliesToday.key
            val donorRecs = mostFamiliesToday.value
            val isAnon = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.ANONYMOUS else donorId == "user-donor-anon"
            val isOptOut = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.OPT_OUT else false
            if (!isOptOut) {
                items.add(
                    HallOfFameItem(
                        category = "Most Families Helped Today",
                        donorId = donorId,
                        donorDisplayName = if (isAnon) "Anonymous Supporter" else (donorRecs.firstOrNull()?.donorName ?: "Supporter"),
                        avatar = null,
                        eligibleBeneficiariesHelped = donorRecs.map { it.beneficiaryId }.distinct().size,
                        eligibleAssistanceCount = donorRecs.size,
                        eligibleAssistanceValue = donorRecs.sumOf { it.reportedAmount },
                        recognitionPeriod = "Today",
                        isAnonymous = isAnon
                    )
                )
            }
        }

        // Fallback for Most Families Helped Today
        if (items.none { it.category == "Most Families Helped Today" }) {
            val demoSecond = demoChampions.getOrNull(1) ?: demoChampions.firstOrNull()
            if (demoSecond != null) {
                items.add(
                    HallOfFameItem(
                        category = "Most Families Helped Today",
                        donorId = demoSecond.donorId,
                        donorDisplayName = demoSecond.displayName,
                        avatar = demoSecond.avatar,
                        eligibleBeneficiariesHelped = demoSecond.beneficiariesHelped,
                        eligibleAssistanceCount = demoSecond.completedCount,
                        eligibleAssistanceValue = demoSecond.confirmedAmount * 0.6,
                        recognitionPeriod = "Today",
                        isAnonymous = demoSecond.isAnonymous
                    )
                )
            }
        }

        // 3. Rising Star (Past 7 days)
        val weekRecords = eligible.filter { it.updatedAt >= sevenDaysStart }
        val weekDonorGroups = weekRecords.groupBy { it.donorId }
        val risingStar = weekDonorGroups.maxByOrNull { it.value.size }
        if (risingStar != null) {
            val donorId = risingStar.key
            val donorRecs = risingStar.value
            val isAnon = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.ANONYMOUS else donorId == "user-donor-anon"
            val isOptOut = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.OPT_OUT else false
            if (!isOptOut) {
                items.add(
                    HallOfFameItem(
                        category = "Rising Star",
                        donorId = donorId,
                        donorDisplayName = if (isAnon) "Anonymous Supporter" else (donorRecs.firstOrNull()?.donorName ?: "Supporter"),
                        avatar = null,
                        eligibleBeneficiariesHelped = donorRecs.map { it.beneficiaryId }.distinct().size,
                        eligibleAssistanceCount = donorRecs.size,
                        eligibleAssistanceValue = donorRecs.sumOf { it.reportedAmount },
                        recognitionPeriod = "Past 7 days",
                        isAnonymous = isAnon
                    )
                )
            }
        }

        // Fallback for Rising Star
        if (items.none { it.category == "Rising Star" }) {
            val demoThird = demoChampions.getOrNull(2) ?: demoChampions.firstOrNull()
            if (demoThird != null) {
                items.add(
                    HallOfFameItem(
                        category = "Rising Star",
                        donorId = demoThird.donorId,
                        donorDisplayName = demoThird.displayName,
                        avatar = demoThird.avatar,
                        eligibleBeneficiariesHelped = demoThird.beneficiariesHelped,
                        eligibleAssistanceCount = demoThird.completedCount,
                        eligibleAssistanceValue = demoThird.confirmedAmount,
                        recognitionPeriod = "Past 7 days",
                        isAnonymous = demoThird.isAnonymous
                    )
                )
            }
        }

        // 4. Community Champion (Consistent record over time)
        val allTimeGroups = eligible.groupBy { it.donorId }
        val champion = allTimeGroups.maxByOrNull { (_, recs) ->
            val uniqueB = recs.map { it.beneficiaryId }.distinct().size
            (uniqueB * 15) + (recs.size * 10)
        }
        if (champion != null) {
            val donorId = champion.key
            val donorRecs = champion.value
            val isAnon = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.ANONYMOUS else donorId == "user-donor-anon"
            val isOptOut = if (donorId == currentUserId) currentUserPreference == RecognitionPreferenceType.OPT_OUT else false
            if (!isOptOut) {
                items.add(
                    HallOfFameItem(
                        category = "Community Champion",
                        donorId = donorId,
                        donorDisplayName = if (isAnon) "Anonymous Supporter" else (donorRecs.firstOrNull()?.donorName ?: "Supporter"),
                        avatar = null,
                        eligibleBeneficiariesHelped = donorRecs.map { it.beneficiaryId }.distinct().size,
                        eligibleAssistanceCount = donorRecs.size,
                        eligibleAssistanceValue = donorRecs.sumOf { it.reportedAmount },
                        recognitionPeriod = "All time",
                        isAnonymous = isAnon
                    )
                )
            }
        }

        // Fallback for Community Champion
        if (items.none { it.category == "Community Champion" }) {
            val demoTop = demoChampions.firstOrNull()
            if (demoTop != null) {
                items.add(
                    HallOfFameItem(
                        category = "Community Champion",
                        donorId = demoTop.donorId,
                        donorDisplayName = demoTop.displayName,
                        avatar = demoTop.avatar,
                        eligibleBeneficiariesHelped = demoTop.beneficiariesHelped,
                        eligibleAssistanceCount = demoTop.completedCount,
                        eligibleAssistanceValue = demoTop.confirmedAmount,
                        recognitionPeriod = "All time",
                        isAnonymous = demoTop.isAnonymous
                    )
                )
            }
        }

        return items
    }

    /**
     * Filters, scores, ranks, and anonymizes leaderboard entries according to:
     * - Scope (City, State, National)
     * - Category (Most beneficiaries, Most confirmed assistance, Highest confirmed value, Community champions)
     * - Period (Today, This week, This month, All time)
     * - Donor preferences (Public name, Anonymous, Opt out)
     */
    fun calculateLeaderboard(
        records: List<AssistanceRecord>,
        demoChampions: List<LeaderboardEntry>,
        scope: String = "National",
        selectedLocation: String? = null,
        category: String = "Champions",
        period: String = "All time",
        currentUserPreference: RecognitionPreferenceType = RecognitionPreferenceType.PUBLIC_DISPLAY_NAME,
        currentUserId: String = "",
        currentUserCity: String = "Chandigarh",
        currentUserState: String = "Punjab",
        now: Long = System.currentTimeMillis()
    ): List<LeaderboardEntry> {
        val periodStart = getPeriodStartTimestamp(period, now)
        val eligibleRecords = records.filter { isEligibleRecord(it) && it.updatedAt >= periodStart }

        // Aggregate actual records by donor
        val donorGroups = eligibleRecords.groupBy { it.donorId }
        val calculatedEntries = donorGroups.map { (donorId, recList) ->
            val uniqueBeneficiaries = recList.map { it.beneficiaryId }.distinct().size
            val assistanceCount = recList.size
            val confirmedValue = recList.sumOf { it.reportedAmount }
            val rawName = recList.firstOrNull()?.donorName ?: "Supporter"

            val isUser = (donorId == currentUserId)
            val isOptOut = isUser && (currentUserPreference == RecognitionPreferenceType.OPT_OUT)
            val isAnon = if (isUser) {
                currentUserPreference == RecognitionPreferenceType.ANONYMOUS
            } else {
                donorId == "user-donor-anon"
            }

            val donorCity = if (isUser) currentUserCity else when (donorId) {
                "user-donor-priya" -> "Bengaluru"
                "user-donor-rohit" -> "Mumbai"
                "user-donor-harpreet" -> "Ludhiana"
                "user-donor-sunita" -> "Bengaluru"
                else -> "Chandigarh"
            }
            val donorState = if (isUser) currentUserState else when (donorId) {
                "user-donor-priya" -> "Karnataka"
                "user-donor-rohit" -> "Maharashtra"
                "user-donor-sunita" -> "Karnataka"
                else -> "Punjab"
            }

            LeaderboardEntry(
                donorId = donorId,
                displayName = if (isAnon) "Anonymous Supporter" else rawName,
                avatar = null,
                geographicalScope = scope,
                geographicalLocation = when (scope.lowercase()) {
                    "city" -> donorCity
                    "state" -> donorState
                    else -> "All India"
                },
                rankingCategory = category,
                rankingPeriod = period,
                rank = 0,
                eligibleBeneficiaryCount = uniqueBeneficiaries,
                eligibleAssistanceCount = assistanceCount,
                eligibleAssistanceValue = confirmedValue,
                isAnonymous = isAnon,
                state = donorState,
                city = donorCity
            ) to isOptOut
        }.filter { !it.second } // Filter out opted-out users
         .map { it.first }
         .toMutableList()

        // Combine with seeded demo champions to ensure rich comparison in all scopes and categories
        for (demo in demoChampions) {
            if (calculatedEntries.none { it.donorId == demo.donorId }) {
                // Adjust score slightly if time period is smaller than "All time"
                val scale = when (period.lowercase()) {
                    "today" -> 0.25
                    "this week" -> 0.50
                    "this month" -> 0.80
                    else -> 1.0
                }

                val scaledB = (demo.beneficiariesHelped * scale).toInt().coerceAtLeast(if (scale > 0.3) 1 else 0)
                val scaledC = (demo.completedCount * scale).toInt().coerceAtLeast(scaledB)
                val scaledV = demo.confirmedAmount * scale

                if (scaledC > 0) {
                    calculatedEntries.add(
                        LeaderboardEntry(
                            donorId = demo.donorId,
                            displayName = if (demo.isAnonymous) "Anonymous Supporter" else demo.displayName,
                            avatar = demo.avatar,
                            geographicalScope = scope,
                            geographicalLocation = when (scope.lowercase()) {
                                "city" -> demo.city
                                "state" -> demo.state
                                else -> "All India"
                            },
                            rankingCategory = category,
                            rankingPeriod = period,
                            rank = 0,
                            eligibleBeneficiaryCount = scaledB,
                            eligibleAssistanceCount = scaledC,
                            eligibleAssistanceValue = scaledV,
                            isAnonymous = demo.isAnonymous,
                            state = demo.state,
                            city = demo.city
                        )
                    )
                }
            }
        }

        // Filter by Geographical Scope
        val scopeFiltered = when (scope.lowercase()) {
            "city" -> {
                val loc = selectedLocation ?: currentUserCity
                calculatedEntries.filter { it.city.equals(loc, ignoreCase = true) }
            }
            "state" -> {
                val loc = selectedLocation ?: currentUserState
                calculatedEntries.filter { it.state.equals(loc, ignoreCase = true) }
            }
            else -> calculatedEntries // National
        }

        // Sort by Category
        val sorted = when (category.lowercase()) {
            "beneficiaries", "most beneficiaries helped" -> {
                scopeFiltered.sortedWith(
                    compareByDescending<LeaderboardEntry> { it.eligibleBeneficiaryCount }
                        .thenByDescending { it.eligibleAssistanceCount }
                        .thenByDescending { it.eligibleAssistanceValue }
                )
            }
            "assistance", "most mutually confirmed assistance", "most mutually confirmed assistance records" -> {
                scopeFiltered.sortedWith(
                    compareByDescending<LeaderboardEntry> { it.eligibleAssistanceCount }
                        .thenByDescending { it.eligibleBeneficiaryCount }
                        .thenByDescending { it.eligibleAssistanceValue }
                )
            }
            "value", "highest mutually confirmed assistance value", "highest assistance value" -> {
                scopeFiltered.sortedWith(
                    compareByDescending<LeaderboardEntry> { it.eligibleAssistanceValue }
                        .thenByDescending { it.eligibleBeneficiaryCount }
                        .thenByDescending { it.eligibleAssistanceCount }
                )
            }
            else -> { // "champions"
                scopeFiltered.sortedWith(
                    compareByDescending<LeaderboardEntry> { (it.eligibleBeneficiaryCount * 15) + (it.eligibleAssistanceCount * 10) }
                        .thenByDescending { it.eligibleBeneficiaryCount }
                        .thenByDescending { it.eligibleAssistanceValue }
                )
            }
        }

        // Assign ranks (1-indexed)
        return sorted.mapIndexed { index, entry ->
            entry.copy(rank = index + 1)
        }
    }

    /**
     * Checks if an entry is eligible for Top 3 social sharing card generation.
     */
    fun isTop3Eligible(entry: LeaderboardEntry): Boolean {
        return entry.rank in 1..3
    }
}
