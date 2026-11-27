package com.example.ui.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.ads.FeedAdPlacer
import com.example.ads.FeedSlot
import com.example.ads.ShyaamBannerAdSlot
import com.example.ads.ShyaamNativeAdCard
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.ContactRequest
import com.example.domain.model.ContactRequestStatus
import com.example.domain.model.HallOfFameItem
import com.example.domain.model.ModerationStatus
import com.example.domain.model.UrgencyTier
import com.example.domain.model.User
import com.example.ui.components.AssistanceCard
import com.example.ui.components.CommunityHallOfFameSection
import com.example.ui.components.SafetyBanner
import com.example.ui.theme.PrimaryActionGreen
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.PrimaryNaturalGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SoftBorder
import com.example.ui.theme.StatusSuccess

@Composable
fun HomeScreen(
    currentUser: User?,
    allRequests: List<AssistanceRequest>,
    hallOfFameItems: List<HallOfFameItem>,
    contactRequests: List<ContactRequest>,
    isLoading: Boolean,
    errorMessage: String?,
    adManager: AdManager,
    onRefresh: () -> Unit,
    onNavigateToDiscover: () -> Unit,
    onNavigateToRequestDetail: (String) -> Unit,
    onNavigateToCreateRequest: () -> Unit,
    onNavigateToActivity: () -> Unit,
    onNavigateToLeaderboard: () -> Unit,
    onNavigateToLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val adConfig by adManager.remoteConfig.collectAsState()

    val openStatuses = remember {
        setOf(
            AssistanceStatus.AVAILABLE,
            AssistanceStatus.CONTACT_REQUESTED,
            AssistanceStatus.CONNECTED,
            AssistanceStatus.ASSISTANCE_IN_PROGRESS,
            AssistanceStatus.HELP_REPORTED
        )
    }

    val availableRequests = remember(allRequests) {
        allRequests.filter {
            it.moderationStatus == ModerationStatus.APPROVED && it.assistanceStatus in openStatuses
        }
            .sortedWith(compareByDescending<AssistanceRequest> { it.urgencyScore }.thenBy { it.dueDate })
    }
    val urgentRequests = remember(availableRequests) {
        availableRequests.filter {
            it.urgencyTier == UrgencyTier.CRITICAL || it.urgencyTier == UrgencyTier.URGENT || it.isUrgent
        }
    }
    val completedRequests = remember(allRequests) {
        allRequests.filter {
            it.assistanceStatus == AssistanceStatus.MUTUALLY_CONFIRMED ||
                it.assistanceStatus == AssistanceStatus.DOCUMENTED
        }
    }
    val myRequests = remember(allRequests, currentUser) {
        if (currentUser == null) emptyList()
        else allRequests.filter { it.beneficiaryId == currentUser.id }
    }
    val pendingOffers = remember(contactRequests, currentUser) {
        if (currentUser == null) emptyList()
        else contactRequests.filter {
            it.beneficiaryId == currentUser.id && it.status == ContactRequestStatus.PENDING
        }
    }

    val feedRequests = remember(urgentRequests, availableRequests) {
        if (urgentRequests.isNotEmpty()) urgentRequests else availableRequests
    }
    val feedSlots = remember(feedRequests, adConfig.nativeFeedEnabled, adConfig.nativeAdEveryNOrganicCards) {
        FeedAdPlacer.buildFeedSlots(
            requests = feedRequests,
            nativeAdsEnabled = adConfig.nativeFeedEnabled,
            everyNOrganicCards = adConfig.nativeAdEveryNOrganicCards
        )
    }

    LazyColumn(
        modifier = modifier
            .testTag("home_screen")
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }

        // Welcome & Unified Action Card (every user can help OR request assistance)
        item {
            Card(
                modifier = Modifier
                    .testTag("home_welcome_card")
                    .fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SoftBorder),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (currentUser != null) "Namaste, ${currentUser.displayName.ifBlank { currentUser.fullName }}" else "Namaste, Friend",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = PrimaryNaturalGreen,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("btn_home_refresh")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh requests",
                                tint = PrimaryForestGreen
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Connect directly to settle genuine institutional bills — zero platform fees, zero money custody.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SecondaryText,
                        lineHeight = 20.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = onNavigateToDiscover,
                        modifier = Modifier
                            .testTag("btn_find_someone_to_help")
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PrimaryActionGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Find Someone to Help", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = onNavigateToCreateRequest,
                        modifier = Modifier
                            .testTag("btn_create_assistance_request")
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, PrimaryForestGreen)
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = PrimaryForestGreen)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Request Assistance for a Bill", color = PrimaryForestGreen, fontWeight = FontWeight.SemiBold)
                    }

                    if (currentUser == null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(
                            onClick = onNavigateToLogin,
                            modifier = Modifier
                                .testTag("btn_home_sign_in")
                                .fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Default.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sign in or create an account to offer or request help")
                        }
                    }
                }
            }
        }

        // Loading indicator when fetching live backend data
        if (isLoading) {
            item {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PrimaryActionGreen
                )
            }
        }

        // Real network / backend error card with Retry
        if (errorMessage != null) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_error_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = onRefresh) {
                            Text("Retry", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Pending contact offers banner for signed-in users who have received offers
        if (pendingOffers.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .testTag("card_pending_offers")
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.5f)),
                    border = BorderStroke(1.dp, PrimaryForestGreen)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${pendingOffers.size} Pending Help Offer${if (pendingOffers.size > 1) "s" else ""}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryForestGreen
                            )
                            Text(
                                text = "Supporters have requested to contact you. Accept to share your preferred channel.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = onNavigateToActivity,
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("View", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Community Hall of Fame — strictly real server-computed champions (never fake/demo)
        if (hallOfFameItems.isNotEmpty()) {
            item {
                CommunityHallOfFameSection(
                    items = hallOfFameItems,
                    onExploreLeaderboard = onNavigateToLeaderboard
                )
            }
        }

        // Live Statistics Row (derived strictly from real server records)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    title = "Open",
                    value = "${availableRequests.size}",
                    subtitle = "Need Help",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = "Urgent",
                    value = "${urgentRequests.size}",
                    subtitle = "Due Soon",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = "Confirmed",
                    value = "${completedRequests.size}",
                    subtitle = "Settled",
                    color = StatusSuccess,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // User's own active requests (if signed in and they have created any)
        if (myRequests.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "My Assistance Requests",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${myRequests.size} Submitted",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(myRequests.take(3), key = { "my_${it.id}" }) { req ->
                AssistanceCard(
                    request = req,
                    onClick = { onNavigateToRequestDetail(req.id) }
                )
            }
        }

        // Urgent / Priority Assistance Opportunities Feed
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (urgentRequests.isNotEmpty()) "Urgent Assistance Opportunities" else "Recent Assistance Requests",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Text(
                    text = "See All",
                    style = MaterialTheme.typography.labelMedium.copy(color = PrimaryForestGreen, fontWeight = FontWeight.Bold),
                    modifier = Modifier.clickable { onNavigateToDiscover() }
                )
            }
        }

        if (feedSlots.isEmpty() && !isLoading) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_empty_feed_card"),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, SoftBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No open assistance requests yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PrimaryNaturalGreen
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Real verified community requests will appear here as soon as members submit them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryText,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(
                items = feedSlots,
                key = { slot ->
                    when (slot) {
                        is FeedSlot.OrganicRequest -> "home_req_${slot.request.id}"
                        is FeedSlot.NativeAdSlot -> "home_${slot.slotKey}"
                    }
                }
            ) { slot ->
                when (slot) {
                    is FeedSlot.OrganicRequest -> {
                        AssistanceCard(
                            request = slot.request,
                            onClick = { onNavigateToRequestDetail(slot.request.id) }
                        )
                    }
                    is FeedSlot.NativeAdSlot -> {
                        ShyaamNativeAdCard(adManager = adManager)
                    }
                }
            }
        }

        // Restrained banner slot in Home
        item {
            ShyaamBannerAdSlot(adManager = adManager)
        }

        item {
            SafetyBanner()
        }

        item {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun StatCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    color: Color = PrimaryForestGreen
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(text = title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, color = color))
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
