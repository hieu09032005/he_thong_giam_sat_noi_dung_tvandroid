package com.tvmonitoring.agent.data.backend

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Headers

internal enum class HealthStatus(val label: String) {
    NotConfigured("Not Configured"), NotTested("Not Tested"), Checking("Checking"),
    Connected("Connected"), NoNetwork("No Network"), ConnectionFailed("Connection Failed"),
    Timeout("Timeout"), InvalidUrl("Invalid URL"), ServerError("Server Error"),
    InvalidResponse("Invalid Response"), TlsError("TLS Error")
}

internal data class HealthResult(val status: HealthStatus, val httpCode: Int? = null)

internal class BackendHealthClient(timeoutMillis: Long = 8_000) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(minOf(timeoutMillis, 5_000), TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val body = response.body ?: return@addInterceptor response
            if (!response.isSuccessful) {
                body.close()
                return@addInterceptor response.newBuilder().body("".toResponseBody()).build()
            }
            try {
                if (body.contentLength() > MAX_HEALTH_BYTES || body.source().request(MAX_HEALTH_BYTES + 1)) {
                    throw HealthBodyTooLarge()
                }
                response
            } catch (failure: IOException) {
                body.close()
                throw failure
            }
        }.build()

    private var baseUrl: HttpUrl? = null
    private var api: BackendHealthApi? = null

    @Synchronized
    private fun apiFor(url: HttpUrl): BackendHealthApi {
        if (baseUrl == url) api?.let { return it }
        return Retrofit.Builder().baseUrl(url).client(http).build().create(BackendHealthApi::class.java).also {
            baseUrl = url
            api = it
        }
    }

    suspend fun check(url: HttpUrl): HealthResult = try {
        val response = apiFor(url).health()
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            HealthResult(HealthStatus.ServerError, response.code())
        } else {
            val body = response.body()?.use { it.string() }
            val status = body?.let { (Json.parseToJsonElement(it) as? JsonObject)?.get("status") } as? JsonPrimitive
            HealthResult(if (status?.isString == true && status.content == "UP") HealthStatus.Connected else HealthStatus.InvalidResponse)
        }
    } catch (_: SerializationException) {
        HealthResult(HealthStatus.InvalidResponse)
    } catch (error: IOException) {
        currentCoroutineContext().ensureActive()
        HealthResult(when (error) {
            is HealthBodyTooLarge -> HealthStatus.InvalidResponse
            is SSLException -> HealthStatus.TlsError
            is InterruptedIOException -> HealthStatus.Timeout
            else -> HealthStatus.ConnectionFailed
        })
    }

    private class HealthBodyTooLarge : ProtocolException("Health response exceeds the size limit")

    private companion object { const val MAX_HEALTH_BYTES = 8_192L }
}

internal interface BackendHealthApi {
    // Temporary contract until the repository has a Backend API.
    @Headers("Accept: application/json")
    @GET("api/v1/health")
    suspend fun health(): Response<ResponseBody>
}
