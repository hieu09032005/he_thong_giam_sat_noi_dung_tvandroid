package com.tvmonitoring.agent.data.applock

import com.tvmonitoring.agent.data.parent.AppPolicy
import com.tvmonitoring.agent.data.parent.ParentResult
import com.tvmonitoring.agent.data.parent.PolicyType
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AppLockEngineTest {
    private val day = LocalDate.of(2026, 12, 13)
    private val daily = AppPolicy("example.tv", PolicyType.DAILY_TIME_LIMIT.name, 600_000, true, 1, 1, 1)
    private val always = daily.copy(policyType = PolicyType.ALWAYS_RESTRICTED.name, dailyLimitMillis = null)
    private val input = EnforcementInput(
        "example.tv", daily, protected = false, connected = true, monitoring = true, usageAccess = true,
        day, day, 0, null, elapsed = 1_000,
    )

    @Test fun absentDisabledAndProtectedPoliciesDoNotLock() {
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(policy = null)))
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(policy = always.copy(isEnabled = false))))
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(policy = always, protected = true)))
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(policy = always, packageName = null)))
    }

    @Test fun dailyLimitUsesRecordedUsageAtAndAboveTheLimit() {
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(recorded = 290_000)))
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(recorded = null)))
        listOf(600_000L, 600_001L).forEach { used ->
            val restriction = evaluateAppLock(input.copy(recorded = used)) as LockDecision.Restricted
            assertEquals(RestrictionReason.DailyLimit, restriction.reason)
            assertEquals(used, restriction.recorded)
        }
    }

    @Test fun alwaysRestrictedIsIndependentOfUsageAndMonitoring() {
        val decision = evaluateAppLock(input.copy(
            policy = always, monitoring = false, usageAccess = false, recordedDay = null, recorded = null,
        )) as LockDecision.Restricted
        assertEquals(RestrictionReason.AlwaysRestricted, decision.reason)
    }

    @Test fun revokedAccessDisconnectedAndStoppedMonitoringDegradeEnforcement() {
        assertEquals(LockDecision.Unavailable, evaluateAppLock(input.copy(connected = false, policy = always)))
        assertEquals(LockDecision.Unavailable, evaluateAppLock(input.copy(usageAccess = false, recorded = 900_000)))
        assertEquals(LockDecision.Unavailable, evaluateAppLock(input.copy(monitoring = false, recorded = 900_000)))
        assertEquals(LockDecision.Unavailable, evaluateAppLock(input.copy(recordedDay = null)))
        assertEquals(LockDecision.Unavailable, evaluateAppLock(input.copy(policy = daily.copy(dailyLimitMillis = 0))))
    }

    @Test fun allowancesAreBoundToPackageVersionAndMonotonicExpiry() {
        val grant = UnlockGrant(always.lockKey, 2_000)
        assertEquals(LockDecision.TemporarilyAllowed(grant), evaluateAppLock(input.copy(policy = always, grant = grant)))
        val wrongPackage = grant.copy(key = grant.key.copy(packageName = "example.other"))
        assertTrue(evaluateAppLock(input.copy(policy = always, grant = wrongPackage)) is LockDecision.Restricted)
        assertTrue(evaluateAppLock(input.copy(policy = always, grant = grant, elapsed = 2_000)) is LockDecision.Restricted)
        assertTrue(evaluateAppLock(input.copy(policy = always.copy(revision = 2), grant = grant)) is LockDecision.Restricted)
        assertTrue(evaluateAppLock(input.copy(policy = always.copy(createdAt = 2), grant = grant)) is LockDecision.Restricted)
    }

    @Test fun warningSelectsTheNearestThresholdAndNeverOverridesLock() {
        assertEquals(5, (evaluateAppLock(input.copy(recorded = 300_000)) as LockDecision.Warning).minutes)
        assertEquals(1, (evaluateAppLock(input.copy(recorded = 540_000)) as LockDecision.Warning).minutes)
        assertTrue(evaluateAppLock(input.copy(recorded = 600_000)) is LockDecision.Restricted)
        val short = daily.copy(dailyLimitMillis = 60_000)
        assertEquals(1, (evaluateAppLock(input.copy(policy = short, recorded = 1)) as LockDecision.Warning).minutes)
    }

    @Test fun warningsDeduplicateByDateVersionAndThreshold() {
        val store = AppLockStore()
        val warning = LockDecision.Warning(daily.lockKey, day, 1, 45_000)
        assertTrue(store.rememberWarning(warning))
        assertFalse(store.rememberWarning(warning.copy(remaining = 30_000)))
        assertFalse(store.rememberWarning(warning.copy(minutes = 5)))
        assertTrue(store.rememberWarning(warning.copy(day = day.plusDays(1))))
        assertTrue(store.rememberWarning(warning.copy(key = daily.copy(revision = 2).lockKey)))
    }

    @Test fun rolloverNeverUsesThePreviousDaysRecordedTotal() {
        val nextDay = day.plusDays(1)
        assertEquals(LockDecision.Unavailable, evaluateAppLock(input.copy(day = nextDay, recorded = 700_000)))
        assertEquals(LockDecision.Allowed, evaluateAppLock(input.copy(day = nextDay, recordedDay = nextDay)))
    }

    @Test fun duplicateWindowEventsDoNotRepeatAnAttemptWithinTheSameEpisode() {
        val episode = RestrictionEpisode()
        assertTrue(episode.start(always.lockKey))
        assertFalse(episode.start(always.lockKey))
        assertTrue(episode.start(always.copy(revision = 2).lockKey))
        episode.reset()
        assertTrue(episode.start(always.lockKey))
    }

    @Test fun wrongPinCancelTimeoutAndPolicyChangeInvalidateProof() {
        val challenge = UnlockChallenge(always.lockKey, 1, 2_000)
        assertTrue(challenge.accepts(ParentResult.Success, challenge, always.lockKey, 1_999))
        assertFalse(challenge.accepts(ParentResult.Incorrect, challenge, always.lockKey, 1_999))
        assertFalse(challenge.accepts(ParentResult.RateLimited, challenge, always.lockKey, 1_999))
        assertFalse(challenge.accepts(ParentResult.Success, null, always.lockKey, 1_999))
        assertFalse(challenge.accepts(ParentResult.Success, challenge.copy(generation = 2), always.lockKey, 1_999))
        assertFalse(challenge.accepts(ParentResult.Success, challenge, always.copy(revision = 2).lockKey, 1_999))
        assertFalse(challenge.accepts(ParentResult.Success, challenge, always.lockKey, 2_000))
    }
}
