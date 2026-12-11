package com.tvmonitoring.agent.data.repository

import android.content.pm.PackageManager
import com.tvmonitoring.agent.data.model.AppFilter
import com.tvmonitoring.agent.data.model.ApplicationsSnapshot
import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.provider.collectLauncherApps
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledAppRepositoryTest {
    @Test
    fun mergesDuplicatePackagesAndLauncherFlags() {
        val reads = mutableListOf<String>()
        val apps = collectLauncherApps(listOf("both", "both"), listOf("both", "standard")) { pkg, tv, standard ->
            reads += pkg
            app(pkg).copy(hasTvLauncher = tv, hasStandardLauncher = standard)
        }
        assertEquals(listOf("both", "standard"), reads)
        assertTrue(apps[0].hasTvLauncher && apps[0].hasStandardLauncher)
        assertFalse(apps[1].hasTvLauncher)
        assertTrue(apps[1].hasStandardLauncher)
    }

    @Test
    fun classifiesUserAndSystemPackages() {
        assertFalse(app("user").isSystem)
        assertTrue(app("system").copy(isSystemApp = true).isSystem)
    }

    @Test
    fun countsUpdatedSystemPackageAsSystem() {
        assertTrue(app("updated").copy(isUpdatedSystemApp = true).isSystem)
    }

    @Test
    fun sortsByNameThenPackageName() = runBlocking {
        val repository = InstalledAppRepository {
            listOf(app("z", "Alpha"), app("x", "beta"), app("a", "alpha"))
        }
        repository.refresh()
        assertEquals(listOf("a", "z", "x"), repository.state.value.snapshot?.apps?.map { it.packageName })
    }

    @Test
    fun filtersTheCurrentSnapshot() {
        val user = app("user")
        val system = app("system").copy(isSystemApp = true)
        val updated = app("updated").copy(isUpdatedSystemApp = true)
        val all = listOf(user, system, updated)
        assertEquals(all, AppFilter.All.apply(all))
        assertEquals(listOf(user), AppFilter.User.apply(all))
        assertEquals(listOf(system, updated), AppFilter.System.apply(all))
    }

    @Test
    fun calculatesCounts() {
        val snapshot = ApplicationsSnapshot(listOf(app("first"), app("second").copy(isSystemApp = true)))
        assertEquals(2, snapshot.total)
        assertEquals(1, snapshot.user)
        assertEquals(1, snapshot.system)
    }

    @Test
    fun successfulEmptyQueryHasAZeroCountSnapshot() = runBlocking {
        val repository = InstalledAppRepository { emptyList() }
        repository.refresh()
        assertTrue(repository.state.value is ApplicationsUiState.Ready)
        assertEquals(0, repository.state.value.snapshot?.total)
    }

    @Test
    fun failuresRemainDistinctFromEmptyAndPreserveLastSnapshot() = runBlocking {
        var fail = true
        val repository = InstalledAppRepository {
            if (fail) throw SecurityException("Package query failed")
            listOf(app("visible"))
        }
        repository.refresh()
        assertTrue(repository.state.value is ApplicationsUiState.Error)
        assertNull(repository.state.value.snapshot)
        fail = false
        repository.refresh()
        val previous = repository.state.value.snapshot
        fail = true
        repository.refresh()
        assertTrue(repository.state.value is ApplicationsUiState.Error)
        assertEquals(previous, repository.state.value.snapshot)
    }

    @Test
    fun skipsPackageThatDisappearsDuringQuery() {
        val apps = collectLauncherApps(listOf("removed", "present"), emptyList()) { pkg, _, _ ->
            if (pkg == "removed") throw PackageManager.NameNotFoundException(pkg)
            app(pkg)
        }
        assertEquals(listOf("present"), apps.map { it.packageName })
    }

    @Test
    fun concurrentRefreshIsCoalescedAndNextRefreshUpdatesSnapshot() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var calls = 0
        val repository = InstalledAppRepository {
            val call = ++calls
            if (call == 2) {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }
            listOf(app("package-$call"))
        }
        repository.refresh()
        val first = launch(Dispatchers.Default) { repository.refresh() }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(repository.state.value is ApplicationsUiState.Refreshing)
            assertEquals("package-1", repository.state.value.snapshot?.apps?.single()?.packageName)
            repository.refresh()
        } finally {
            release.countDown()
            first.join()
        }
        assertEquals(2, calls)
        assertEquals("package-2", repository.state.value.snapshot?.apps?.single()?.packageName)
        repository.refresh()
        assertEquals("package-3", repository.state.value.snapshot?.apps?.single()?.packageName)
    }

    private fun app(packageName: String, name: String = packageName) = InstalledAppInfo(
        appName = name,
        packageName = packageName,
        versionName = null,
        versionCode = null,
        isSystemApp = false,
        isUpdatedSystemApp = false,
        isEnabled = true,
        firstInstallTime = null,
        lastUpdateTime = null,
        hasTvLauncher = true,
        hasStandardLauncher = false,
    )
}
