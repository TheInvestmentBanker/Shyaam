package com.example

import com.example.data.remote.AesGcmTokenCipher
import com.example.data.remote.TokenBase64Codec
import com.example.data.remote.TokenCipher
import com.example.data.remote.TokenKeyProvider
import com.example.data.remote.TokenPreferencesStore
import com.example.data.remote.TokenStorage
import com.example.data.remote.TokenStorageSecurityException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.security.InvalidKeyException
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Pure JVM security verification for:
 * 1. TokenCipher / TokenStorage fail-closed AES-256-GCM behaviour (zero plaintext fallback).
 * 2. Debug-only cleartext network_security_config.xml separation.
 */
class TokenSecurityAndNetworkConfigTest {

    private object JvmBase64Codec : TokenBase64Codec {
        override fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        override fun decode(value: String): ByteArray = Base64.getDecoder().decode(value)
    }

    private fun generateAes256Key(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private inner class InMemoryKeyProvider(initialKey: SecretKey? = null) : TokenKeyProvider {
        var key: SecretKey? = initialKey
        var failGetOrCreate: Boolean = false
        var failRecreate: Boolean = false
        var recreateCount: Int = 0

        override fun getExistingKey(): SecretKey =
            key ?: throw TokenStorageSecurityException("Session encryption key is missing.")

        override fun getOrCreateKey(): SecretKey {
            if (failGetOrCreate) {
                throw TokenStorageSecurityException("Secure key storage is unavailable.")
            }
            return key ?: generateAes256Key().also { key = it }
        }

        override fun recreateKey(): SecretKey {
            recreateCount++
            if (failRecreate) {
                throw TokenStorageSecurityException("Unable to recreate secure key.")
            }
            return generateAes256Key().also { key = it }
        }
    }

    private class InMemoryTokenPreferencesStore : TokenPreferencesStore {
        var rawAccess: String? = null
        var rawRefresh: String? = null
        var writeCount: Int = 0
        var clearCount: Int = 0

        override suspend fun readRawTokens(): Pair<String?, String?> = rawAccess to rawRefresh

        override suspend fun writeRawTokens(encryptedAccessToken: String, encryptedRefreshToken: String) {
            writeCount++
            rawAccess = encryptedAccessToken
            rawRefresh = encryptedRefreshToken
        }

        override suspend fun clear() {
            clearCount++
            rawAccess = null
            rawRefresh = null
        }
    }

    @Test
    fun aesGcmTokenCipher_encryptsWithUniqueIvAndDecryptsAccurately() {
        val keyProvider = InMemoryKeyProvider(generateAes256Key())
        val cipher = AesGcmTokenCipher(keyProvider, JvmBase64Codec)
        val secretJwt = "eyJhbGciOiJIUzI1NiJ9.super_secret_payload.signature_123"

        val enc1 = cipher.encrypt(secretJwt)
        val enc2 = cipher.encrypt(secretJwt)

        assertTrue(enc1.startsWith(AesGcmTokenCipher.PREFIX_ENC))
        assertTrue(enc2.startsWith(AesGcmTokenCipher.PREFIX_ENC))
        assertFalse("Ciphertext must never contain plaintext", enc1.contains(secretJwt))
        assertNotEquals("Each encryption must use a fresh random IV", enc1, enc2)
        assertEquals(secretJwt, cipher.decrypt(enc1))
        assertEquals(secretJwt, cipher.decrypt(enc2))
    }

    @Test
    fun tokenCipher_defaultAndroidKeyStoreProvider_failsClosedWithoutPlaintextFallbackOnJvm() {
        val secretJwt = "eyJ.secret_access_token_never_plaintext.sig"
        try {
            TokenCipher.encrypt(secretJwt)
            fail("Expected TokenStorageSecurityException when AndroidKeyStore is unavailable")
        } catch (e: TokenStorageSecurityException) {
            assertFalse(
                "Error message must not leak plaintext token",
                e.message.orEmpty().contains(secretJwt)
            )
        }
    }

    @Test
    fun aesGcmTokenCipher_encryptFailsClosedWhenKeyProviderFails() {
        val keyProvider = InMemoryKeyProvider().apply { failGetOrCreate = true }
        val cipher = AesGcmTokenCipher(keyProvider, JvmBase64Codec)
        val token = "jwt-sensitive-value-999"

        try {
            cipher.encrypt(token)
            fail("Expected TokenStorageSecurityException")
        } catch (e: TokenStorageSecurityException) {
            assertFalse(e.message.orEmpty().contains(token))
        }
    }

    @Test
    fun aesGcmTokenCipher_rotatesInvalidatedKeyOnceOnEncryptAndFailsClosedIfRecreateFails() {
        // Non-AES key triggers InvalidKeyException during Cipher.init(ENCRYPT_MODE, key)
        val invalidKey = SecretKeySpec(ByteArray(3), "AES")
        val recoveringProvider = InMemoryKeyProvider(invalidKey)
        val recoveringCipher = AesGcmTokenCipher(recoveringProvider, JvmBase64Codec)

        val encrypted = recoveringCipher.encrypt("fresh-session-token")
        assertEquals(1, recoveringProvider.recreateCount)
        assertEquals("fresh-session-token", recoveringCipher.decrypt(encrypted))

        // If recreating the key also fails, fail closed without plaintext fallback
        val failingProvider = InMemoryKeyProvider(invalidKey).apply { failRecreate = true }
        val failingCipher = AesGcmTokenCipher(failingProvider, JvmBase64Codec)
        try {
            failingCipher.encrypt("fresh-session-token")
            fail("Expected TokenStorageSecurityException when key recreation fails")
        } catch (e: TokenStorageSecurityException) {
            assertEquals(1, failingProvider.recreateCount)
            assertFalse(e.message.orEmpty().contains("fresh-session-token"))
        }
    }

    @Test
    fun aesGcmTokenCipher_decryptRejectsPlaintextMissingKeyWrongKeyAndTamperedCiphertext() {
        val keyProvider = InMemoryKeyProvider(generateAes256Key())
        val cipher = AesGcmTokenCipher(keyProvider, JvmBase64Codec)

        // 1. Plaintext stored value must NEVER be accepted
        try {
            cipher.decrypt("eyJhbGciOiJIUzI1NiJ9.plaintext_token.sig")
            fail("Expected plaintext token to be rejected")
        } catch (_: TokenStorageSecurityException) {
            // expected
        }

        val validEncrypted = cipher.encrypt("valid-secret-token")

        // 2. Tampered ciphertext must fail GCM authentication
        val payload = validEncrypted.removePrefix(AesGcmTokenCipher.PREFIX_ENC)
        val bytes = Base64.getDecoder().decode(payload)
        bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0xFF).toByte()
        val tampered = AesGcmTokenCipher.PREFIX_ENC + Base64.getEncoder().encodeToString(bytes)
        try {
            cipher.decrypt(tampered)
            fail("Expected tampered ciphertext to fail closed")
        } catch (_: TokenStorageSecurityException) {
            // expected
        }

        // 3. Wrong key must fail closed
        val wrongKeyCipher = AesGcmTokenCipher(InMemoryKeyProvider(generateAes256Key()), JvmBase64Codec)
        try {
            wrongKeyCipher.decrypt(validEncrypted)
            fail("Expected decryption with different key to fail closed")
        } catch (_: TokenStorageSecurityException) {
            // expected
        }

        // 4. Missing key must fail closed without creating a new key
        val missingKeyProvider = InMemoryKeyProvider(null)
        val missingKeyCipher = AesGcmTokenCipher(missingKeyProvider, JvmBase64Codec)
        try {
            missingKeyCipher.decrypt(validEncrypted)
            fail("Expected missing key to fail closed")
        } catch (_: TokenStorageSecurityException) {
            assertNull("Decrypt must not create a replacement key", missingKeyProvider.key)
        }

        // 5. Invalid Base64 / truncated payload must fail closed
        for (badValue in listOf("enc_v1:!!!not-base64!!!", "enc_v1:" + Base64.getEncoder().encodeToString(ByteArray(10)))) {
            try {
                cipher.decrypt(badValue)
                fail("Expected malformed payload to fail closed: $badValue")
            } catch (_: TokenStorageSecurityException) {
                // expected
            }
        }
    }

    @Test
    fun tokenStorage_saveTokensNeverWritesPlaintextOnEncryptionFailure() = runBlocking {
        val store = InMemoryTokenPreferencesStore()
        val failingKeyProvider = InMemoryKeyProvider().apply { failGetOrCreate = true }
        val storage = TokenStorage(store, AesGcmTokenCipher(failingKeyProvider, JvmBase64Codec))

        val errorDeferred = async(start = CoroutineStart.UNDISPATCHED) { storage.securityErrors.first() }
        try {
            storage.saveTokens("access-secret-123", "refresh-secret-456")
            fail("Expected saveTokens to fail closed when encryption fails")
        } catch (e: TokenStorageSecurityException) {
            assertFalse(e.message.orEmpty().contains("access-secret-123"))
            assertFalse(e.message.orEmpty().contains("refresh-secret-456"))
        }

        assertEquals("Store must not be written on encryption failure", 0, store.writeCount)
        assertNull(store.rawAccess)
        assertNull(store.rawRefresh)
        assertNull(storage.getAccessTokenSync())
        assertNull(storage.getRefreshTokenSync())
        assertTrue(withTimeout(5_000L) { errorDeferred.await() }.isNotBlank())
    }

    @Test
    fun tokenStorage_persistsOnlyEncryptedTokensAndWipesCorruptedOrPlaintextEntriesOnRead() = runBlocking {
        val store = InMemoryTokenPreferencesStore()
        val keyProvider = InMemoryKeyProvider(generateAes256Key())
        val cipher = AesGcmTokenCipher(keyProvider, JvmBase64Codec)
        val storage = TokenStorage(store, cipher)

        storage.saveTokens("jwt-access-abc", "jwt-refresh-xyz")
        assertTrue(store.rawAccess!!.startsWith(AesGcmTokenCipher.PREFIX_ENC))
        assertTrue(store.rawRefresh!!.startsWith(AesGcmTokenCipher.PREFIX_ENC))
        assertFalse(store.rawAccess!!.contains("jwt-access-abc"))
        assertFalse(store.rawRefresh!!.contains("jwt-refresh-xyz"))

        // Fresh TokenStorage instance hydrates from encrypted store cleanly
        val hydratedStorage = TokenStorage(store, cipher)
        assertTrue(hydratedStorage.hydrate().isSuccess)
        assertEquals("jwt-access-abc", hydratedStorage.getAccessTokenSync())
        assertEquals("jwt-refresh-xyz", hydratedStorage.getRefreshTokenSync())

        // Legacy plaintext entry in store must fail closed, wipe store, and emit sessionExpired
        store.rawAccess = "unencrypted-plaintext-access-token"
        store.rawRefresh = "unencrypted-plaintext-refresh-token"
        val failingStorage = TokenStorage(store, cipher)
        val expiredDeferred = async(start = CoroutineStart.UNDISPATCHED) { failingStorage.sessionExpiredEvents.first() }
        val hydrateResult = failingStorage.hydrate()

        assertTrue("hydrate() must fail on unencrypted stored tokens", hydrateResult.isFailure)
        assertTrue(hydrateResult.exceptionOrNull() is TokenStorageSecurityException)
        assertNull("Unencrypted tokens must be cleared from store", store.rawAccess)
        assertNull("Unencrypted tokens must be cleared from store", store.rawRefresh)
        assertNull(failingStorage.getAccessTokenSync())
        assertNull(failingStorage.getRefreshTokenSync())
        withTimeout(5_000L) { expiredDeferred.await() }
    }

    @Test
    fun networkSecurityConfig_mainForbidsAllCleartextAndDebugContainsLoopbackExceptionsOnly() {
        val mainConfig = File("src/main/res/xml/network_security_config.xml").readText()
        val debugConfig = File("src/debug/res/xml/network_security_config.xml").readText()

        assertTrue(mainConfig.contains("""cleartextTrafficPermitted="false""""))
        assertFalse(
            "Main/release network_security_config.xml must never permit cleartext traffic",
            mainConfig.contains("""cleartextTrafficPermitted="true"""")
        )
        assertFalse(mainConfig.contains("10.0.2.2"))
        assertFalse(mainConfig.contains("localhost"))
        assertFalse(mainConfig.contains("127.0.0.1"))

        assertTrue(debugConfig.contains("""cleartextTrafficPermitted="false""""))
        assertTrue(debugConfig.contains("""cleartextTrafficPermitted="true""""))
        assertTrue(debugConfig.contains(">10.0.2.2<"))
        assertTrue(debugConfig.contains(">localhost<"))
        assertTrue(debugConfig.contains(">127.0.0.1<"))
    }
}
