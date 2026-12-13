package com.tvmonitoring.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.tvmonitoring.agent.MainActivity
import com.tvmonitoring.agent.MonitoringDependencies
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class AppUsageMonitoringService : Service() {
    private val dependencies by lazy { MonitoringDependencies.get(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var owner: Long? = null
    private var latestStartId = 0
    private var polling: Job? = null
    private var watching: Job? = null
    private var evaluating: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val token = intent?.getLongExtra(EXTRA_TOKEN, 0L) ?: 0L
        val sessions = dependencies.sessions
        if (intent?.action != ACTION_START) {
            if (owner == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }

        if (owner == token && sessions.active(token)) return START_NOT_STICKY

        try {
            val notification = notification(token)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: RuntimeException) {
            sessions.stop(token, MonitoringStatus.ERROR, "Android could not start the monitoring service.")
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        if (!sessions.running(token)) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        val startedAt = checkNotNull(sessions.state.value.startedAt)
        owner = token
        watching?.cancel()
        evaluating?.cancel()
        val previous = polling
        polling = scope.launch {
            previous?.cancelAndJoin()
            dependencies.poller.run(token, startedAt)
        }
        evaluating = scope.launch {
            dependencies.policies.evaluateWhileRunning(
                sessions.state,
                dependencies.usageAccess.state.map { it.snapshot?.status },
            ) {
                sessions.active(token) && sessions.state.value.status == MonitoringStatus.RUNNING &&
                    dependencies.usageAccess.state.value.snapshot?.status == UsageAccessStatus.GRANTED
            }
        }
        watching = scope.launch {
            sessions.state.first { !sessions.active(token) }
            if (owner == token) {
                polling?.cancel()
                evaluating?.cancel()
                stopSelfResult(latestStartId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        owner?.let { dependencies.sessions.stop(it) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun notification(token: Long): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "App monitoring", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getActivity(
            this, token.toInt(),
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_AUTHENTICATE_STOP)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_MONITORING_TOKEN, token),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle("App monitoring")
            .setContentText("TVMonitoring Agent is observing app activity for this session.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Authenticate to stop", stop).build())
            .build()
    }

    companion object {
        private const val ACTION_START = "com.tvmonitoring.agent.monitoring.START"
        private const val EXTRA_TOKEN = "session_token"
        private const val CHANNEL_ID = "app_monitoring"
        private const val NOTIFICATION_ID = 611

        internal fun startIntent(context: Context, token: Long): Intent =
            Intent(context, AppUsageMonitoringService::class.java).setAction(ACTION_START).putExtra(EXTRA_TOKEN, token)
    }
}
