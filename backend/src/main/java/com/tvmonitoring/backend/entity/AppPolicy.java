package com.tvmonitoring.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "app_policies")
public class AppPolicy {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private long deviceId;
    @Column(length = 255, nullable = false) private String packageName;
    @Column(length = 32, nullable = false) private String policyType;
    private Integer dailyLimitMinutes;
    @Column(nullable = false) private boolean enabled;
    @Column(name = "version", nullable = false) private long policyVersion;
    @Column(nullable = false) private LocalDateTime createdAt;
    @Column(nullable = false) private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;

    protected AppPolicy() {}

    public AppPolicy(long deviceId, String packageName, String policyType, Integer dailyLimitMinutes,
            boolean enabled, long version, LocalDateTime now) {
        this.deviceId = deviceId;
        this.packageName = packageName;
        this.policyType = policyType;
        this.dailyLimitMinutes = dailyLimitMinutes;
        this.enabled = enabled;
        this.policyVersion = version;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public long id() { return id; }
    public long deviceId() { return deviceId; }
    public String packageName() { return packageName; }
    public String policyType() { return policyType; }
    public Integer dailyLimitMinutes() { return dailyLimitMinutes; }
    public boolean enabled() { return enabled; }
    public long version() { return policyVersion; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }
    public LocalDateTime deletedAt() { return deletedAt; }
    public boolean deleted() { return deletedAt != null; }

    public void update(String type, Integer limit, boolean enabled, long version, LocalDateTime now) {
        this.policyType = type;
        this.dailyLimitMinutes = limit;
        this.enabled = enabled;
        this.policyVersion = version;
        this.updatedAt = now;
        this.deletedAt = null;
    }

    public void softDelete(long version, LocalDateTime now) {
        this.policyVersion = version;
        this.deletedAt = now;
        this.updatedAt = now;
    }
}
