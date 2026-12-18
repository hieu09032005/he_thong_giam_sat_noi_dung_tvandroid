package com.tvmonitoring.agent.data.backend

import com.tvmonitoring.agent.data.model.DeviceInfo
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.statistics.DailyAppUsage
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject

internal data class BackendDeviceProfile(val deviceId: Long, val agentId: String, val deviceName: String)
internal data class RemotePolicy(
    val id: Long, val packageName: String, val policyType: String,
    val dailyLimitMinutes: Int?, val enabled: Boolean, val version: Long,
)
internal data class BackendSyncResult(
    val policyRevision: Long, val policiesChanged: Boolean, val policies: List<RemotePolicy>?,
)
internal class BackendHttpFailure(val code: Int, val retryAfterMillis: Long? = null) : IOException()

internal class BackendAgentClient(timeoutMillis: Long = 10_000) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMillis, TimeUnit.MILLISECONDS).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun pair(url: HttpUrl, pairingCode: String, agentId: String, deviceName: String): BackendCredential =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("pairingCode", pairingCode).put("agentId", agentId)
                .put("deviceName", deviceName).toString().toRequestBody(jsonType)
            val response = execute(url.newBuilder().addPathSegments("api/v1/devices/pair").build(), null, body, "POST")
            val objectBody = JSONObject(response)
            val id = objectBody.optLong("deviceId", -1L)
            val returnedAgent = objectBody.optString("agentId")
            val token = objectBody.optString("deviceToken")
            if (id <= 0 || returnedAgent != agentId || !token.startsWith("dev_")) throw IOException("Invalid pairing response")
            BackendCredential(url.toString(), agentId, id, token, 1L)
        }

    suspend fun verify(credential: BackendCredential): BackendDeviceProfile = withContext(Dispatchers.IO) {
        val response = execute(credential.url().newBuilder().addPathSegments("api/v1/devices/me").build(), credential.deviceToken, null, "GET")
        val body = JSONObject(response)
        val id = body.optLong("id", -1L)
        val agent = body.optString("agentId")
        if (id != credential.deviceId || agent != credential.agentId) throw IOException("Device identity mismatch")
        BackendDeviceProfile(id, agent, body.optString("deviceName", "TVMonitoring Agent"))
    }

    suspend fun sync(credential: BackendCredential, request: JSONObject): BackendSyncResult = withContext(Dispatchers.IO) {
        val body = execute(credential.url().newBuilder().addPathSegments("api/v1/devices/me/sync").build(),
            credential.deviceToken, request.toString().toRequestBody(jsonType), "POST")
        val value = JSONObject(body)
        if (value.getString("status") != "SYNCED" || value.getLong("deviceId") != credential.deviceId) {
            throw IOException("Invalid synchronization response")
        }
        request.optJSONObject("policyMutation")?.let {
            if (value.optString("acknowledgedMutationId") != it.getString("mutationId"))
                throw IOException("Missing policy mutation acknowledgement")
        }
        val changed = value.getBoolean("policiesChanged")
        val revision = value.optLong("policyRevision", -1L)
        if (revision < 0L) throw IOException("Invalid policy revision")
        val known = request.optLong("knownPolicyRevision", -1L)
        if (revision < known || changed != (revision != known)) throw IOException("Inconsistent policy revision")
        val policies = if (changed) readPolicies(value.getJSONArray("policies")) else null
        BackendSyncResult(revision, changed, policies)
    }

    fun deviceInfo(info: DeviceInfo, capturedAt: String): JSONObject = JSONObject().apply {
        put("capturedAt", capturedAt); put("manufacturer", info.manufacturer); put("brand", info.brand)
        put("model", info.model); put("deviceCodeName", info.deviceCodeName); put("androidVersion", info.androidVersion)
        put("sdkInt", info.sdkVersion); put("supportedAbis", JSONArray(info.supportedAbis)); put("availableProcessors", info.availableProcessors)
        putNullable("totalRamBytes", info.totalRamBytes); putNullable("availableRamBytes", info.availableRamBytes)
        putNullable("totalStorageBytes", info.totalDataStorageBytes); putNullable("availableStorageBytes", info.availableDataStorageBytes)
        put("screenWidth", info.displayWidthPx); put("screenHeight", info.displayHeightPx); put("isTelevisionMode", info.isTelevisionMode)
    }

    fun inventory(apps: List<InstalledAppInfo>, capturedAt: String): JSONObject = JSONObject().apply {
        put("capturedAt", capturedAt)
        put("applications", JSONArray().also { array -> apps.forEach { app -> array.put(JSONObject().apply {
            put("packageName", app.packageName); putNullable("appName", app.appName); putNullable("versionName", app.versionName)
            putNullable("versionCode", app.versionCode); put("isSystemApp", app.isSystemApp); put("isUpdatedSystemApp", app.isUpdatedSystemApp)
            putNullable("isEnabled", app.isEnabled)
            putNullable("firstInstallAt", app.firstInstallTime)
            putNullable("lastUpdateAt", app.lastUpdateTime)
            put("hasTvLauncher", app.hasTvLauncher); put("hasStandardLauncher", app.hasStandardLauncher)
        }) } })
    }

    fun usage(rows: List<DailyAppUsage>): JSONArray = JSONArray().also { array -> rows.forEach { row ->
        array.put(JSONObject().apply {
            put("packageName", row.packageName); put("usageDate", row.usageDate)
            put("totalForegroundMillis", row.totalForegroundMillis); put("launchCount", row.launchCount)
            putNullable("lastUsedAt", row.lastUsedAt?.let { Instant.ofEpochMilli(it).toString() })
            put("sourceUpdatedAt", Instant.ofEpochMilli(row.updatedAt).toString())
        })
    } }

    private fun execute(url: HttpUrl, token: String?, body: okhttp3.RequestBody?, method: String): String {
        val request = Request.Builder().url(url).method(method, body)
            .header("Accept", "application/json").apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val retry = response.header("Retry-After")?.toLongOrNull()?.coerceIn(0, 86_400)?.times(1000)
                throw BackendHttpFailure(response.code, retry)
            }
            return response.body?.string()?.takeIf { it.length <= MAX_RESPONSE_BYTES }
                ?: throw IOException("Empty or oversized Backend response")
        }
    }

    private fun readPolicies(array: JSONArray): List<RemotePolicy> = buildList {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val id = item.optLong("id", -1L)
            val packageName = item.optString("packageName")
            val type = item.optString("policyType")
            val version = item.optLong("version", -1L)
            if (id <= 0 || packageName.isBlank() || version <= 0 ||
                type !in setOf("DAILY_TIME_LIMIT", "ALWAYS_RESTRICTED")) throw IOException("Invalid policy response")
            val limit = if (item.isNull("dailyLimitMinutes")) null else item.optInt("dailyLimitMinutes", -1)
            if (type == "DAILY_TIME_LIMIT" && (limit == null || limit !in 1..1440)) throw IOException("Invalid policy limit")
            if (type == "ALWAYS_RESTRICTED" && limit != null) throw IOException("Invalid restricted policy")
            add(RemotePolicy(id, packageName, type, limit, item.getBoolean("enabled"), version))
        }
    }

    private fun BackendCredential.url(): HttpUrl = backendUrl.toHttpUrl()

    private fun JSONObject.putNullable(name: String, value: Any?): JSONObject = apply {
        if (value == null) put(name, JSONObject.NULL) else put(name, value)
    }

    private companion object { const val MAX_RESPONSE_BYTES = 1_048_576 }
}
