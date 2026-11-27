package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.compose.rememberNavController
import com.example.data.local.preferences.ThemeSetting
import com.example.ui.navigation.ShyaamNavHost
import com.example.ui.theme.ShyaamTheme
import com.example.ui.viewmodels.ActivityViewModel
import com.example.ui.viewmodels.DiscoverViewModel
import com.example.ui.viewmodels.MainViewModel
import com.example.ui.viewmodels.ProfileViewModel
import com.example.ui.viewmodels.simpleViewModelFactory

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ShyaamApplication
        val container = app.container

        // Attach activity to centralized AdManager for UMP consent and lifecycle-aware App Open ads
        container.adManager.attachActivity(this)

        val mainViewModel = ViewModelProvider(
            this,
            simpleViewModelFactory {
                MainViewModel(
                    userPrefsRepo = container.userPreferencesRepository,
                    userRepo = container.userRepository,
                    notificationRepo = container.notificationRepository,
                    authRepo = container.authRepository,
                    tokenStorage = container.tokenStorage
                )
            }
        )[MainViewModel::class.java]

        val discoverViewModel = ViewModelProvider(
            this,
            simpleViewModelFactory {
                DiscoverViewModel(
                    assistanceRepo = container.remoteAssistanceRepository
                )
            }
        )[DiscoverViewModel::class.java]

        val activityViewModel = ViewModelProvider(
            this,
            simpleViewModelFactory {
                ActivityViewModel(
                    contactRepo = container.remoteContactRepository,
                    assistanceRecordRepo = container.remoteAssistanceRecordRepository,
                    notificationRepo = container.remoteNotificationRepository,
                    userPrefsRepo = container.userPreferencesRepository,
                    assistanceRepo = container.remoteAssistanceRepository
                )
            }
        )[ActivityViewModel::class.java]

        val profileViewModel = ViewModelProvider(
            this,
            simpleViewModelFactory {
                ProfileViewModel(
                    userPrefsRepo = container.userPreferencesRepository,
                    userRepo = container.userRepository,
                    authRepo = container.authRepository,
                    recordRepo = container.remoteAssistanceRecordRepository
                )
            }
        )[ProfileViewModel::class.java]

        setContent {
            val preferences by mainViewModel.preferences.collectAsState()
            val isDark = when (preferences.themeSetting) {
                ThemeSetting.SYSTEM -> isSystemInDarkTheme()
                ThemeSetting.LIGHT -> false
                ThemeSetting.DARK -> true
            }

            ShyaamTheme(darkTheme = isDark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    ShyaamNavHost(
                        navController = navController,
                        container = container,
                        mainViewModel = mainViewModel,
                        discoverViewModel = discoverViewModel,
                        activityViewModel = activityViewModel,
                        profileViewModel = profileViewModel
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as? ShyaamApplication ?: return
        app.container.refreshRemoteAdConfigIfStale()
    }
}
