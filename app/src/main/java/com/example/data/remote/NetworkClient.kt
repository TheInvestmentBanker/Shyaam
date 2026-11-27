package com.example.data.remote

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class AuthInterceptor(private val tokenStorage: TokenStorage) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        // Never attach Authorization header to refresh/login/register calls
        val path = original.url.encodedPath
        val isPublicAuth = path.endsWith("/health") ||
            path.endsWith("/auth/login") ||
            path.endsWith("/auth/register") ||
            path.endsWith("/auth/refresh") ||
            path.endsWith("/auth/forgot-password") ||
            path.endsWith("/auth/reset-password")

        val token = if (isPublicAuth) null else tokenStorage.getAccessTokenSync()
        val request = if (!token.isNullOrBlank()) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(request)
    }
}

class TokenAuthenticator(
    private val tokenStorage: TokenStorage,
    private val refreshApiProvider: () -> ShyaamApiService
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) {
            tokenStorage.clearTokensSyncAndNotifyExpired()
            return null
        }

        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()
        synchronized(lock) {
            val currentToken = tokenStorage.getAccessTokenSync()
            // Another thread already refreshed the token
            if (!currentToken.isNullOrBlank() && currentToken != failedToken) {
                return response.request.newBuilder()
                    .header("Authorization", "Bearer $currentToken")
                    .build()
            }

            val refreshToken = tokenStorage.getRefreshTokenSync()
            if (refreshToken.isNullOrBlank()) {
                tokenStorage.clearTokensSyncAndNotifyExpired()
                return null
            }

            return try {
                val refreshResponse = refreshApiProvider()
                    .refreshSync(RefreshBody(refreshToken = refreshToken))
                    .execute()
                val session = refreshResponse.body()
                if (refreshResponse.isSuccessful && session != null) {
                    runBlocking {
                        tokenStorage.saveTokens(session.accessToken, session.refreshToken)
                    }
                    response.request.newBuilder()
                        .header("Authorization", "Bearer ${session.accessToken}")
                        .build()
                } else {
                    tokenStorage.clearTokensSyncAndNotifyExpired()
                    null
                }
            } catch (_: TokenStorageSecurityException) {
                tokenStorage.clearTokensSyncAndNotifyExpired()
                null
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}

object NetworkClient {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun createApiService(
        tokenStorage: TokenStorage,
        baseUrl: String = BuildConfig.API_BASE_URL
    ): ShyaamApiService {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("Authorization")
            redactHeader("Cookie")
        }

        // Dedicated lightweight client for synchronous refresh-token exchange (no Authenticator loop)
        val refreshClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(loggingInterceptor)
            .build()

        val refreshRetrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(refreshClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        val refreshService = refreshRetrofit.create(ShyaamApiService::class.java)

        // Tolerate Render Free cold-start wake-up latency on initial requests.
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .addInterceptor(AuthInterceptor(tokenStorage))
            .authenticator(TokenAuthenticator(tokenStorage) { refreshService })
            .addInterceptor(loggingInterceptor)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()

        return retrofit.create(ShyaamApiService::class.java)
    }

    fun createUnauthenticatedApiService(
        baseUrl: String = BuildConfig.API_BASE_URL,
        client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    ): ShyaamApiService {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(ShyaamApiService::class.java)
    }

    data class ParsedApiError(
        val code: String?,
        val message: String
    )

    fun parseApiErrorDetailed(errorBodyString: String?, fallbackMessage: String): ParsedApiError {
        if (errorBodyString.isNullOrBlank()) return ParsedApiError(null, fallbackMessage)
        return try {
            val adapter = moshi.adapter(ApiErrorEnvelope::class.java)
            val err = adapter.fromJson(errorBodyString)?.error
            ParsedApiError(
                code = err?.code,
                message = err?.message?.takeIf { it.isNotBlank() } ?: fallbackMessage
            )
        } catch (_: Exception) {
            ParsedApiError(null, fallbackMessage)
        }
    }

    fun parseApiError(errorBodyString: String?, fallbackMessage: String): String =
        parseApiErrorDetailed(errorBodyString, fallbackMessage).message
}
