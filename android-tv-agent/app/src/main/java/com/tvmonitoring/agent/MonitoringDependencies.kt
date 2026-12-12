package com.tvmonitoring.agent

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.monitoring.MonitoringPoller
import com.tvmonitoring.agent.data.provider.UsageAccessProvider
import com.tvmonitoring.agent.data.provider.UsageEventsProvider
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.data.repository.UsageAccessRepository
import com.tvmonitoring.agent.data.statistics.UsageStatisticsDatabase
import com.tvmonitoring.agent.data.statistics.UsageStatisticsRepository
import com.tvmonitoring.agent.data.statistics.UsageStatisticsSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

internal class MonitoringDependencies private constructor(context: Context) {
    val sessions = MonitoringRepository()
    val usageAccess = UsageAccessRepository(UsageAccessProvider(context))
    val statistics = UsageStatisticsRepository(
        { UsageStatisticsDatabase.open(context).usage() },
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    init {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = statistics.updateDay()
            },
            IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
    val poller = MonitoringPoller(
        sessions,
        permission = ::checkAccess,
        query = UsageEventsProvider(context)::query,
        wallClock = System::currentTimeMillis,
        elapsedClock = SystemClock::elapsedRealtime,
        statistics = { startedAt -> UsageStatisticsSession(startedAt, statistics::record, statistics::markIncomplete) },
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
