package com.example.di

import android.content.Context
import com.example.ads.AdManager
import com.example.data.local.database.AppDatabase
import com.example.data.local.preferences.UserPreferencesRepository
import com.example.data.remote.NetworkClient
import com.example.data.remote.ShyaamApiService
import com.example.data.remote.TokenStorage
import com.example.data.repository.*
import com.example.domain.repositories.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Production Dependency Container for Shyaam.
 * Wires the real REST API, JWT TokenStorage, Room offline cache, and centralized AdManager.
 * Zero dummy data or local seeding exists in production builds.
 */
class AppContainer(private val context: Context) {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase by lazy {
        AppDatabase.getInstance(context)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(context)
    }

    val tokenStorage: TokenStorage by lazy {
        TokenStorage(context)
    }

    val apiService: ShyaamApiService by lazy {
        NetworkClient.createApiService(tokenStorage)
    }

    val adManager: AdManager by lazy {
        AdManager(context.applicationContext)
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(
            api = apiService,
            tokenStorage = tokenStorage,
            userPrefsRepo = userPreferencesRepository,
            database = database
        )
    }

    val remoteUserRepository: RemoteUserRepository by lazy {
        RemoteUserRepository(apiService, database.userDao())
    }
    val userRepository: UserRepository get() = remoteUserRepository

    val remoteAssistanceRepository: RemoteAssistanceRepository by lazy {
        RemoteAssistanceRepository(apiService, database.assistanceRequestDao())
    }
    val assistanceRepository: AssistanceRepository get() = remoteAssistanceRepository

    val remoteContactRepository: RemoteContactRepository by lazy {
        RemoteContactRepository(apiService, database.contactRequestDao(), database.contactConsentDao())
    }
    val contactRepository: ContactRepository get() = remoteContactRepository

    val remoteAssistanceRecordRepository: RemoteAssistanceRecordRepository by lazy {
        RemoteAssistanceRecordRepository(apiService, database.assistanceRecordDao())
    }
    val assistanceRecordRepository: AssistanceRecordRepository get() = remoteAssistanceRecordRepository

    val remoteNotificationRepository: RemoteNotificationRepository by lazy {
        RemoteNotificationRepository(apiService, database.notificationDao())
    }
    val notificationRepository: NotificationRepository get() = remoteNotificationRepository

    val remoteModerationRepository: RemoteModerationRepository by lazy {
        RemoteModerationRepository(apiService, database.userReportDao(), database.auditEventDao())
    }
    val moderationRepository: ModerationRepository get() = remoteModerationRepository

    fun initializeAppServices() {
        adManager.registerProcessLifecycle()

        appScope.launch {
            tokenStorage.hydrate()
            // Sync remote ad feature flags (rewarded urgency boost stays OFF unless backend enables it)
            authRepository.fetchRemoteAdConfig().onSuccess { config ->
                adManager.updateRemoteConfig(config)
            }
            // Refresh authenticated user session if tokens exist
            if (!tokenStorage.getAccessTokenSync().isNullOrBlank()) {
                authRepository.refreshCurrentUser()
            }
        }

        // Handle refresh-token expiry cleanly by clearing local session
        appScope.launch {
            tokenStorage.sessionExpiredEvents.collect {
                authRepository.clearAllLocalSessionData()
            }
        }
    }
}
