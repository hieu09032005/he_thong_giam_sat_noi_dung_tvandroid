package com.tvmonitoring.agent.data.backend

import com.tvmonitoring.agent.data.parent.ParentSession
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl

internal data class BackendConnectionState(
    val url: HttpUrl? = null,
    val health: HealthResult = HealthResult(HealthStatus.NotConfigured),
    val lastSuccess: Long? = null,
    val loading: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
)

internal class BackendConnection(
    private val scope: CoroutineScope,
    val addressPolicy: BackendUrlPolicy,
    private val storage: BackendUrlStorage,
    private val session: ParentSession,
    private val healthCheck: suspend (HttpUrl) -> HealthResult,
    private val networkStatus: () -> NetworkStatus,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(BackendConnectionState())
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private var generation = 0L

    init {
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { storage.read() }
                val url = saved?.let(addressPolicy::normalize)
                val status = when {
                    url != null -> HealthStatus.NotTested
                    saved != null -> HealthStatus.InvalidUrl
                    else -> HealthStatus.NotConfigured
                }
                mutableState.value = BackendConnectionState(url, HealthResult(status), loading = false)
            } catch (_: IOException) {
                mutableState.value = BackendConnectionState(loading = false, error = "Saved Backend URL could not be read.")
            }
        }
    }

    // Called on the same main dispatcher as the owning scope.
    fun save(draft: String) {
        val page = state.value
        if (!session.authorized() || page.loading || page.saving) return
        val url = addressPolicy.normalize(draft)
        if (url == null) {
            mutableState.value = page.copy(error = "Enter a valid Backend URL.")
            return
        }
        if (url == page.url) return
        val ticket = session.ticket()
        cancelCheck()
        mutableState.value = state.value.copy(saving = true, error = null)
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    storage.save(url) { session.current(ticket) && session.authorized() }
                }
                if (saved) mutableState.value = BackendConnectionState(url, HealthResult(HealthStatus.NotTested), loading = false)
            } catch (_: IOException) {
                mutableState.value = state.value.copy(error = "Backend URL could not be saved.")
            } finally {
                mutableState.value = state.value.copy(saving = false)
            }
        }
    }

    fun test(draft: String) {
        val page = state.value
        val url = page.url ?: return
        if (!session.authorized() || !canTestBackend(page, addressPolicy.normalize(draft))) return
        if (networkStatus() == NetworkStatus.NoNetwork && url.host !in setOf("localhost", "127.0.0.1")) {
            mutableState.value = page.copy(health = HealthResult(HealthStatus.NoNetwork), error = null)
            return
        }
        val id = ++generation
        val ticket = session.ticket()
        mutableState.value = page.copy(health = HealthResult(HealthStatus.Checking), error = null)
        request = scope.launch {
            val result = healthCheck(url)
            val current = state.value
            if (id == generation && current.url == url) {
                mutableState.value = if (!session.current(ticket) || !session.authorized()) {
                    current.copy(health = HealthResult(HealthStatus.NotTested))
                } else current.copy(
                    health = result,
                    lastSuccess = if (result.status == HealthStatus.Connected) wallClock() else current.lastSuccess,
                )
            }
        }
    }

    fun cancelCheck() {
        generation++
        request?.cancel()
        request = null
        val page = state.value
        if (page.health.status == HealthStatus.Checking) {
            mutableState.value = page.copy(health = HealthResult(HealthStatus.NotTested))
        }
    }
}

internal fun canTestBackend(state: BackendConnectionState, draft: HttpUrl?): Boolean =
    !state.loading && !state.saving && state.health.status != HealthStatus.Checking &&
        draft != null && draft == state.url
