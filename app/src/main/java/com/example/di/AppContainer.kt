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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Production Dependency Container for Shyaam.
 * Wires the real REST API, JWT TokenStorage, Room offline cache, and centralized AdManager.
 * Zero dummy data or local seeding exists in production builds.
 */
class AppContainer(private val context: Context) {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastAdConfigSyncMs = AtomicLong(0L)

    private val _isSessionInitialized = MutableStateFlow(false)
    val isSessionInitialized: StateFlow<Boolean> = _isSessionInitialized.asStateFlow()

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
            try {
                tokenStorage.hydrate()
                // If encrypted tokens exist, validate/restore session with backend
                if (!tokenStorage.getAccessTokenSync().isNullOrBlank()) {
                    authRepository.refreshCurrentUser()
                }
            } finally {
                _isSessionInitialized.value = true
            }
        }

        // Sync remote ad feature flags independently (liveAds & rewardedUrgencyBoost stay OFF unless enabled server-side)
        refreshRemoteAdConfigIfStale(minIntervalMs = 0L)

        // Handle refresh-token expiry or fail-closed token errors cleanly by clearing local session
        appScope.launch {
            tokenStorage.sessionExpiredEvents.collect {
                authRepository.clearAllLocalSessionData()
            }
        }
    }

    /**
     * Fetches the latest AdMob remote feature flags & frequency caps from GET /v1/ads/config
     * at most once per [minIntervalMs] so Admin Web Ad Control Centre changes reach active Android clients.
     */
    fun refreshRemoteAdConfigIfStale(minIntervalMs: Long = 120_000L) {
        val now = System.currentTimeMillis()
        val last = lastAdConfigSyncMs.get()
        if (minIntervalMs > 0L && (now - last) < minIntervalMs) return
        if (!lastAdConfigSyncMs.compareAndSet(last, now)) return

        appScope.launch {
            authRepository.fetchRemoteAdConfig().onSuccess { config ->
                adManager.updateRemoteConfig(config)
            }.onFailure {
                // Allow retry on next resume if network was unavailable
                lastAdConfigSyncMs.compareAndSet(now, last)
            }
        }
    }
}
