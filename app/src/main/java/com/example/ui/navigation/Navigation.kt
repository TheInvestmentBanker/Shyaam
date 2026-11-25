package com.example.ui.navigation

sealed class Screen(val route: String) {
    object Splash : Screen("splash")
    object Welcome : Screen("welcome")
    object Login : Screen("login")
    object Register : Screen("register")

    // Main bottom navigation tabs
    object Main : Screen("main")
    object HomeTab : Screen("home_tab")
    object DiscoverTab : Screen("discover_tab")
    object ActivityTab : Screen("activity_tab")
    object ProfileTab : Screen("profile_tab")

    // Sub-screens
    object RequestDetail : Screen("request_detail/{requestId}") {
        fun createRoute(requestId: String) = "request_detail/$requestId"
    }
    object CreateRequest : Screen("create_request")
    object Leaderboard : Screen("leaderboard")
    object LegalCenter : Screen("legal_center/{section}") {
        fun createRoute(section: String = "general") = "legal_center/$section"
    }
    object SafetyCenter : Screen("safety_center")
    object AdminDashboard : Screen("admin_dashboard")
}
