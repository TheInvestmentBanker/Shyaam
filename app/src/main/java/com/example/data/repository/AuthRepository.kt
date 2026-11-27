package com.example.data.repository

import com.example.data.local.database.AppDatabase
import com.example.data.local.mappers.toEntity
import com.example.data.local.preferences.UserPreferencesRepository
import com.example.data.remote.*
import com.example.domain.model.PublicVisibility
import com.example.domain.model.RecognitionPreferenceType
import com.example.domain.model.RemoteAdConfig
import com.example.domain.model.User
import com.example.domain.model.UserRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class AuthRepository(
    private val api: ShyaamApiService,
    private val tokenStorage: TokenStorage,
    private val userPrefsRepo: UserPreferencesRepository,
    private val database: AppDatabase
) {
    suspend fun register(
        fullName: String,
        displayName: String?,
        email: String,
        mobileNumber: String,
        password: String,
        city: String,
        state: String
    ): Result<User> = withContext(Dispatchers.IO) {
        try {
            val response = api.register(
                RegisterBody(
                    email = email.trim(),
                    mobileNumber = mobileNumber.trim(),
                    password = password,
                    fullName = fullName.trim(),
                    displayName = displayName?.trim()?.takeIf { it.isNotBlank() },
                    city = city.trim(),
                    state = state.trim(),
                    acceptedTerms = true
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null) {
                persistSession(body)
                Result.success(body.user.toDomain())
            } else {
                val msg = NetworkClient.parseApiError(
                    response.errorBody()?.string(),
                    "Registration failed (HTTP ${response.code()})."
                )
                Result.failure(Exception(msg))
            }
        } catch (e: TokenStorageSecurityException) {
            Result.failure(Exception(e.message ?: "Unable to securely store your session on this device."))
        } catch (e: IOException) {
            Result.failure(Exception("Cannot reach Shyaam servers. Please check your internet connection and try again."))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Unable to register right now."))
        }
    }

    suspend fun login(email: String, password: String): Result<User> = withContext(Dispatchers.IO) {
        try {
            val response = api.login(LoginBody(email = email.trim(), password = password))
            val body = response.body()
            if (response.isSuccessful && body != null) {
                persistSession(body)
                Result.success(body.user.toDomain())
            } else {
                val msg = NetworkClient.parseApiError(
                    response.errorBody()?.string(),
                    "Invalid email or password."
                )
                Result.failure(Exception(msg))
            }
        } catch (e: TokenStorageSecurityException) {
            Result.failure(Exception(e.message ?: "Unable to securely store your session on this device."))
        } catch (e: IOException) {
            Result.failure(Exception("Cannot reach Shyaam servers. Please check your internet connection."))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Sign-in failed."))
        }
    }

    suspend fun refreshCurrentUser(): Result<User> = withContext(Dispatchers.IO) {
        if (tokenStorage.getAccessTokenSync().isNullOrBlank()) {
            return@withContext Result.failure(Exception("Not signed in."))
        }
        try {
            val response = api.getMe()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                val user = body.user.toDomain()
                database.userDao().insertUser(user.toEntity())
                userPrefsRepo.setCurrentUserId(user.id)
                userPrefsRepo.setIsLoggedIn(true)
                userPrefsRepo.setDefaultVisibility(user.publicVisibility)
                val recPref = runCatching {
                    RecognitionPreferenceType.valueOf(body.user.recognitionPreference)
                }.getOrDefault(RecognitionPreferenceType.PUBLIC_DISPLAY_NAME)
                userPrefsRepo.setRecognitionPreference(recPref)
                Result.success(user)
            } else {
                val msg = NetworkClient.parseApiError(response.errorBody()?.string(), "Session check failed.")
                if (response.code() == 401 || response.code() == 403) {
                    clearAllLocalSessionData()
                }
                Result.failure(Exception(msg))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Offline: showing cached profile."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        fullName: String? = null,
        displayName: String? = null,
        mobileNumber: String? = null,
        city: String? = null,
        state: String? = null,
        publicVisibility: PublicVisibility? = null,
        recognitionPreference: RecognitionPreferenceType? = null
    ): Result<User> = withContext(Dispatchers.IO) {
        try {
            val response = api.updateMe(
                UpdateProfileBody(
                    fullName = fullName,
                    displayName = displayName,
                    mobileNumber = mobileNumber,
                    city = city,
                    state = state,
                    publicVisibility = publicVisibility?.name,
                    recognitionPreference = recognitionPreference?.name
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null) {
                val updated = body.user.toDomain()
                database.userDao().insertUser(updated.toEntity())
                publicVisibility?.let { userPrefsRepo.setDefaultVisibility(it) }
                recognitionPreference?.let { userPrefsRepo.setRecognitionPreference(it) }
                Result.success(updated)
            } else {
                val msg = NetworkClient.parseApiError(response.errorBody()?.string(), "Could not update profile.")
                Result.failure(Exception(msg))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot update profile while offline. Please try again when connected."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun forgotPassword(email: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val response = api.forgotPassword(ForgotPasswordBody(email = email.trim()))
            if (response.isSuccessful) {
                Result.success(
                    response.body()?.message
                        ?: "If an account exists for this email, recovery instructions have been recorded."
                )
            } else {
                Result.failure(
                    Exception(NetworkClient.parseApiError(response.errorBody()?.string(), "Could not process request."))
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot reach server. Please check your internet connection."))
        }
    }

    suspend fun resetPassword(token: String, newPassword: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val response = api.resetPassword(ResetPasswordBody(token = token.trim(), newPassword = newPassword))
            if (response.isSuccessful) {
                Result.success(response.body()?.message ?: "Password updated successfully. Please sign in.")
            } else {
                Result.failure(
                    Exception(
                        NetworkClient.parseApiError(
                            response.errorBody()?.string(),
                            "Invalid or expired reset token."
                        )
                    )
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Cannot reach server. Please check your internet connection."))
        }
    }

    suspend fun changePassword(currentPassword: String, newPassword: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val response = api.changePassword(ChangePasswordBody(currentPassword, newPassword))
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    if (!body.accessToken.isNullOrBlank() && !body.refreshToken.isNullOrBlank()) {
                        tokenStorage.saveTokens(body.accessToken, body.refreshToken)
                    }
                    Result.success(body.message ?: "Password changed successfully.")
                } else {
                    Result.failure(
                        Exception(
                            NetworkClient.parseApiError(
                                response.errorBody()?.string(),
                                "Could not change password."
                            )
                        )
                    )
                }
            } catch (e: TokenStorageSecurityException) {
                Result.failure(Exception(e.message ?: "Unable to securely store updated session tokens."))
            } catch (e: IOException) {
                Result.failure(Exception("Cannot change password while offline."))
            }
        }

    suspend fun logout(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val refresh = tokenStorage.getRefreshTokenSync()
            runCatching { api.logout(LogoutBody(refresh)) }
        } finally {
            clearAllLocalSessionData()
        }
        Result.success(Unit)
    }

    suspend fun deleteAccount(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = api.deleteAccount()
            if (response.isSuccessful) {
                clearAllLocalSessionData()
                Result.success(Unit)
            } else {
                Result.failure(
                    Exception(
                        NetworkClient.parseApiError(
                            response.errorBody()?.string(),
                            "Could not delete account right now."
                        )
                    )
                )
            }
        } catch (e: IOException) {
            Result.failure(Exception("Account deletion requires an active server connection."))
        }
    }

    suspend fun fetchRemoteAdConfig(): Result<RemoteAdConfig> = withContext(Dispatchers.IO) {
        try {
            val response = api.getAdsConfig()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                Result.success(body.config.toDomain())
            } else {
                Result.failure(Exception("Failed to fetch remote ad configuration."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun persistSession(session: AuthSessionResponse) {
        tokenStorage.saveTokens(session.accessToken, session.refreshToken)
        val user = session.user.toDomain()
        database.userDao().insertUser(user.toEntity())
        userPrefsRepo.setCurrentUserId(user.id)
        userPrefsRepo.setCurrentRole(if (user.userRoles.contains(UserRole.ADMIN)) UserRole.ADMIN else UserRole.DONOR)
        userPrefsRepo.setDefaultVisibility(user.publicVisibility)
        val recPref = runCatching {
            RecognitionPreferenceType.valueOf(session.user.recognitionPreference)
        }.getOrDefault(RecognitionPreferenceType.PUBLIC_DISPLAY_NAME)
        userPrefsRepo.setRecognitionPreference(recPref)
        userPrefsRepo.setCompletedWelcome(true)
        userPrefsRepo.setIsLoggedIn(true)
    }

    suspend fun clearAllLocalSessionData() {
        tokenStorage.clearTokens()
        userPrefsRepo.clearSession()
        database.userDao().clearUsers()
        database.assistanceRequestDao().clearRequests()
        database.contactRequestDao().clearContactRequests()
        database.contactConsentDao().clearConsents()
        database.assistanceRecordDao().clearRecords()
        database.notificationDao().clearNotifications()
        database.auditEventDao().clearAuditEvents()
    }
}
