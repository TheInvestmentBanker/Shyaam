package com.example.ui.feature.leaderboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.ads.ShyaamBannerAdSlot
import com.example.domain.model.LeaderboardEntry
import com.example.ui.components.ShareAchievementDialog
import com.example.ui.theme.FreshGreenAccent
import com.example.ui.theme.PrimaryActionGreen
import com.example.ui.theme.PrimaryNaturalGreen
import com.example.ui.theme.PureWhiteSurface
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SoftBorder
import com.example.ui.theme.SoftMint
import com.example.ui.theme.WarmWhiteBackground
import com.example.ui.viewmodels.LeaderboardViewModel
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardScreen(
    viewModel: LeaderboardViewModel,
    adManager: AdManager,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entries by viewModel.leaderboardEntries.collectAsState()
    val scope by viewModel.scope.collectAsState()
    val category by viewModel.category.collectAsState()
    val period by viewModel.period.collectAsState()
    val preferences by viewModel.preferences.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    var shareTargetEntry by remember { mutableStateOf<LeaderboardEntry?>(null) }

    val geoTabs = listOf("City", "State", "National")

    var selectedCity by remember { mutableStateOf("Chandigarh") }
    var selectedState by remember { mutableStateOf("Punjab") }

    val cities = listOf("Bengaluru", "Chandigarh", "Chennai", "Delhi", "Hyderabad", "Jaipur", "Kolkata", "Lucknow", "Ludhiana", "Mumbai", "Pune")
    val states = listOf("Delhi", "Gujarat", "Karnataka", "Kerala", "Maharashtra", "Punjab", "Rajasthan", "Tamil Nadu", "Telangana", "Uttar Pradesh", "West Bengal")

    val timePeriods = listOf("All time", "This month", "This week", "Today")

    val categories = listOf(
        "Champions",
        "Most beneficiaries helped",
        "Most mutually confirmed assistance records",
        "Highest mutually confirmed assistance value"
    )

    val currentTabIndex = when {
        scope.startsWith("City", ignoreCase = true) -> 0
        scope.startsWith("State", ignoreCase = true) -> 1
        else -> 2
    }

    val top3 = entries.filter { it.rank in 1..3 }
    val remainingEntries = entries.filter { it.rank > 3 }
    val currentUserEntry = entries.find { it.donorId == preferences.currentUserId }

    Scaffold(
        modifier = modifier.testTag("leaderboard_screen"),
        containerColor = WarmWhiteBackground,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Community Leaderboard",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = PrimaryNaturalGreen
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("btn_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = PrimaryNaturalGreen
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::refresh,
                        modifier = Modifier.testTag("btn_leaderboard_refresh")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh leaderboard",
                            tint = PrimaryNaturalGreen
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WarmWhiteBackground)
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Reserved fixed-height Banner Ad slot (Shyaam_Leaderboard_Banner)
                ShyaamBannerAdSlot(
                    adManager = adManager,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                // Pinned Current User Ranking Card if ranked
                if (currentUserEntry != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pinned_user_ranking"),
                    color = PureWhiteSurface,
                    shadowElevation = 8.dp,
                    border = androidx.compose.foundation.BorderStroke(1.dp, SoftBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(PrimaryActionGreen),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#${currentUserEntry.rank}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Your Standing (${currentUserEntry.geographicalScope})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SecondaryText
                                )
                                Text(
                                    text = "${currentUserEntry.beneficiariesHelped} families helped • ${currentUserEntry.completedCount} confirmed",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PrimaryNaturalGreen
                                )
                            }
                        }

                        if (currentUserEntry.rank in 1..3) {
                            Button(
                                onClick = { shareTargetEntry = currentUserEntry },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PrimaryActionGreen,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .height(36.dp)
                                    .testTag("btn_share_my_rank")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Share", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))

            // Geographic Scope TabRow (City, State, National)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = PureWhiteSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, SoftBorder)
            ) {
                TabRow(
                    selectedTabIndex = currentTabIndex,
                    containerColor = Color.Transparent,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[currentTabIndex]),
                            color = PrimaryActionGreen,
                            height = 3.dp
                        )
                    },
                    divider = {}
                ) {
                    geoTabs.forEachIndexed { index, tabTitle ->
                        val isSelected = currentTabIndex == index
                        Tab(
                            selected = isSelected,
                            onClick = {
                                when (index) {
                                    0 -> {
                                        viewModel.setScope("City")
                                        viewModel.setLocation(selectedCity)
                                    }
                                    1 -> {
                                        viewModel.setScope("State")
                                        viewModel.setLocation(selectedState)
                                    }
                                    else -> {
                                        viewModel.setScope("National")
                                        viewModel.setLocation(null)
                                    }
                                }
                            },
                            text = {
                                Text(
                                    text = tabTitle,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) PrimaryNaturalGreen else SecondaryText
                                )
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Contextual City / State Sub-Filters
            if (currentTabIndex == 0) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(cities) { c ->
                        val isCurrent = selectedCity.equals(c, ignoreCase = true)
                        FilterChip(
                            selected = isCurrent,
                            onClick = {
                                selectedCity = c
                                viewModel.setLocation(c)
                            },
                            label = { Text(c, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftMint,
                                selectedLabelColor = PrimaryNaturalGreen
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            } else if (currentTabIndex == 1) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(states) { st ->
                        val isCurrent = selectedState.equals(st, ignoreCase = true)
                        FilterChip(
                            selected = isCurrent,
                            onClick = {
                                selectedState = st
                                viewModel.setLocation(st)
                            },
                            label = { Text(st, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftMint,
                                selectedLabelColor = PrimaryNaturalGreen
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Time Period Filters (Part 3)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(timePeriods) { p ->
                    val isSelected = period.equals(p, ignoreCase = true)
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.setPeriod(p) },
                        label = { Text(p, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PrimaryNaturalGreen,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 4 Ranking Categories Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(categories) { cat ->
                    val isSelected = category.equals(cat, ignoreCase = true)
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.setCategory(cat) },
                        label = {
                            Text(
                                text = when (cat) {
                                    "Most beneficiaries helped" -> "Families Helped"
                                    "Most mutually confirmed assistance records" -> "Confirmed Records"
                                    "Highest mutually confirmed assistance value" -> "Confirmed Value"
                                    else -> "Champions"
                                },
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PrimaryActionGreen,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Compliance & Privacy Disclosure Notice
            Card(
                colors = CardDefaults.cardColors(containerColor = SoftMint.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, SoftBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = PrimaryActionGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Only mutually confirmed direct assistance counts. Beneficiary identities remain strictly private.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = SecondaryText
                    )
                }
            }

            if (isLoading) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PrimaryActionGreen
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Main Content Area
            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = null,
                            tint = SoftBorder,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No confirmed assistance records yet for this period.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SecondaryText,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Top 3 Podium Presentation
                    if (top3.isNotEmpty()) {
                        item {
                            Top3PodiumView(
                                top3 = top3,
                                onShareAchievement = { shareTargetEntry = it }
                            )
                        }
                    }

                    // Remaining Rankings (#4+)
                    if (remainingEntries.isNotEmpty()) {
                        item {
                            Text(
                                text = "Other Standings",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryNaturalGreen,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        items(remainingEntries) { entry ->
                            LeaderboardCard(
                                entry = entry,
                                activeCategory = category,
                                onShareAchievement = { shareTargetEntry = it }
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(60.dp))
                    }
                }
            }
        }
    }

    // Social Share Achievement Dialog
    shareTargetEntry?.let { entry ->
        ShareAchievementDialog(
            entry = entry,
            onDismiss = { shareTargetEntry = null }
        )
    }
}

/**
 * Visual Podium Presentation for Top 3 Donors:
 * #2 on Left (Silver), #1 in Center (Gold, elevated), #3 on Right (Bronze)
 */
@Composable
fun Top3PodiumView(
    top3: List<LeaderboardEntry>,
    onShareAchievement: (LeaderboardEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val rank1 = top3.find { it.rank == 1 }
    val rank2 = top3.find { it.rank == 2 }
    val rank3 = top3.find { it.rank == 3 }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("top3_podium"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PureWhiteSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, SoftBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.EmojiEvents,
                    contentDescription = null,
                    tint = Color(0xFFD99B35),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Top 3 Community Champions",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryNaturalGreen
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 3-Column Podium Display
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                // #2 (Left)
                PodiumColumn(
                    entry = rank2,
                    rank = 2,
                    podiumColor = Color(0xFF8E9DA2),
                    podiumHeight = 90.dp,
                    onShare = { rank2?.let(onShareAchievement) },
                    modifier = Modifier.weight(1f)
                )

                // #1 (Center, Elevated)
                PodiumColumn(
                    entry = rank1,
                    rank = 1,
                    podiumColor = Color(0xFFD99B35),
                    podiumHeight = 120.dp,
                    onShare = { rank1?.let(onShareAchievement) },
                    modifier = Modifier.weight(1.15f)
                )

                // #3 (Right)
                PodiumColumn(
                    entry = rank3,
                    rank = 3,
                    podiumColor = Color(0xFFB87333),
                    podiumHeight = 75.dp,
                    onShare = { rank3?.let(onShareAchievement) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun PodiumColumn(
    entry: LeaderboardEntry?,
    rank: Int,
    podiumColor: Color,
    podiumHeight: androidx.compose.ui.unit.Dp,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (entry == null) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(SoftMint),
                contentAlignment = Alignment.Center
            ) {
                Text("#$rank", color = SecondaryText)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .height(podiumHeight)
                    .background(SoftBorder, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
            )
        }
        return
    }

    val initials = if (entry.isAnonymous) "AS" else {
        entry.displayName
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .map { it.first().uppercaseChar() }
            .joinToString("")
            .ifEmpty { "S" }
    }

    Column(
        modifier = modifier.testTag("podium_rank_$rank"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Crown for Rank 1
        if (rank == 1) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "First Place",
                tint = Color(0xFFD99B35),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
        }

        // Avatar
        Box(
            modifier = Modifier
                .size(if (rank == 1) 50.dp else 42.dp)
                .clip(CircleShape)
                .background(if (entry.isAnonymous) SoftBorder else SoftMint)
                .border(2.dp, podiumColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (entry.isAnonymous) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Anonymous Supporter",
                    tint = PrimaryNaturalGreen,
                    modifier = Modifier.size(if (rank == 1) 26.dp else 22.dp)
                )
            } else {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryNaturalGreen
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Donor Name
        Text(
            text = if (entry.isAnonymous) "Anonymous" else entry.displayName.split(" ").firstOrNull() ?: entry.displayName,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (rank == 1) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = if (rank == 1) 12.sp else 11.sp
            ),
            color = PrimaryNaturalGreen,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Impact metric
        Text(
            text = "${entry.beneficiariesHelped} helped",
            style = MaterialTheme.typography.labelSmall,
            color = SecondaryText,
            fontSize = 10.sp
        )

        Spacer(modifier = Modifier.height(4.dp))

        // Share Achievement Button for Top 3
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onShare)
                .testTag("btn_share_top3_$rank"),
            color = SoftMint
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "Share",
                    tint = PrimaryActionGreen,
                    modifier = Modifier.size(10.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "Share",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryActionGreen,
                    fontSize = 10.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Podium Block
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(podiumHeight)
                .background(
                    podiumColor.copy(alpha = 0.2f),
                    RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
                )
                .border(
                    1.dp,
                    podiumColor.copy(alpha = 0.5f),
                    RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = podiumColor
                    )
                )
            }
        }
    }
}

@Composable
fun LeaderboardCard(
    entry: LeaderboardEntry,
    activeCategory: String,
    onShareAchievement: (LeaderboardEntry) -> Unit
) {
    val initials = if (entry.isAnonymous) {
        "AS"
    } else {
        entry.displayName
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .map { it.first().uppercaseChar() }
            .joinToString("")
            .ifEmpty { "S" }
    }

    Card(
        modifier = Modifier
            .testTag("leaderboard_item_${entry.rank}")
            .fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = PureWhiteSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, SoftBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Rank indicator
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(SoftMint),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#${entry.rank}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = PrimaryNaturalGreen
                    )
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Avatar circle
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (entry.isAnonymous) SoftBorder else SoftMint)
                    .border(1.dp, SoftBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (entry.isAnonymous) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Anonymous Supporter",
                        tint = PrimaryNaturalGreen,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PrimaryNaturalGreen
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Details
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (entry.isAnonymous) "Anonymous Supporter" else entry.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    ),
                    color = PrimaryNaturalGreen
                )
                Text(
                    text = "${entry.city}, ${entry.state}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = SecondaryText
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${entry.beneficiariesHelped} helped • ${entry.completedCount} confirmed",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = FreshGreenAccent
                )
            }

            // Score tag
            Column(horizontalAlignment = Alignment.End) {
                val scoreText = when {
                    activeCategory.contains("Beneficiar", ignoreCase = true) ->
                        "${entry.beneficiariesHelped} Helped"
                    activeCategory.contains("Confirm", ignoreCase = true) ->
                        "${entry.completedCount} Confirmed"
                    activeCategory.contains("Value", ignoreCase = true) -> {
                        val fmt = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
                        fmt.format(entry.confirmedAmount).substringBefore(".")
                    }
                    else ->
                        "${entry.championScore} pts"
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SoftMint
                ) {
                    Text(
                        text = scoreText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = PrimaryActionGreen
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
