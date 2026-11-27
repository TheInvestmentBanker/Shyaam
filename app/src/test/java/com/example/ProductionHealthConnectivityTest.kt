package com.example

import com.example.data.remote.LoginBody
import com.example.data.remote.NetworkClient
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM verification of Retrofit URL resolution against the deployed production base URL
 * and live HTTP connectivity to GET /health and GET /v1/health via ShyaamApiService + Moshi.
 */
class ProductionHealthConnectivityTest {

    companion object {
        private const val PRODUCTION_BASE_URL = "https://shyaam-api.onrender.com/"
    }

    @Test
    fun retrofitEndpointPaths_resolveCorrectlyAgainstProductionBaseUrl() = runBlocking {
        val capturedUrls = mutableListOf<String>()
        val capturingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedUrls.add("${req.method} ${req.url}")
                val bodyJson = when {
                    req.url.encodedPath.endsWith("/health") ->
                        """{"status":"ok","service":"shyaam-api","version":"1.0.0","database":"connected","timestamp":"2026-01-01T00:00:00.000Z"}"""
                    req.url.encodedPath.endsWith("/v1/requests") ->
                        """{"page":1,"limit":25,"total":0,"hasMore":false,"items":[]}"""
                    else ->
                        """{"error":{"code":"MOCK","message":"captured"}}"""
                }
                val code = if (req.url.encodedPath.endsWith("/v1/auth/login")) 401 else 200
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(bodyJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val service = NetworkClient.createUnauthenticatedApiService(
            baseUrl = PRODUCTION_BASE_URL,
            client = capturingClient
        )

        service.getHealth()
        service.getV1Health()
        service.getRequests(page = 1, limit = 10)
        service.login(LoginBody(email = "check@example.com", password = "Password123!"))

        assertEquals("GET https://shyaam-api.onrender.com/health", capturedUrls[0])
        assertEquals("GET https://shyaam-api.onrender.com/v1/health", capturedUrls[1])
        assertTrue(
            "Expected GET https://shyaam-api.onrender.com/v1/requests?..., got ${capturedUrls[2]}",
            capturedUrls[2].startsWith("GET https://shyaam-api.onrender.com/v1/requests?")
        )
        assertEquals("POST https://shyaam-api.onrender.com/v1/auth/login", capturedUrls[3])
    }

    @Test
    fun liveProductionHealthEndpoint_returnsHttp200AndConnectedDatabase() = runBlocking {
        val service = NetworkClient.createUnauthenticatedApiService(baseUrl = PRODUCTION_BASE_URL)

        val rootHealth = service.getHealth()
        println(
            "LIVE_HEALTH_ROOT code=${rootHealth.code()} body=${rootHealth.body()} err=${rootHealth.errorBody()?.string()}"
        )
        assertEquals("Expected HTTP 200 from GET /health", 200, rootHealth.code())
        val rootBody = rootHealth.body()
        assertNotNull("Expected non-null HealthResponse body from GET /health", rootBody)
        assertEquals("ok", rootBody!!.status)
        assertEquals("shyaam-api", rootBody.service)
        assertEquals("connected", rootBody.database)
        assertTrue("Expected non-blank timestamp", rootBody.timestamp.isNotBlank())

        val v1Health = service.getV1Health()
        println(
            "LIVE_HEALTH_V1 code=${v1Health.code()} body=${v1Health.body()} err=${v1Health.errorBody()?.string()}"
        )
        assertEquals("Expected HTTP 200 from GET /v1/health", 200, v1Health.code())
        val v1Body = v1Health.body()
        assertNotNull("Expected non-null HealthResponse body from GET /v1/health", v1Body)
        assertEquals("ok", v1Body!!.status)
        assertEquals("connected", v1Body.database)
    }
}
