package com.tvmonitoring.agent.data.repository

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.provider.Settings
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.provider.UsageAccessProvider
import com.tvmonitoring.agent.ui.navigation.UsageAccessSettingsNavigator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageAccessTest {
    @Test fun allowedIsGranted() = assertMode(AppOpsManager.MODE_ALLOWED, UsageAccessStatus.GRANTED)
    @Test fun ignoredIsNotGranted() = assertMode(AppOpsManager.MODE_IGNORED, UsageAccessStatus.NOT_GRANTED)
    @Test fun erroredIsNotGranted() = assertMode(AppOpsManager.MODE_ERRORED, UsageAccessStatus.NOT_GRANTED)
    @Test fun defaultWithPermissionIsGranted() = assertMode(AppOpsManager.MODE_DEFAULT, UsageAccessStatus.GRANTED, true)
    @Test fun defaultWithoutPermissionIsNotGranted() = assertMode(AppOpsManager.MODE_DEFAULT, UsageAccessStatus.NOT_GRANTED)
    @Test fun unrecognizedModeIsUnknown() = assertMode(Int.MAX_VALUE, UsageAccessStatus.UNKNOWN)
    @Test fun missingServiceIsUnknown() = assertMode(null, UsageAccessStatus.UNKNOWN)

    @Test
    fun queryFailurePublishesUnknown() = runBlocking {
        val repository = UsageAccessRepository(UsageAccessProvider({ throw SecurityException() }, { false }))
        repository.refresh()
        assertEquals(UsageAccessStatus.UNKNOWN, repository.state.value.snapshot?.status)
        assertFalse(repository.state.value.checking)
    }

    @Test
    fun refreshDetectsGrant() = assertTransition(
        AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ALLOWED,
        UsageAccessStatus.NOT_GRANTED, UsageAccessStatus.GRANTED,
    )

    @Test
    fun refreshDetectsRevocation() = assertTransition(
        AppOpsManager.MODE_ALLOWED, AppOpsManager.MODE_IGNORED,
        UsageAccessStatus.GRANTED, UsageAccessStatus.NOT_GRANTED,
    )

    @Test
    fun overlappingChecksPublishTheMostRecentResult() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val repository = UsageAccessRepository(UsageAccessProvider({
            if (calls.incrementAndGet() == 1) {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                AppOpsManager.MODE_IGNORED
            } else {
                AppOpsManager.MODE_ALLOWED
            }
        }, { false }))
        val first = launch(Dispatchers.Default) { repository.refresh() }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val next = launch(start = CoroutineStart.UNDISPATCHED) { repository.refresh() }
            assertTrue(repository.state.value.checking)
            assertEquals(1, calls.get())
            release.countDown()
            next.join()
        } finally {
            release.countDown()
            first.join()
        }
        assertEquals(2, calls.get())
        assertEquals(UsageAccessStatus.GRANTED, repository.state.value.snapshot?.status)
    }

    @Test
    fun opensUsageAccessSettings() {
        val actions = mutableListOf<String?>()
        val navigator = UsageAccessSettingsNavigator { actions += it.action }
        assertTrue(navigator.openUsageAccess())
        assertEquals(listOf(Settings.ACTION_USAGE_ACCESS_SETTINGS), actions)
    }

    @Test
    fun absentUsageSettingsLeavesGeneralSettingsAsAnExplicitFallback() {
        val actions = mutableListOf<String?>()
        val navigator = UsageAccessSettingsNavigator {
            actions += it.action
            if (it.action == Settings.ACTION_USAGE_ACCESS_SETTINGS) throw ActivityNotFoundException()
        }
        assertFalse(navigator.openUsageAccess())
        assertEquals(listOf(Settings.ACTION_USAGE_ACCESS_SETTINGS), actions)
        assertTrue(navigator.openAndroidSettings())
        assertEquals(listOf(Settings.ACTION_USAGE_ACCESS_SETTINGS, Settings.ACTION_SETTINGS), actions)
    }

    @Test
    fun settingsFailureDoesNotChangePermissionSnapshot() = runBlocking {
        val repository = UsageAccessRepository(
            UsageAccessProvider({ AppOpsManager.MODE_ALLOWED }, { false }),
        )
        repository.refresh()
        val previous = repository.state.value.snapshot
        val navigator = UsageAccessSettingsNavigator { throw SecurityException() }

        assertFalse(navigator.openUsageAccess())
        repository.reportSettingsNotice(SettingsNotice.UsageSettingsUnavailable)
        assertFalse(navigator.openAndroidSettings())
        repository.reportSettingsNotice(SettingsNotice.AndroidSettingsUnavailable)

        assertEquals(previous, repository.state.value.snapshot)
        assertEquals(SettingsNotice.AndroidSettingsUnavailable, repository.state.value.settingsNotice)
    }

    private fun assertMode(mode: Int?, expected: UsageAccessStatus, permission: Boolean = false) {
        assertEquals(expected, UsageAccessProvider({ mode }, { permission }).check())
    }

    private fun assertTransition(
        startMode: Int,
        endMode: Int,
        initialStatus: UsageAccessStatus,
        finalStatus: UsageAccessStatus,
    ) = runBlocking {
        var mode = startMode
        val repository = UsageAccessRepository(UsageAccessProvider({ mode }, { false }))
        repository.refresh()
        assertEquals(initialStatus, repository.state.value.snapshot?.status)
        mode = endMode
        repository.refresh()
        assertEquals(finalStatus, repository.state.value.snapshot?.status)
    }
}
