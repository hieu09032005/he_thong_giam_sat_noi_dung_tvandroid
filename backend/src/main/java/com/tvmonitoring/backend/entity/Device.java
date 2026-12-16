package com.tvmonitoring.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "devices")
public class Device {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long ownerId;

    @Column(length = 36)
    private String agentId;

    @Column(length = 100, nullable = false)
    private String deviceName;

    @Column(nullable = false)
    private LocalDateTime pairedAt;

    private LocalDateTime lastSeenAt;

    private LocalDateTime unpairedAt;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected Device() {}

    public Device(long ownerId, String agentId, String deviceName, LocalDateTime now) {
        this.ownerId = ownerId;
        this.agentId = agentId;
        this.deviceName = deviceName;
        this.pairedAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public long id() {
        return id;
    }

    public String agentId() {
        return agentId;
    }

    public String deviceName() {
        return deviceName;
    }

    public LocalDateTime pairedAt() {
        return pairedAt;
    }

    public LocalDateTime lastSeenAt() {
        return lastSeenAt;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public LocalDateTime updatedAt() {
        return updatedAt;
    }

    public void seen(LocalDateTime now) {
        lastSeenAt = now;
        updatedAt = now;
    }

    public void unpair(LocalDateTime now) {
        agentId = null;
        unpairedAt = now;
        updatedAt = now;
    }
}
