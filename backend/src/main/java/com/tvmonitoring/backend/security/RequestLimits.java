package com.tvmonitoring.backend.security;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Component;

@Component
public class RequestLimits {
    private static final long WINDOW = Duration.ofMinutes(1).toNanos();
    private static final int MAX_BUCKETS = 4096;

    private final Map<String, Integer> counts = new HashMap<>();
    private final LongSupplier time;
    private long windowStart;

    public RequestLimits() {
        this(System::nanoTime);
    }

    RequestLimits(LongSupplier time) {
        this.time = time;
        windowStart = time.getAsLong();
    }

    public synchronized boolean allow(String endpoint, String subject, int limit, int globalLimit) {
        long now = time.getAsLong();
        if (now - windowStart >= WINDOW) {
            counts.clear();
            windowStart = now;
        }
        String key = endpoint + ":" + subject;
        int individual = counts.getOrDefault(key, 0);
        int total = counts.getOrDefault(endpoint, 0);
        if (individual >= limit || total >= globalLimit ||
                (!counts.containsKey(key) && counts.size() >= MAX_BUCKETS - 1)) {
            return false;
        }
        counts.put(key, individual + 1);
        counts.put(endpoint, total + 1);
        return true;
    }
}
