package com.tvmonitoring.agent

import android.content.Context
import android.os.SystemClock
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.monitoring.MonitoringPoller
import com.tvmonitoring.agent.data.provider.UsageAccessProvider
import com.tvmonitoring.agent.data.provider.UsageEventsProvider
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.data.repository.UsageAccessRepository

internal class MonitoringDependencies private constructor(context: Context) {
    val sessions = MonitoringRepository()
    val usageAccess = UsageAccessRepository(UsageAccessProvider(context))
    val poller = MonitoringPoller(
        sessions,
        permission = ::checkAccess,
        query = UsageEventsProvider(context)::query,
        wallClock = System::currentTimeMillis,
        elapsedClock = SystemClock::elapsedRealtime,
    )

    suspend fun checkAccess(): UsageAccessStatus {
        usageAccess.refresh()
        return usageAccess.state.value.snapshot?.status ?: UsageAccessStatus.UNKNOWN
    }

    companion object {
        private var instance: MonitoringDependencies? = null

        @Synchronized
        fun get(context: Context): MonitoringDependencies =
            instance ?: MonitoringDependencies(context.applicationContext).also { instance = it }
    }
}
