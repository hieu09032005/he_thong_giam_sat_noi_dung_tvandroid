package com.tvmonitoring.agent.data.repository

import android.content.Context
import com.tvmonitoring.agent.data.local.AgentIdentityStorage
import com.tvmonitoring.agent.data.local.SharedPreferencesAgentIdentityStorage
import com.tvmonitoring.agent.data.model.AgentIdentity
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AgentIdentityRepository(private val storage: AgentIdentityStorage) {
    private val lock = Any()
    private var savedIdentity: AgentIdentity? = null
    private var pendingId: String? = null

    suspend fun load(): Result<AgentIdentity> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try {
                Result.success(loadOrCreate())
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }

    private fun loadOrCreate(): AgentIdentity {
        savedIdentity?.let { return it }

        // A failed commit can leave a value in the SharedPreferences in-memory cache.
        // Retry that write before reading preferences or exposing its value.
        val id = pendingId ?: storage.readAgentId()?.takeIf(::isValidAgentId)
        if (id != null && pendingId == null) {
            return AgentIdentity(id).also { savedIdentity = it }
        }

        val idToSave = id ?: UUID.randomUUID().toString()
        pendingId = idToSave
        if (!storage.writeAgentId(idToSave)) {
            throw IOException("Could not persist the Agent ID")
        }
        pendingId = null
        return AgentIdentity(idToSave).also { savedIdentity = it }
    }

    private fun isValidAgentId(value: String): Boolean {
        val uuid = try {
            UUID.fromString(value)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return uuid.toString().equals(value, ignoreCase = true) &&
            uuid.version() == 4 && uuid.variant() == 2
    }

    companion object {
        private var instance: AgentIdentityRepository? = null

        @Synchronized
        fun getInstance(context: Context): AgentIdentityRepository =
            instance ?: AgentIdentityRepository(SharedPreferencesAgentIdentityStorage(context))
                .also { instance = it }
    }
}
