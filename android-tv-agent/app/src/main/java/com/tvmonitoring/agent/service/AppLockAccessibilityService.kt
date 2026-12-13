package com.tvmonitoring.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.tvmonitoring.agent.MainActivity
import com.tvmonitoring.agent.MonitoringDependencies
import com.tvmonitoring.agent.data.applock.*
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.parent.AppPolicy
import com.tvmonitoring.agent.data.parent.ParentResult
import com.tvmonitoring.agent.data.parent.protectedPackages
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class AppLockAccessibilityService : AccessibilityService() {
    private val dependencies by lazy { MonitoringDependencies.get(this) }
    private val store get() = dependencies.appLock
    private var scope: CoroutineScope? = null
    private var receiverRegistered = false
    private var foreground: String? = null
    private var foregroundNotBefore = 0L
    private var protected = emptySet<String>()
    private var policies: List<AppPolicy>? = null
    private var usage: Pair<LocalDate, Map<String, Long>>? = null
    private var overlay: AppLockWindow? = null
    private var shown = false
    private val episode = RestrictionEpisode()
    private var challenge: UnlockChallenge? = null
    private var proof: UnlockChallenge? = null
    private var generation = 0L
    private var wake: Job? = null

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> forgetForeground()
                else -> {
                    dependencies.policies.updateDay()
                    evaluate()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        disconnect()
        foregroundNotBefore = SystemClock.uptimeMillis()
        store.update { it.copy(connected = true) }
        ContextCompat.registerReceiver(this, events, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        dependencies.policies.updateDay()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { serviceScope ->
            serviceScope.launch {
                dependencies.policies.enforcementPolicies.collect {
                    policies = it
                    val valid = it.orEmpty().filter(AppPolicy::isEnabled).associateBy(AppPolicy::packageName)
                    store.update { state ->
                        state.copy(policies = it, grants = state.grants.filterValues { grant ->
                            valid[grant.key.packageName]?.lockKey == grant.key
                        })
                    }
                    evaluate()
                }
            }
            serviceScope.launch {
                combine(dependencies.policies.enforcementUsage, dependencies.sessions.state, dependencies.usageAccess.state) {
                    recorded, _, _ -> recorded
                }.collect {
                    usage = it
                    evaluate()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (scope == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventTime < foregroundNotBefore) return
        val name = event.packageName?.toString()
        val overlayEvent = overlay != null && name == packageName &&
            event.className?.toString() != MainActivity::class.java.name
        if (overlayEvent) return
        if (name.isNullOrBlank() || !screenAvailable()) {
            forgetForeground()
            return
        }
        if (name != foreground) {
            foreground = name
            episode.reset()
            dismiss()
            protected = protectedPackages(this) +
                getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        }
        evaluate()
    }

    override fun onInterrupt() = forgetForeground()

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        scope?.cancel()
        scope = null
        if (receiverRegistered) {
            unregisterReceiver(events)
            receiverRegistered = false
        }
        forgetForeground()
        usage = null
        policies = null
        store.update { it.copy(connected = false, policies = null, recordedAvailable = false, grants = emptyMap()) }
    }

    private fun screenAvailable(): Boolean = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun forgetForeground() {
        foregroundNotBefore = SystemClock.uptimeMillis()
        foreground = null
        episode.reset()
        dismiss()
    }

    private fun decision(now: Long, day: LocalDate): LockDecision {
        val name = foreground ?: return LockDecision.Allowed
        val policy = policies?.firstOrNull { it.packageName == name }
        return evaluateAppLock(
            EnforcementInput(
                name, policy, name in protected, scope != null && screenAvailable(),
                dependencies.sessions.state.value.status == MonitoringStatus.RUNNING,
                dependencies.usageAccess.state.value.snapshot?.status == UsageAccessStatus.GRANTED,
                day, usage?.first, usage?.second?.get(name), store.state.value.grants[name], now,
            ),
        )
    }

    private fun evaluate() {
        val now = SystemClock.elapsedRealtime()
        val day = LocalDate.now()
        if (store.state.value.recordedAvailable != (usage?.first == day)) {
            store.update { it.copy(recordedAvailable = usage?.first == day) }
        }
        val expired = store.state.value.grants.values.filter { it.expiresAt <= now }
        if (expired.isNotEmpty()) {
            store.update { it.copy(grants = it.grants - expired.map { grant -> grant.key.packageName }.toSet()) }
            expired.forEach { store.log(EnforcementEventType.Expired, it.key.packageName, "Allowance ended") }
        }
        if (challenge?.let { now >= it.expiresAt } == true) cancelChallenge("Unlock request expired.")
        when (val decision = decision(now, day)) {
            is LockDecision.Restricted -> showRestriction(decision)
            is LockDecision.Warning -> {
                dismiss()
                episode.reset()
                warn(decision)
            }
            else -> {
                dismiss()
                episode.reset()
            }
        }
        scheduleWake()
    }

    private fun scheduleWake() {
        wake?.cancel()
        val next = sequenceOf(
            challenge?.expiresAt,
            store.state.value.grants.values.minOfOrNull(UnlockGrant::expiresAt),
        ).filterNotNull().minOrNull() ?: return
        wake = scope?.launch {
            delay((next - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
            wake = null
            evaluate()
        }
    }

    private fun warn(warning: LockDecision.Warning) {
        if (!store.rememberWarning(warning)) return
        val name = warning.key.packageName
        try {
            Toast.makeText(this, "${appLabel(this, name)}: ${warning.minutes} min or less remaining.", Toast.LENGTH_SHORT).show()
            store.log(EnforcementEventType.Warning, name, "${warning.minutes} minute threshold")
        } catch (_: RuntimeException) {
            store.log(EnforcementEventType.Failed, name, "Android could not show warning")
        }
    }

    private fun showRestriction(restriction: LockDecision.Restricted) {
        if (!episode.start(restriction.key)) {
            overlay?.restriction = restriction
            return
        }
        dismiss()
        val name = restriction.key.packageName
        store.log(EnforcementEventType.Detected, name, restriction.reason.label)
        store.log(EnforcementEventType.Attempted, name, "Accessibility overlay")
        val candidate = AppLockWindow(
            this, restriction, ::windowFocus, ::startChallenge, ::verifyPin, ::allow, ::back, ::home,
        )
        overlay = candidate
        try {
            candidate.show()
        } catch (_: RuntimeException) {
            store.log(EnforcementEventType.Failed, name, "Android rejected the lock window")
            dismiss()
            return
        }
        scope?.launch {
            delay(2_500)
            if (overlay === candidate && !shown) {
                store.log(EnforcementEventType.Failed, name, "Lock window could not receive focus")
                dismiss()
            }
        }
    }

    private fun windowFocus(focused: Boolean) {
        val window = overlay ?: return
        if (focused && !shown) {
            shown = true
            store.log(EnforcementEventType.Displayed, window.restriction.key.packageName, window.restriction.reason.label)
        } else if (!focused && shown) {
            forgetForeground()
        }
    }

    private fun dismiss() {
        challenge = null
        proof = null
        val window = overlay
        overlay = null
        shown = false
        window?.dismiss()
    }

    private fun startChallenge() {
        val window = overlay ?: return
        if (window.busy) return
        val current = currentRestriction() ?: return
        challenge = UnlockChallenge(current.key, ++generation, SystemClock.elapsedRealtime() + 120_000L)
        proof = null
        window.message = null
        window.stage = UnlockStage.Pin
        scheduleWake()
    }

    private fun currentRestriction(): LockDecision.Restricted? =
        decision(SystemClock.elapsedRealtime(), LocalDate.now()) as? LockDecision.Restricted

    private fun valid(request: UnlockChallenge): Boolean =
        shown && request.isCurrent(challenge, currentRestriction()?.key, SystemClock.elapsedRealtime())

    private fun verifyPin(pin: CharArray) {
        val request = challenge
        val window = overlay
        val serviceScope = scope
        if (request == null || window == null || serviceScope == null || !valid(request) ||
            window.stage != UnlockStage.Pin || window.busy) {
            pin.fill(' ')
            return
        }
        window.busy = true
        window.message = null
        serviceScope.launch {
            try {
                val result = dependencies.parentAuth.verify(pin)
                if (!valid(request)) return@launch
                if (request.accepts(result, challenge, currentRestriction()?.key, SystemClock.elapsedRealtime())) {
                    dependencies.policies.withCurrentLockPolicy(request.key) {
                        if (valid(request)) {
                            proof = request
                            window.stage = UnlockStage.Duration
                        }
                    }
                } else {
                    window.message = when (result) {
                        ParentResult.Incorrect -> "Incorrect PIN."
                        ParentResult.RateLimited -> "Too many attempts. Wait before retrying."
                        ParentResult.Setup -> "Set up the parent PIN in TVMonitoring Agent."
                        else -> "Parent authentication is unavailable."
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                if (valid(request)) window.message = "Parent authentication is unavailable."
            } finally {
                pin.fill(' ')
                window.busy = false
            }
        }
    }

    private fun allow(minutes: Int) {
        val request = proof ?: return
        val window = overlay ?: return
        if (minutes !in setOf(5, 15, 30, 60) || window.busy || !valid(request)) return
        window.busy = true
        scope?.launch {
            try {
                dependencies.policies.withCurrentLockPolicy(request.key) {
                    if (proof == request && valid(request)) {
                        val name = request.key.packageName
                        val grant = UnlockGrant(request.key, SystemClock.elapsedRealtime() + minutes * 60_000L)
                        store.update { it.copy(grants = it.grants + (name to grant)) }
                        store.log(EnforcementEventType.Granted, name, "$minutes minutes")
                        evaluate()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                if (valid(request)) cancelChallenge("Policy verification is unavailable.")
            } finally {
                window.busy = false
            }
        }
    }

    private fun cancelChallenge(message: String? = null) {
        challenge = null
        proof = null
        overlay?.apply {
            stage = UnlockStage.Locked
            this.message = message
        }
    }

    private fun back() {
        if (challenge != null) cancelChallenge() else home()
    }

    private fun home() {
        val window = overlay ?: return
        if (performGlobalAction(GLOBAL_ACTION_HOME)) {
            forgetForeground()
        } else {
            cancelChallenge("Android could not open Home. Use the Home button on your remote.")
            store.log(EnforcementEventType.Failed, window.restriction.key.packageName, "Return Home unavailable")
        }
    }
}

internal fun appLabel(context: Context, name: String): String = try {
    val manager = context.packageManager
    @Suppress("DEPRECATION")
    manager.getApplicationLabel(manager.getApplicationInfo(name, 0)).toString()
} catch (_: android.content.pm.PackageManager.NameNotFoundException) {
    name
} catch (_: RuntimeException) {
    name
}

internal fun readAccessibilityAccess(context: Context, connected: Boolean): AccessibilityAccess = try {
    val manager = context.getSystemService(AccessibilityManager::class.java)
    val enabled = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
        val service = it.resolveInfo?.serviceInfo
        service?.packageName == context.packageName && service.name == AppLockAccessibilityService::class.java.name
    }
    when {
        !enabled -> AccessibilityAccess.NotEnabled
        connected -> AccessibilityAccess.Connected
        else -> AccessibilityAccess.Disconnected
    }
} catch (_: RuntimeException) {
    AccessibilityAccess.Unavailable
}
