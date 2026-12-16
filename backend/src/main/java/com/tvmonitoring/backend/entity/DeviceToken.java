package com.tvmonitoring.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "device_tokens")
public class DeviceToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long deviceId;

    @Column(length = 64, nullable = false)
    private String tokenHash;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime revokedAt;

    protected DeviceToken() {}

    public DeviceToken(long deviceId, String tokenHash, LocalDateTime createdAt) {
        this.deviceId = deviceId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
    }

    public long id() {
        return id;
    }

    public long deviceId() {
        return deviceId;
    }
}
