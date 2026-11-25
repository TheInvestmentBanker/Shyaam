package com.example.data.local.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.PublicVisibility
import com.example.domain.model.RecognitionPreferenceType
import com.example.domain.model.UserRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "shyaam_preferences")

enum class ThemeSetting {
    SYSTEM,
    LIGHT,
    DARK
}

data class UserPreferences(
    val currentUserId: String,
    val currentRole: UserRole,
    val themeSetting: ThemeSetting,
    val anonymousLeaderboard: Boolean,
    val defaultVisibility: PublicVisibility,
    val hasCompletedWelcome: Boolean = false,
    val isLoggedIn: Boolean = false,
    val recognitionPreference: RecognitionPreferenceType = RecognitionPreferenceType.PUBLIC_DISPLAY_NAME
)

class UserPreferencesRepository(private val context: Context) {
    companion object {
        val KEY_USER_ID = stringPreferencesKey("pref_current_user_id")
        val KEY_ROLE = stringPreferencesKey("pref_current_role")
        val KEY_THEME = stringPreferencesKey("pref_theme_mode")
        val KEY_ANONYMOUS_LEADERBOARD = booleanPreferencesKey("pref_anon_leaderboard")
        val KEY_DEFAULT_VISIBILITY = stringPreferencesKey("pref_default_visibility")
        val KEY_HAS_COMPLETED_WELCOME = booleanPreferencesKey("pref_has_completed_welcome")
        val KEY_IS_LOGGED_IN = booleanPreferencesKey("pref_is_logged_in")
        val KEY_RECOGNITION_PREF = stringPreferencesKey("pref_recognition_preference")
    }

    val userPreferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val userId = prefs[KEY_USER_ID] ?: ""
        val roleStr = prefs[KEY_ROLE] ?: UserRole.DONOR.name
        val currentRole = try { UserRole.valueOf(roleStr) } catch (_: Exception) { UserRole.DONOR }

        val themeStr = prefs[KEY_THEME] ?: ThemeSetting.SYSTEM.name
        val themeSetting = try { ThemeSetting.valueOf(themeStr) } catch (_: Exception) { ThemeSetting.SYSTEM }

        val anon = prefs[KEY_ANONYMOUS_LEADERBOARD] ?: false

        val visStr = prefs[KEY_DEFAULT_VISIBILITY] ?: PublicVisibility.PUBLIC_NAME.name
        val visibility = try { PublicVisibility.valueOf(visStr) } catch (_: Exception) { PublicVisibility.PUBLIC_NAME }

        val hasCompletedWelcome = prefs[KEY_HAS_COMPLETED_WELCOME] ?: false
        val isLoggedIn = prefs[KEY_IS_LOGGED_IN] ?: false

        val recPrefStr = prefs[KEY_RECOGNITION_PREF] ?: if (anon) RecognitionPreferenceType.ANONYMOUS.name else RecognitionPreferenceType.PUBLIC_DISPLAY_NAME.name
        val recognitionPref = try { RecognitionPreferenceType.valueOf(recPrefStr) } catch (_: Exception) {
            if (anon) RecognitionPreferenceType.ANONYMOUS else RecognitionPreferenceType.PUBLIC_DISPLAY_NAME
        }

        UserPreferences(
            currentUserId = userId,
            currentRole = currentRole,
            themeSetting = themeSetting,
            anonymousLeaderboard = (recognitionPref == RecognitionPreferenceType.ANONYMOUS) || anon,
            defaultVisibility = visibility,
            hasCompletedWelcome = hasCompletedWelcome,
            isLoggedIn = isLoggedIn,
            recognitionPreference = recognitionPref
        )
    }

    suspend fun setCurrentUserId(userId: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USER_ID] = userId
        }
    }

    suspend fun setCurrentRole(role: UserRole) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ROLE] = role.name
        }
    }

    suspend fun setThemeSetting(theme: ThemeSetting) {
        context.dataStore.edit { prefs ->
            prefs[KEY_THEME] = theme.name
        }
    }

    suspend fun setAnonymousLeaderboard(anonymous: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ANONYMOUS_LEADERBOARD] = anonymous
        }
    }

    suspend fun setDefaultVisibility(visibility: PublicVisibility) {
        context.dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_VISIBILITY] = visibility.name
        }
    }

    suspend fun setCompletedWelcome(completed: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_HAS_COMPLETED_WELCOME] = completed
        }
    }

    suspend fun setIsLoggedIn(loggedIn: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_IS_LOGGED_IN] = loggedIn
        }
    }

    suspend fun setRecognitionPreference(preference: RecognitionPreferenceType) {
        context.dataStore.edit { prefs ->
            prefs[KEY_RECOGNITION_PREF] = preference.name
            prefs[KEY_ANONYMOUS_LEADERBOARD] = (preference == RecognitionPreferenceType.ANONYMOUS)
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs[KEY_USER_ID] = ""
            prefs[KEY_IS_LOGGED_IN] = false
            prefs[KEY_ROLE] = UserRole.DONOR.name
        }
    }
}
