package com.tvmonitoring.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "daily_app_usage")
public class DailyAppUsage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private long deviceId;
    @Column(length = 255, nullable = false) private String packageName;
    @Column(nullable = false) private LocalDate usageDate;
    @Column(nullable = false) private long totalForegroundMillis;
    @Column(nullable = false) private long launchCount;
    private LocalDateTime lastUsedAt;
    @Column(nullable = false) private LocalDateTime sourceUpdatedAt;
    @Column(nullable = false) private LocalDateTime createdAt;
    @Column(nullable = false) private LocalDateTime updatedAt;

    protected DailyAppUsage() {}

    public DailyAppUsage(long deviceId, String packageName, LocalDate usageDate, long duration,
            long launches, LocalDateTime lastUsedAt, LocalDateTime sourceUpdatedAt, LocalDateTime now) {
        this.deviceId = deviceId;
        this.packageName = packageName;
        this.usageDate = usageDate;
        this.totalForegroundMillis = duration;
        this.launchCount = launches;
        this.lastUsedAt = lastUsedAt;
        this.sourceUpdatedAt = sourceUpdatedAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public long id() { return id; }
    public long deviceId() { return deviceId; }
    public String packageName() { return packageName; }
    public LocalDate usageDate() { return usageDate; }
    public long totalForegroundMillis() { return totalForegroundMillis; }
    public long launchCount() { return launchCount; }
    public LocalDateTime lastUsedAt() { return lastUsedAt; }
    public LocalDateTime sourceUpdatedAt() { return sourceUpdatedAt; }

    public void accept(long duration, long launches, LocalDateTime lastUsedAt,
            LocalDateTime sourceUpdatedAt, LocalDateTime now) {
        this.totalForegroundMillis = Math.max(this.totalForegroundMillis, duration);
        this.launchCount = Math.max(this.launchCount, launches);
        if (lastUsedAt != null && (this.lastUsedAt == null || lastUsedAt.isAfter(this.lastUsedAt))) {
            this.lastUsedAt = lastUsedAt;
        }
        this.sourceUpdatedAt = sourceUpdatedAt;
        this.updatedAt = now;
    }
}
