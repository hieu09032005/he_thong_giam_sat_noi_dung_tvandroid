package com.tvmonitoring.agent

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.applock.AppLockStore
import com.tvmonitoring.agent.data.backend.BackendConnection
import com.tvmonitoring.agent.data.backend.BackendHealthClient
import com.tvmonitoring.agent.data.backend.BackendNetwork
import com.tvmonitoring.agent.data.backend.BackendUrlPolicy
import com.tvmonitoring.agent.data.backend.BackendUrlStorage
import com.tvmonitoring.agent.data.parent.EncryptedParentStorage
import com.tvmonitoring.agent.data.parent.ParentAuthentication
import com.tvmonitoring.agent.data.parent.ParentSession
import com.tvmonitoring.agent.data.parent.ParentStopController
import com.tvmonitoring.agent.data.parent.PolicyRepository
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
import java.io.File

internal class MonitoringDependencies private constructor(context: Context) {
    val sessions = MonitoringRepository()
    val appLock = AppLockStore()
    val usageAccess = UsageAccessRepository(UsageAccessProvider(context))
    private val database by lazy { UsageStatisticsDatabase.open(context) }
    val parentSession = ParentSession()
    val backendNetwork by lazy { BackendNetwork(context.getSystemService(ConnectivityManager::class.java)) }
    private val backendConnection = lazy {
        BackendConnection(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            BackendUrlPolicy(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0),
            BackendUrlStorage(File(context.noBackupFilesDir, "backend_base_url")),
            parentSession,
            BackendHealthClient()::check,
            backendNetwork::current,
        )
    }

    fun backend(): BackendConnection = backendConnection.value

    fun cancelBackendCheck() {
        if (backendConnection.isInitialized()) backendConnection.value.cancelCheck()
    }

    val parentAuth = ParentAuthentication(EncryptedParentStorage(context), boot = {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    })
    val parentStop = ParentStopController(parentAuth, parentSession, sessions)
    val policies = PolicyRepository(context, { database }, parentSession)
    val statistics = UsageStatisticsRepository(
        { database.usage() },
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    init {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    statistics.updateDay()
                    policies.updateDay()
                }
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
