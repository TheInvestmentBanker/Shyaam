package com.example.ui.feature.main

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ads.AdManager
import com.example.data.repository.RemoteAssistanceRecordRepository
import com.example.ui.components.ShyaamWordmark
import com.example.ui.feature.activity.ActivityScreen
import com.example.ui.feature.discover.DiscoverScreen
import com.example.ui.feature.home.HomeScreen
import com.example.ui.feature.profile.ProfileScreen
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.viewmodels.ActivityViewModel
import com.example.ui.viewmodels.DiscoverViewModel
import com.example.ui.viewmodels.MainViewModel
import com.example.ui.viewmodels.ProfileViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    discoverViewModel: DiscoverViewModel,
    activityViewModel: ActivityViewModel,
    profileViewModel: ProfileViewModel,
    recordRepository: RemoteAssistanceRecordRepository,
    adManager: AdManager,
    onNavigateToRequestDetail: (String) -> Unit,
    onNavigateToCreateRequest: () -> Unit,
    onNavigateToLeaderboard: () -> Unit,
    onNavigateToLegal: (String) -> Unit,
    onNavigateToSafety: () -> Unit,
    onNavigateToAdmin: () -> Unit,
    onNavigateToLogin: () -> Unit,
    onNavigateToWelcome: () -> Unit = {},
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    var currentTab by remember { mutableIntStateOf(0) } // 0: Home, 1: Discover, 2: Activity, 3: Profile
    val activity = LocalContext.current as? Activity

    val currentUser by mainViewModel.currentUser.collectAsState()
    val unreadCount by mainViewModel.unreadNotificationsCount.collectAsState()
    val sessionNotice by mainViewModel.sessionNotice.collectAsState()
    val approvedRequests by discoverViewModel.approvedRequests.collectAsState()
    val isDiscoverLoading by discoverViewModel.isLoading.collectAsState()
    val discoverError by discoverViewModel.errorMessage.collectAsState()
    val contactRequests by activityViewModel.receivedContactRequests.collectAsState()
    val hallOfFame by recordRepository.getHallOfFame().collectAsState(initial = emptyList())
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(sessionNotice) {
        val msg = sessionNotice ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = "Sign In",
            duration = SnackbarDuration.Long
        )
        mainViewModel.dismissSessionNotice()
        if (result == SnackbarResult.ActionPerformed) {
            onNavigateToLogin()
        }
    }

    fun selectTab(targetTab: Int) {
        if (targetTab != currentTab) {
            currentTab = targetTab
            adManager.onEligibleTabSwitch(activity)
            when (targetTab) {
                0, 1 -> discoverViewModel.refresh()
                2 -> activityViewModel.refreshAll()
                3 -> profileViewModel.refreshProfileAndAchievements()
            }
        }
    }

    LaunchedEffect(Unit) {
        discoverViewModel.refresh()
        if (currentUser != null) {
            activityViewModel.refreshAll()
            profileViewModel.refreshProfileAndAchievements()
        }
    }

    Scaffold(
        modifier = modifier.testTag("main_screen"),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { ShyaamWordmark(showTagline = false) },
                actions = {
                    IconButton(
                        onClick = onNavigateToLeaderboard,
                        modifier = Modifier
                            .testTag("btn_top_leaderboard")
                            .size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = "Community Leaderboard",
                            tint = PrimaryForestGreen
                        )
                    }

                    IconButton(
                        onClick = { selectTab(2) },
                        modifier = Modifier
                            .testTag("btn_top_notifications")
                            .size(48.dp)
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadCount > 0) {
                                    Badge(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = Color.White
                                    ) {
                                        Text("$unreadCount")
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "Notifications",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        bottomBar = {
            NavigationBar(
                modifier = Modifier.testTag("bottom_nav_bar"),
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                NavigationBarItem(
                    selected = (currentTab == 0),
                    onClick = { selectTab(0) },
                    icon = { Icon(imageVector = Icons.Default.Home, contentDescription = "Home") },
                    label = { Text("Home", fontWeight = if (currentTab == 0) FontWeight.Bold else FontWeight.Normal) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PrimaryForestGreen,
                        selectedTextColor = PrimaryForestGreen,
                        indicatorColor = SecondaryMint
                    ),
                    modifier = Modifier.testTag("nav_item_home")
                )

                NavigationBarItem(
                    selected = (currentTab == 1),
                    onClick = { selectTab(1) },
                    icon = { Icon(imageVector = Icons.Default.Explore, contentDescription = "Discover") },
                    label = { Text("Discover", fontWeight = if (currentTab == 1) FontWeight.Bold else FontWeight.Normal) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PrimaryForestGreen,
                        selectedTextColor = PrimaryForestGreen,
                        indicatorColor = SecondaryMint
                    ),
                    modifier = Modifier.testTag("nav_item_discover")
                )

                NavigationBarItem(
                    selected = (currentTab == 2),
                    onClick = { selectTab(2) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (unreadCount > 0) {
                                    Badge(containerColor = MaterialTheme.colorScheme.error) {
                                        Text("$unreadCount")
                                    }
                                }
                            }
                        ) {
                            Icon(imageVector = Icons.Default.VolunteerActivism, contentDescription = "Activity")
                        }
                    },
                    label = { Text("Activity", fontWeight = if (currentTab == 2) FontWeight.Bold else FontWeight.Normal) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PrimaryForestGreen,
                        selectedTextColor = PrimaryForestGreen,
                        indicatorColor = SecondaryMint
                    ),
                    modifier = Modifier.testTag("nav_item_activity")
                )

                NavigationBarItem(
                    selected = (currentTab == 3),
                    onClick = { selectTab(3) },
                    icon = { Icon(imageVector = Icons.Default.Person, contentDescription = "Profile") },
                    label = { Text("Profile", fontWeight = if (currentTab == 3) FontWeight.Bold else FontWeight.Normal) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PrimaryForestGreen,
                        selectedTextColor = PrimaryForestGreen,
                        indicatorColor = SecondaryMint
                    ),
                    modifier = Modifier.testTag("nav_item_profile")
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (currentTab) {
                0 -> HomeScreen(
                    currentUser = currentUser,
                    allRequests = approvedRequests,
                    hallOfFameItems = hallOfFame,
                    contactRequests = contactRequests,
                    isLoading = isDiscoverLoading,
                    errorMessage = discoverError,
                    adManager = adManager,
                    onRefresh = { discoverViewModel.refresh() },
                    onNavigateToDiscover = { selectTab(1) },
                    onNavigateToRequestDetail = onNavigateToRequestDetail,
                    onNavigateToCreateRequest = {
                        if (currentUser == null) onNavigateToLogin() else onNavigateToCreateRequest()
                    },
                    onNavigateToActivity = { selectTab(2) },
                    onNavigateToLeaderboard = onNavigateToLeaderboard,
                    onNavigateToLogin = onNavigateToLogin
                )
                1 -> DiscoverScreen(
                    viewModel = discoverViewModel,
                    adManager = adManager,
                    onNavigateToRequestDetail = onNavigateToRequestDetail
                )
                2 -> ActivityScreen(
                    viewModel = activityViewModel,
                    isSignedIn = currentUser != null,
                    onNavigateToLogin = onNavigateToLogin,
                    onNavigateToRequestDetail = onNavigateToRequestDetail
                )
                3 -> ProfileScreen(
                    viewModel = profileViewModel,
                    currentUser = currentUser,
                    adManager = adManager,
                    onNavigateToLegal = onNavigateToLegal,
                    onNavigateToSafety = onNavigateToSafety,
                    onNavigateToAdmin = onNavigateToAdmin,
                    onNavigateToLeaderboard = onNavigateToLeaderboard,
                    onNavigateToLogin = onNavigateToLogin,
                    onNavigateToWelcome = onNavigateToWelcome,
                    onLogout = onLogout
                )
            }
        }
    }
}
