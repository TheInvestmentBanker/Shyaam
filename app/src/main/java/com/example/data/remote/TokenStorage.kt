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
import java.security.InvalidKeyException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.authTokenDataStore: DataStore<Preferences> by preferencesDataStore(name = "shyaam_auth_tokens")

/**
 * Raised when encrypted token persistence or decryption fails.
 * Messages are intentionally generic and never include token values or cryptographic material.
 */
class TokenStorageSecurityException(
    message: String,
    cause: Throwable? = null
) : SecurityException(message, cause)

internal interface TokenKeyProvider {
    @Throws(TokenStorageSecurityException::class)
    fun getExistingKey(): SecretKey

    @Throws(TokenStorageSecurityException::class)
    fun getOrCreateKey(): SecretKey

    @Throws(TokenStorageSecurityException::class)
    fun recreateKey(): SecretKey
}

internal interface TokenBase64Codec {
    fun encode(bytes: ByteArray): String
    fun decode(value: String): ByteArray
}

internal object AndroidBase64Codec : TokenBase64Codec {
    override fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    override fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)
}

internal object AndroidKeyStoreTokenKeyProvider : TokenKeyProvider {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "shyaam_auth_token_aes_gcm_v1"

    private fun loadKeyStore(): KeyStore {
        return try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Secure key storage is unavailable on this device.", e)
        }
    }

    private fun generateKey(): SecretKey {
        return try {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Unable to initialize secure token encryption key.", e)
        }
    }

    override fun getExistingKey(): SecretKey {
        val keyStore = loadKeyStore()
        val hasAlias = try {
            keyStore.containsAlias(KEY_ALIAS)
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Unable to access secure token encryption key.", e)
        }
        if (!hasAlias) {
            throw TokenStorageSecurityException("Session encryption key is missing. Please sign in again.")
        }
        val key = try {
            keyStore.getKey(KEY_ALIAS, null)
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Session encryption key is invalid. Please sign in again.", e)
        }
        return (key as? SecretKey)
            ?: throw TokenStorageSecurityException("Session encryption key has an unexpected type.")
    }

    override fun getOrCreateKey(): SecretKey {
        val keyStore = loadKeyStore()
        val hasAlias = try {
            keyStore.containsAlias(KEY_ALIAS)
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Unable to access secure token encryption key.", e)
        }
        if (hasAlias) {
            val existing = try {
                keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            } catch (_: Exception) {
                null
            }
            if (existing != null) {
                return existing
            }
            return recreateKey()
        }
        return generateKey()
    }

    override fun recreateKey(): SecretKey {
        val keyStore = loadKeyStore()
        try {
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS)
            }
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Unable to reset invalid token encryption key.", e)
        }
        return generateKey()
    }
}

/**
 * Fail-closed AES-256-GCM cipher for authentication tokens backed by Android Keystore.
 * Never falls back to plaintext storage and never accepts unencrypted token strings.
 */
internal class AesGcmTokenCipher(
    private val keyProvider: TokenKeyProvider = AndroidKeyStoreTokenKeyProvider,
    private val base64Codec: TokenBase64Codec = AndroidBase64Codec
) {
    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        internal const val PREFIX_ENC = "enc_v1:"
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
        private const val MIN_IV_BYTES = 12
        private const val MAX_IV_BYTES = 16
    }

    @Throws(TokenStorageSecurityException::class)
    fun encrypt(plaintext: String): String {
        if (plaintext.isBlank()) {
            throw TokenStorageSecurityException("Authentication token cannot be blank.")
        }
        val initialKey = keyProvider.getOrCreateKey()
        return try {
            encryptWithKey(plaintext, initialKey)
        } catch (_: InvalidKeyException) {
            // Existing Keystore key may have been permanently invalidated; rotate once for new tokens.
            val freshKey = keyProvider.recreateKey()
            try {
                encryptWithKey(plaintext, freshKey)
            } catch (retryError: TokenStorageSecurityException) {
                throw retryError
            } catch (retryError: Exception) {
                throw TokenStorageSecurityException("Failed to encrypt session token securely.", retryError)
            }
        } catch (e: TokenStorageSecurityException) {
            throw e
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Failed to encrypt session token securely.", e)
        }
    }

    @Throws(TokenStorageSecurityException::class)
    fun decrypt(stored: String): String {
        if (stored.isBlank() || !stored.startsWith(PREFIX_ENC)) {
            throw TokenStorageSecurityException("Stored session token is missing valid encryption metadata.")
        }
        val payload = stored.removePrefix(PREFIX_ENC)
        val raw = try {
            base64Codec.decode(payload)
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Stored session token could not be decoded.", e)
        }
        if (raw.size <= 1 + MIN_IV_BYTES + GCM_TAG_BYTES) {
            throw TokenStorageSecurityException("Stored session token payload is truncated or invalid.")
        }
        val ivLen = raw[0].toInt() and 0xFF
        if (ivLen !in MIN_IV_BYTES..MAX_IV_BYTES || raw.size <= 1 + ivLen + GCM_TAG_BYTES) {
            throw TokenStorageSecurityException("Stored session token parameters are invalid.")
        }
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val cipherBytes = raw.copyOfRange(1 + ivLen, raw.size)
        val key = keyProvider.getExistingKey()
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (e: TokenStorageSecurityException) {
            throw e
        } catch (e: Exception) {
            throw TokenStorageSecurityException("Failed to decrypt session token. Please sign in again.", e)
        }
    }

    private fun encryptWithKey(plaintext: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
            ?: throw TokenStorageSecurityException("Cipher did not produce a valid initialization vector.")
        if (iv.size !in MIN_IV_BYTES..MAX_IV_BYTES) {
            throw TokenStorageSecurityException("Cipher produced an unsupported IV length.")
        }
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        return PREFIX_ENC + base64Codec.encode(combined)
    }
}

internal object TokenCipher {
    private val defaultCipher = AesGcmTokenCipher()

    @Throws(TokenStorageSecurityException::class)
    fun encrypt(plaintext: String): String = defaultCipher.encrypt(plaintext)

    @Throws(TokenStorageSecurityException::class)
    fun decrypt(stored: String): String = defaultCipher.decrypt(stored)
}

internal interface TokenPreferencesStore {
    suspend fun readRawTokens(): Pair<String?, String?>
    suspend fun writeRawTokens(encryptedAccessToken: String, encryptedRefreshToken: String)
    suspend fun clear()
}

private class DataStoreTokenPreferencesStore(
    private val context: Context
) : TokenPreferencesStore {
    private val keyAccessToken = stringPreferencesKey("access_token")
    private val keyRefreshToken = stringPreferencesKey("refresh_token")

    override suspend fun readRawTokens(): Pair<String?, String?> {
        val prefs = context.authTokenDataStore.data.first()
        return prefs[keyAccessToken] to prefs[keyRefreshToken]
    }

    override suspend fun writeRawTokens(encryptedAccessToken: String, encryptedRefreshToken: String) {
        context.authTokenDataStore.edit { prefs ->
            prefs[keyAccessToken] = encryptedAccessToken
            prefs[keyRefreshToken] = encryptedRefreshToken
        }
    }

    override suspend fun clear() {
        context.authTokenDataStore.edit { it.clear() }
    }
}

/**
 * Stores short-lived JWT access tokens and rotatable refresh tokens encrypted at rest
 * using Android Keystore AES-256-GCM inside app-private Jetpack DataStore.
 * Fails closed on encryption or decryption errors: never falls back to plaintext storage
 * and never logs token values or cryptographic material.
 */
class TokenStorage internal constructor(
    private val store: TokenPreferencesStore,
    private val cipher: AesGcmTokenCipher
) {
    constructor(context: Context) : this(
        store = DataStoreTokenPreferencesStore(context.applicationContext),
        cipher = AesGcmTokenCipher()
    )

    internal constructor(context: Context, cipher: AesGcmTokenCipher) : this(
        store = DataStoreTokenPreferencesStore(context.applicationContext),
        cipher = cipher
    )

    @Volatile
    private var cachedAccessToken: String? = null

    @Volatile
    private var cachedRefreshToken: String? = null

    private val _sessionExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpiredEvents: SharedFlow<Unit> = _sessionExpiredEvents.asSharedFlow()

    private val _securityErrors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val securityErrors: SharedFlow<String> = _securityErrors.asSharedFlow()

    suspend fun hydrate(): Result<Unit> {
        return try {
            loadAndDecryptTokens()
            Result.success(Unit)
        } catch (e: TokenStorageSecurityException) {
            handleDecryptionFailure(e)
            Result.failure(e)
        }
    }

    fun getAccessTokenSync(): String? {
        cachedAccessToken?.let { return it }
        return try {
            runBlocking { loadAndDecryptTokens() }
            cachedAccessToken
        } catch (e: TokenStorageSecurityException) {
            runBlocking { handleDecryptionFailure(e) }
            null
        }
    }

    fun getRefreshTokenSync(): String? {
        cachedRefreshToken?.let { return it }
        return try {
            runBlocking { loadAndDecryptTokens() }
            cachedRefreshToken
        } catch (e: TokenStorageSecurityException) {
            runBlocking { handleDecryptionFailure(e) }
            null
        }
    }

    @Throws(TokenStorageSecurityException::class)
    suspend fun saveTokens(accessToken: String, refreshToken: String) {
        val encAccess: String
        val encRefresh: String
        try {
            encAccess = cipher.encrypt(accessToken)
            encRefresh = cipher.encrypt(refreshToken)
        } catch (e: TokenStorageSecurityException) {
            _securityErrors.tryEmit(e.message ?: "Unable to securely encrypt session tokens.")
            throw e
        }
        store.writeRawTokens(encAccess, encRefresh)
        cachedAccessToken = accessToken
        cachedRefreshToken = refreshToken
    }

    suspend fun clearTokens() {
        cachedAccessToken = null
        cachedRefreshToken = null
        store.clear()
    }

    fun clearTokensSyncAndNotifyExpired() {
        cachedAccessToken = null
        cachedRefreshToken = null
        runBlocking {
            store.clear()
        }
        _sessionExpiredEvents.tryEmit(Unit)
    }

    @Throws(TokenStorageSecurityException::class)
    private suspend fun loadAndDecryptTokens() {
        val (rawAccess, rawRefresh) = store.readRawTokens()
        val decryptedAccess = if (rawAccess.isNullOrBlank()) null else cipher.decrypt(rawAccess)
        val decryptedRefresh = if (rawRefresh.isNullOrBlank()) null else cipher.decrypt(rawRefresh)
        cachedAccessToken = decryptedAccess
        cachedRefreshToken = decryptedRefresh
    }

    private suspend fun handleDecryptionFailure(error: TokenStorageSecurityException) {
        cachedAccessToken = null
        cachedRefreshToken = null
        runCatching { store.clear() }
        _securityErrors.tryEmit(error.message ?: "Stored session could not be decrypted. Please sign in again.")
        _sessionExpiredEvents.tryEmit(Unit)
    }
}
