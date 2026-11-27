package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.di.AppContainer
import com.example.domain.model.UserRole
import com.example.ui.feature.admin.AdminDashboardScreen
import com.example.ui.feature.auth.LoginScreen
import com.example.ui.feature.auth.RegisterScreen
import com.example.ui.feature.auth.SplashScreen
import com.example.ui.feature.auth.WelcomeScreen
import com.example.ui.feature.beneficiary.CreateRequestScreen
import com.example.ui.feature.discover.AssistanceDetailScreen
import com.example.ui.feature.leaderboard.LeaderboardScreen
import com.example.ui.feature.legal.LegalCenterScreen
import com.example.ui.feature.main.MainScreen
import com.example.ui.viewmodels.*

@Composable
fun ShyaamNavHost(
    navController: NavHostController,
    container: AppContainer,
    mainViewModel: MainViewModel,
    discoverViewModel: DiscoverViewModel,
    activityViewModel: ActivityViewModel,
    profileViewModel: ProfileViewModel,
    modifier: Modifier = Modifier
) {
    val currentUser by mainViewModel.currentUser.collectAsState()
    val isSessionInitialized by container.isSessionInitialized.collectAsState()

    NavHost(
        navController = navController,
        startDestination = Screen.Splash.route,
        modifier = modifier
    ) {
        // Splash
        composable(Screen.Splash.route) {
            SplashScreen(
                isSessionInitialized = isSessionInitialized,
                onSplashFinished = {
                    val prefs = mainViewModel.preferences.value
                    if (prefs.hasCompletedWelcome || prefs.isLoggedIn) {
                        navController.navigate(Screen.Main.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                    } else {
                        navController.navigate(Screen.Welcome.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                    }
                }
            )
        }

        // Welcome
        composable(Screen.Welcome.route) {
            WelcomeScreen(
                onExploreClick = {
                    mainViewModel.markWelcomeCompleted()
                    navController.navigate(Screen.Main.route) {
                        popUpTo(Screen.Welcome.route) { inclusive = true }
                    }
                },
                onLoginClick = { navController.navigate(Screen.Login.route) },
                onRegisterClick = { navController.navigate(Screen.Register.route) }
            )
        }

        // Login
        composable(Screen.Login.route) {
            LoginScreen(
                authRepository = container.authRepository,
                adManager = container.adManager,
                onLoginSuccess = {
                    discoverViewModel.refresh()
                    activityViewModel.refreshAll()
                    profileViewModel.refreshProfileAndAchievements()
                    navController.navigate(Screen.Main.route) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigateBack = { navController.popBackStack() },
                onRegisterClick = {
                    navController.navigate(Screen.Register.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                }
            )
        }

        // Register
        composable(Screen.Register.route) {
            RegisterScreen(
                authRepository = container.authRepository,
                adManager = container.adManager,
                onRegisterSuccess = {
                    discoverViewModel.refresh()
                    activityViewModel.refreshAll()
                    profileViewModel.refreshProfileAndAchievements()
                    navController.navigate(Screen.Main.route) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onLoginClick = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Register.route) { inclusive = true }
                    }
                }
            )
        }

        // Main Dashboard
        composable(Screen.Main.route) {
            MainScreen(
                mainViewModel = mainViewModel,
                discoverViewModel = discoverViewModel,
                activityViewModel = activityViewModel,
                profileViewModel = profileViewModel,
                recordRepository = container.remoteAssistanceRecordRepository,
                adManager = container.adManager,
                onNavigateToRequestDetail = { id ->
                    navController.navigate(Screen.RequestDetail.createRoute(id))
                },
                onNavigateToCreateRequest = {
                    navController.navigate(Screen.CreateRequest.route)
                },
                onNavigateToLeaderboard = {
                    navController.navigate(Screen.Leaderboard.route)
                },
                onNavigateToLegal = { section ->
                    navController.navigate(Screen.LegalCenter.createRoute(section))
                },
                onNavigateToSafety = {
                    navController.navigate(Screen.LegalCenter.createRoute("safety"))
                },
                onNavigateToAdmin = {
                    val isAdmin = currentUser?.userRoles?.contains(UserRole.ADMIN) == true
                    if (isAdmin) {
                        navController.navigate(Screen.AdminDashboard.route)
                    }
                },
                onNavigateToLogin = {
                    navController.navigate(Screen.Login.route)
                },
                onNavigateToWelcome = {
                    navController.navigate(Screen.Welcome.route)
                },
                onLogout = {
                    mainViewModel.logout {
                        navController.navigate(Screen.Welcome.route) {
                            popUpTo(0) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
            )
        }

        // Request Detail Screen (scoped to NavBackStackEntry lifecycle)
        composable(
            route = Screen.RequestDetail.route,
            arguments = listOf(navArgument("requestId") { type = NavType.StringType })
        ) { backStackEntry ->
            val requestId = backStackEntry.arguments?.getString("requestId") ?: ""
            val detailViewModel = ViewModelProvider(
                backStackEntry,
                simpleViewModelFactory {
                    RequestDetailViewModel(
                        requestId = requestId,
                        assistanceRepo = container.remoteAssistanceRepository,
                        contactRepo = container.remoteContactRepository,
                        moderationRepo = container.remoteModerationRepository,
                        userPrefsRepo = container.userPreferencesRepository,
                        userRepo = container.userRepository
                    )
                }
            )["detail_$requestId", RequestDetailViewModel::class.java]
            AssistanceDetailScreen(
                viewModel = detailViewModel,
                currentUser = currentUser,
                adManager = container.adManager,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToLogin = { navController.navigate(Screen.Login.route) }
            )
        }

        // Create Request Screen (scoped to NavBackStackEntry lifecycle)
        composable(Screen.CreateRequest.route) { backStackEntry ->
            val createViewModel = ViewModelProvider(
                backStackEntry,
                simpleViewModelFactory {
                    CreateRequestViewModel(
                        assistanceRepo = container.remoteAssistanceRepository,
                        userPrefsRepo = container.userPreferencesRepository,
                        userRepo = container.userRepository
                    )
                }
            )[CreateRequestViewModel::class.java]
            CreateRequestScreen(
                viewModel = createViewModel,
                currentUserId = currentUser?.id.orEmpty(),
                adManager = container.adManager,
                onNavigateBack = { navController.popBackStack() },
                onFinishAndGoHome = {
                    discoverViewModel.refresh()
                    activityViewModel.refreshAll()
                    navController.popBackStack()
                }
            )
        }

        // Leaderboard Screen (scoped to NavBackStackEntry lifecycle)
        composable(Screen.Leaderboard.route) { backStackEntry ->
            val leaderboardViewModel = ViewModelProvider(
                backStackEntry,
                simpleViewModelFactory {
                    LeaderboardViewModel(
                        assistanceRecordRepo = container.remoteAssistanceRecordRepository,
                        userPrefsRepo = container.userPreferencesRepository
                    )
                }
            )[LeaderboardViewModel::class.java]
            LeaderboardScreen(
                viewModel = leaderboardViewModel,
                adManager = container.adManager,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Legal Center Screen
        composable(
            route = Screen.LegalCenter.route,
            arguments = listOf(navArgument("section") { type = NavType.StringType; defaultValue = "terms" })
        ) { backStackEntry ->
            val section = backStackEntry.arguments?.getString("section") ?: "terms"
            LegalCenterScreen(
                initialSection = section,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Admin Dashboard Screen (strictly gated behind server-verified admin role & NavBackStackEntry lifecycle)
        composable(Screen.AdminDashboard.route) { backStackEntry ->
            val adminViewModel = ViewModelProvider(
                backStackEntry,
                simpleViewModelFactory {
                    AdminDashboardViewModel(
                        moderationRepo = container.remoteModerationRepository,
                        assistanceRepo = container.remoteAssistanceRepository,
                        userRepo = container.remoteUserRepository,
                        authRepo = container.authRepository
                    )
                }
            )[AdminDashboardViewModel::class.java]
            AdminDashboardScreen(
                viewModel = adminViewModel,
                adManager = container.adManager,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
