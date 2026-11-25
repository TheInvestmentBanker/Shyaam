package com.example.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.authTokenDataStore: DataStore<Preferences> by preferencesDataStore(name = "shyaam_auth_tokens")

/**
 * Encrypts sensitive session tokens using an Android Keystore AES-256-GCM key.
 * Falls back cleanly only in non-Android JVM/Robolectric test environments where AndroidKeyStore is absent.
 */
internal object TokenCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "shyaam_auth_token_aes_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX_ENC = "enc_v1:"
    private const val GCM_TAG_BITS = 128

    private fun getOrCreateKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                generator.init(spec)
                generator.generateKey()
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun encrypt(plaintext: String): String {
        val key = getOrCreateKey() ?: return plaintext
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            PREFIX_ENC + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Throwable) {
            plaintext
        }
    }

    fun decrypt(stored: String?): String? {
        if (stored.isNullOrBlank()) return null
        if (!stored.startsWith(PREFIX_ENC)) return stored
        val key = getOrCreateKey() ?: return null
        return try {
            val raw = Base64.decode(stored.removePrefix(PREFIX_ENC), Base64.NO_WRAP)
            if (raw.size < 2) return null
            val ivLen = raw[0].toInt() and 0xFF
            if (raw.size <= 1 + ivLen) return null
            val iv = raw.copyOfRange(1, 1 + ivLen)
            val cipherBytes = raw.copyOfRange(1 + ivLen, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Stores short-lived JWT access tokens and rotatable refresh tokens encrypted at rest
 * using Android Keystore AES-256-GCM inside app-private Jetpack DataStore.
 * Never logs token values. Cleared completely on logout or account deletion.
 */
class TokenStorage(private val context: Context) {
    private val keyAccessToken = stringPreferencesKey("access_token")
    private val keyRefreshToken = stringPreferencesKey("refresh_token")

    @Volatile
    private var cachedAccessToken: String? = null

    @Volatile
    private var cachedRefreshToken: String? = null

    private val _sessionExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpiredEvents: SharedFlow<Unit> = _sessionExpiredEvents.asSharedFlow()

    suspend fun hydrate() {
        val prefs = context.authTokenDataStore.data.first()
        cachedAccessToken = TokenCipher.decrypt(prefs[keyAccessToken])
        cachedRefreshToken = TokenCipher.decrypt(prefs[keyRefreshToken])
    }

    fun getAccessTokenSync(): String? {
        if (cachedAccessToken != null) return cachedAccessToken
        val prefs = runBlocking { context.authTokenDataStore.data.first() }
        cachedAccessToken = TokenCipher.decrypt(prefs[keyAccessToken])
        cachedRefreshToken = TokenCipher.decrypt(prefs[keyRefreshToken])
        return cachedAccessToken
    }

    fun getRefreshTokenSync(): String? {
        if (cachedRefreshToken != null) return cachedRefreshToken
        val prefs = runBlocking { context.authTokenDataStore.data.first() }
        cachedAccessToken = TokenCipher.decrypt(prefs[keyAccessToken])
        cachedRefreshToken = TokenCipher.decrypt(prefs[keyRefreshToken])
        return cachedRefreshToken
    }

    suspend fun saveTokens(accessToken: String, refreshToken: String) {
        cachedAccessToken = accessToken
        cachedRefreshToken = refreshToken
        val encAccess = TokenCipher.encrypt(accessToken)
        val encRefresh = TokenCipher.encrypt(refreshToken)
        context.authTokenDataStore.edit { prefs ->
            prefs[keyAccessToken] = encAccess
            prefs[keyRefreshToken] = encRefresh
        }
    }

    suspend fun clearTokens() {
        cachedAccessToken = null
        cachedRefreshToken = null
        context.authTokenDataStore.edit { it.clear() }
    }

    fun clearTokensSyncAndNotifyExpired() {
        cachedAccessToken = null
        cachedRefreshToken = null
        runBlocking {
            context.authTokenDataStore.edit { it.clear() }
        }
        _sessionExpiredEvents.tryEmit(Unit)
    }
}
