package com.tvmonitoring.agent.data.backend

import com.tvmonitoring.agent.data.applock.lockKey
import com.tvmonitoring.agent.data.parent.PolicyType
import com.tvmonitoring.agent.data.parent.PolicyViolation
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import java.io.File
import java.util.UUID
import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.data.parent.AppPolicy
import com.tvmonitoring.agent.data.parent.PolicySource
import com.tvmonitoring.agent.data.statistics.UsageStatisticsDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendStateTest {
    @Test fun pairedV4ImportsOnlyLocalIntentAndQuarantinesUnknownOrigins() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "v4-${UUID.randomUUID()}.db"
        val path = File(context.noBackupFilesDir, name)
        try {
            // Build the unchanged tables, then install the exact V4 policy layout in this private fixture.
            val seed = UsageStatisticsDatabase.open(context, name)
            try {
                seed.backend().writeState(BackendSyncStateEntity(generation = 3, deviceId = 5, policyRevision = 12))
            } finally { seed.close() }
            SQLiteDatabase.openDatabase(path.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
                old.execSQL("DROP TABLE app_policy")
                old.execSQL("""CREATE TABLE app_policy (packageName TEXT NOT NULL, policyType TEXT NOT NULL,
                    dailyLimitMillis INTEGER, isEnabled INTEGER NOT NULL, revision INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, source TEXT NOT NULL,
                    pairingGeneration INTEGER NOT NULL, backendPolicyId INTEGER, PRIMARY KEY(packageName, source))""")
                old.execSQL("""INSERT INTO app_policy VALUES
                    ('example.local','ALWAYS_RESTRICTED',NULL,1,55,1,1,'LOCAL',0,NULL),
                    ('example.dual','DAILY_TIME_LIMIT',3600000,1,8,1,1,'LOCAL',0,NULL),
                    ('example.dual','DAILY_TIME_LIMIT',1800000,1,2,1,1,'REMOTE',3,7),
                    ('example.remote','ALWAYS_RESTRICTED',NULL,1,1,1,1,'REMOTE',3,8),
                    ('example.legacy','ALWAYS_RESTRICTED',NULL,1,10,1,1,'BOTH',3,9)""")
                old.version = 4
            }
            val db = UsageStatisticsDatabase.open(context, name)
            try {
                val dao = db.policies()
                assertEquals(1800000L, dao.find("example.dual")?.dailyLimitMillis)
                dao.importRules()
                assertEquals(2, dao.pending(3).size)
                assertEquals(0L, dao.find("example.local")?.expectedVersion)
                assertEquals(2L, dao.find("example.dual")?.expectedVersion)
                assertEquals("CONFLICT", dao.find("example.legacy")?.source)
                dao.applyRemoteSnapshot(3, emptyList(), 99)
                assertTrue(dao.find("example.remote") == null)
                assertEquals(1800000L, dao.find("example.dual")?.dailyLimitMillis)
            } finally { db.close() }
        } finally { context.deleteDatabase(path.absolutePath) }
    }

    @Test fun unifiedOutboxSurvivesRestartAndConflicts() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "outbox-${UUID.randomUUID()}.db"
        val pkg = "com.example.game"
        var db = UsageStatisticsDatabase.open(context, name)
        try {
            db.policies().save(pkg, PolicyType.DAILY_TIME_LIMIT, 600000, true, null, 1) { true }
            db.backend().writeState(BackendSyncStateEntity(generation = 1, deviceId = 42, policyRevision = 5))
            val server = AppPolicy(pkg, "DAILY_TIME_LIMIT", 1200000, true, 4, 1, 1, backendPolicyId = 8)
            db.policies().applyRemoteSnapshot(1, listOf(server), 1)
            db.policies().importRules()
            val draft = db.policies().pending(1).single()
            assertEquals(4L, draft.expectedVersion)
            assertEquals(600000L, draft.dailyLimitMillis)
            db.close()
            db = UsageStatisticsDatabase.open(context, name)
            val dao = db.policies()
            dao.importRules()
            assertEquals(draft, dao.pending(1).single())
            assertTrue(dao.pending(2).isEmpty())
            dao.conflict(requireNotNull(draft.mutationId))
            dao.applyRemoteSnapshot(1, emptyList(), 2)
            val conflict = requireNotNull(dao.find(pkg))
            assertEquals("CONFLICT", conflict.source)
            assertTrue(runCatching { dao.resolve(conflict, null, true) { false } }.isFailure)
            dao.resolve(conflict, null, true) { true }
            val retry = dao.pending(1).single()
            assertEquals(0L, retry.expectedVersion)
            assertTrue(retry.mutationId != draft.mutationId)
            dao.conflict(requireNotNull(retry.mutationId))
            dao.resolve(requireNotNull(dao.find(pkg)), null, false) { true }
            assertTrue(dao.all().isEmpty())
            dao.applyRemoteSnapshot(1, listOf(server), 3)
            dao.deleteCurrent(pkg, 4) { true }
            dao.applyRemoteSnapshot(1, listOf(server), 4)
            assertTrue(dao.pending(1).single().deleting)
            assertTrue(dao.find(pkg)?.isEnabled == false)
            dao.clearRemote()
            assertTrue(dao.all().isEmpty())
        } finally {
            db.close()
            context.deleteDatabase(File(context.noBackupFilesDir, name).absolutePath)
        }
    }

    @Test fun independentRulesAndRemoteEvidence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, UsageStatisticsDatabase::class.java).build()
        try {
            val dao = db.policies()
            val pkg = "example.tv"
            val local = AppPolicy(pkg, "DAILY_TIME_LIMIT", 3600000, true, 100, 1, 1)
            val remote = local.copy(dailyLimitMillis = 1800000, revision = 2, backendPolicyId = 12)
            dao.write(local)
            dao.applyRemoteSnapshot(1, listOf(remote), 2)
            val active = requireNotNull(dao.find(pkg))
            assertEquals(1800000L, active.dailyLimitMillis)
            assertEquals(2L, active.revision)
            assertTrue(active.lockKey != local.lockKey)
            assertTrue(dao.sources(pkg).contains(local))
            val violation = PolicyViolation(packageName = pkg, policyRevision = 2, violationType = "LIMIT_REACHED",
                usageDate = "2026-12-17", usedMillis = 1900000, limitMillis = 1800000, detectedAt = 3,
                deduplicationKey = "limit", pairingGeneration = 1)
            dao.recordCurrent(listOf(violation, violation.copy(limitMillis = 3600000, deduplicationKey = "bad"))) { true }
            assertEquals(2L, dao.pendingViolations(1, 5).single().policyRevision)
            dao.applyRemoteSnapshot(1, listOf(remote.copy(isEnabled = false)), 3)
            assertEquals(local, dao.find(pkg))
            val restricted = remote.copy(policyType = "ALWAYS_RESTRICTED", dailyLimitMillis = null)
            dao.applyRemoteSnapshot(1, listOf(restricted), 4)
            assertEquals("ALWAYS_RESTRICTED", dao.find(pkg)?.policyType)
            dao.save(pkg, PolicyType.DAILY_TIME_LIMIT, 1800000, true, 100, 200) { true }
            assertEquals("REMOTE", dao.find(pkg)?.source)
            dao.applyRemoteSnapshot(1, listOf(remote.copy(dailyLimitMillis = 3600000)), 5)
            val edited = requireNotNull(dao.find(pkg))
            assertEquals(1800000L, edited.dailyLimitMillis)
            assertEquals("LOCAL", edited.source)
            dao.write(edited.copy(policyType = "ALWAYS_RESTRICTED", dailyLimitMillis = null))
            assertEquals("ALWAYS_RESTRICTED", dao.find(pkg)?.policyType)
            dao.write(edited)
            dao.applyRemoteSnapshot(1, listOf(remote.copy(packageName = "other.tv")), 6)
            assertEquals(edited, dao.find(pkg))
            dao.applyRemoteSnapshot(1, emptyList(), 7)
            assertEquals(listOf(edited), dao.all())
            dao.applyRemoteSnapshot(1, listOf(restricted), 8)
            dao.clearRemote()
            assertEquals(edited, dao.find(pkg))
            dao.applyRemoteSnapshot(2, listOf(restricted), 9)
            assertEquals(2L, dao.find(pkg)?.pairingGeneration)
            assertTrue(dao.pendingViolations(2, 5).isEmpty())
            assertEquals(1, dao.pendingViolations(1, 5).size)
        } finally {
            db.close()
        }
    }

    @Test fun pairingStateAndBaselineAreDurableAndGenerationScoped() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, UsageStatisticsDatabase::class.java).build()
        try {
            db.backend().beginPairing(
                BackendSyncStateEntity(generation = 2, backendUrl = "https://backend.test/", deviceId = 9, status = "PAIRED"),
                listOf(PairingUsageBaselineEntity(2, "com.example.tv", "2026-12-18", 100, 3)),
            )
            val state = requireNotNull(db.backend().state())
            assertEquals(2L, state.generation)
            assertEquals(100L, db.backend().baselines(2).single().totalForegroundMillis)
            db.policies().write(AppPolicy("com.example.tv", "DAILY_TIME_LIMIT", 60_000, true, 1, 1, 1, PolicySource.REMOTE.name, 2, 4))
            db.policies().applyRemoteSnapshot(3, emptyList(), 2)
            assertTrue(db.policies().find("com.example.tv") == null)
        } finally {
            db.close()
        }
    }

    @Test fun migrationFromV2PreservesLocalDataAndDoesNotEnqueueHistoricalViolations() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "be05-${UUID.randomUUID()}.db"
        val path = File(context.noBackupFilesDir, name)
        try {
            SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
                old.execSQL("CREATE TABLE daily_app_usage (packageName TEXT NOT NULL, usageDate TEXT NOT NULL, totalForegroundMillis INTEGER NOT NULL, launchCount INTEGER NOT NULL, lastUsedAt INTEGER, updatedAt INTEGER NOT NULL, PRIMARY KEY(packageName,usageDate))")
                old.execSQL("CREATE INDEX index_daily_app_usage_usageDate ON daily_app_usage (usageDate)")
                old.execSQL("CREATE TABLE usage_checkpoint (sessionId TEXT NOT NULL PRIMARY KEY, sequence INTEGER NOT NULL)")
                old.execSQL("CREATE TABLE app_policy (packageName TEXT NOT NULL PRIMARY KEY, policyType TEXT NOT NULL, dailyLimitMillis INTEGER, isEnabled INTEGER NOT NULL, revision INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                old.execSQL("CREATE TABLE policy_violation (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, policyRevision INTEGER NOT NULL, violationType TEXT NOT NULL, usageDate TEXT NOT NULL, usedMillis INTEGER NOT NULL, limitMillis INTEGER, detectedAt INTEGER NOT NULL, deduplicationKey TEXT NOT NULL)")
                old.execSQL("CREATE UNIQUE INDEX index_policy_violation_deduplicationKey ON policy_violation (deduplicationKey)")
                old.execSQL("CREATE INDEX index_policy_violation_usageDate ON policy_violation (usageDate)")
                old.execSQL("CREATE INDEX index_policy_violation_packageName ON policy_violation (packageName)")
                old.execSQL("INSERT INTO daily_app_usage VALUES ('example.tv','2026-12-12',123,2,100,200)")
                old.execSQL("INSERT INTO usage_checkpoint VALUES ('session',7)")
                old.execSQL("INSERT INTO app_policy VALUES ('example.tv','ALWAYS_RESTRICTED',NULL,1,8,1,1)")
                old.execSQL("INSERT INTO policy_violation VALUES (1,'example.tv',8,'RESTRICTED','2026-12-12',123,NULL,100,'historic')")
                old.version = 2
            }
            val db = UsageStatisticsDatabase.open(context, name)
            try {
                assertEquals(123L, db.usage().readAll().single().totalForegroundMillis)
                assertEquals(7L, db.usage().checkpoint("session")?.sequence)
                assertEquals("LOCAL", db.policies().find("example.tv")?.source)
                assertEquals("historic", db.policies().pendingViolations(0, 10).single().deduplicationKey)
                assertTrue(db.policies().pendingViolations(1, 10).isEmpty())
                assertTrue(db.backend().state() == null)
            } finally { db.close() }
        } finally { context.deleteDatabase(path.absolutePath) }
    }

    @Test fun keystoreRoundTripUsesFreshIvAndAuthenticatesUrl() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.noBackupFilesDir, "vault-${UUID.randomUUID()}")
        val vault = BackendCredentialStore(context, file.name)
        val value = BackendCredential("https://test.example/", UUID.randomUUID().toString(), 7, "dev_${UUID.randomUUID()}", 2)
        try {
            vault.write(value)
            val bytes = file.readBytes()
            assertTrue(!bytes.decodeToString().contains(value.deviceToken))
            vault.write(value)
            assertTrue(!bytes.contentEquals(file.readBytes()))
            assertTrue(!vault.clear { false })
            assertEquals(value, BackendCredentialStore(context, file.name).read())
            file.writeBytes(file.readBytes().also { it[23] = 'x'.code.toByte() })
            assertTrue(runCatching { vault.read() }.exceptionOrNull() is BackendCredentialCorrupt)
        } finally { vault.clear { true } }
    }
}
