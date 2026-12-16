package com.tvmonitoring.backend.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class RequestLimitsTest {
    @Test void enforcesSubjectAndGlobalLimitsAndResetsAfterOneMinute() {
        var time = new AtomicLong();
        var limits = new RequestLimits(time::get);
        assertTrue(limits.allow("redeem", "a", 1, 2));
        assertFalse(limits.allow("redeem", "a", 1, 2));
        assertTrue(limits.allow("redeem", "b", 1, 2));
        assertFalse(limits.allow("redeem", "c", 1, 2));
        time.addAndGet(Duration.ofMinutes(1).toNanos());
        assertTrue(limits.allow("redeem", "a", 1, 2));
    }
}
