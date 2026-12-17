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
@Table(name = "policy_violations")
public class PolicyViolation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private long deviceId;
    private Long policyId;
    @Column(nullable = false) private long policyVersion;
    @Column(length = 255, nullable = false) private String packageName;
    @Column(length = 32, nullable = false) private String violationType;
    @Column(nullable = false) private LocalDate usageDate;
    @Column(nullable = false) private long observedUsageMillis;
    private Integer dailyLimitMinutes;
    @Column(length = 255, nullable = false) private String eventId;
    @Column(nullable = false) private LocalDateTime occurredAt;
    @Column(nullable = false) private LocalDateTime receivedAt;

    protected PolicyViolation() {}

    public PolicyViolation(long deviceId, Long policyId, long policyVersion, String packageName,
            String violationType, LocalDate usageDate, long observedUsageMillis, Integer dailyLimitMinutes,
            String eventId, LocalDateTime occurredAt, LocalDateTime receivedAt) {
        this.deviceId = deviceId;
        this.policyId = policyId;
        this.policyVersion = policyVersion;
        this.packageName = packageName;
        this.violationType = violationType;
        this.usageDate = usageDate;
        this.observedUsageMillis = observedUsageMillis;
        this.dailyLimitMinutes = dailyLimitMinutes;
        this.eventId = eventId;
        this.occurredAt = occurredAt;
        this.receivedAt = receivedAt;
    }

    public long id() { return id; }
    public long deviceId() { return deviceId; }
    public Long policyId() { return policyId; }
    public long policyVersion() { return policyVersion; }
    public String packageName() { return packageName; }
    public String violationType() { return violationType; }
    public LocalDate usageDate() { return usageDate; }
    public long observedUsageMillis() { return observedUsageMillis; }
    public Integer dailyLimitMinutes() { return dailyLimitMinutes; }
    public String eventId() { return eventId; }
    public LocalDateTime occurredAt() { return occurredAt; }
    public LocalDateTime receivedAt() { return receivedAt; }
}
