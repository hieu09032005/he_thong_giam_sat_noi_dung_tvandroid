package com.tvmonitoring.agent.data.local

import android.annotation.SuppressLint
import android.content.Context

internal interface AgentIdentityStorage {
    fun readAgentId(): String?
    fun writeAgentId(agentId: String): Boolean
}

internal class SharedPreferencesAgentIdentityStorage(context: Context) : AgentIdentityStorage {
    private val applicationContext = context.applicationContext
    private val preferences by lazy {
        applicationContext.getSharedPreferences("agent_identity", Context.MODE_PRIVATE)
    }

    override fun readAgentId(): String? = try {
        preferences.getString(AGENT_ID_KEY, null)
    } catch (_: ClassCastException) {
        null
    }

    // The KTX edit extension does not return the commit result.
    @SuppressLint("UseKtx")
    override fun writeAgentId(agentId: String): Boolean =
        preferences.edit().putString(AGENT_ID_KEY, agentId).commit()

    private companion object {
        const val AGENT_ID_KEY = "agent_id"
    }
}
