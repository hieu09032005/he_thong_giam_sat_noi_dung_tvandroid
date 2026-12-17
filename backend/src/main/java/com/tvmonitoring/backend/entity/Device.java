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

    @Column(length = 100) private String manufacturer;
    @Column(length = 100) private String brand;
    @Column(length = 150) private String model;
    @Column(length = 100) private String deviceCodeName;
    @Column(length = 50) private String androidVersion;
    private Integer sdkInt;
    @Column(length = 255) private String supportedAbis;
    private Integer availableProcessors;
    private Long totalRamBytes;
    private Long availableRamBytes;
    private Long totalStorageBytes;
    private Long availableStorageBytes;
    private Integer screenWidth;
    private Integer screenHeight;
    @Column(name = "is_television_mode") private Boolean televisionMode;
    private LocalDateTime deviceInfoCapturedAt;
    private LocalDateTime deviceInfoUpdatedAt;
    private LocalDateTime inventoryCapturedAt;
    private LocalDateTime inventoryUpdatedAt;
    @Column(nullable = false)
    private long policyRevision;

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

    public long ownerId() { return ownerId; }
    public String manufacturer() { return manufacturer; }
    public String brand() { return brand; }
    public String model() { return model; }
    public String deviceCodeName() { return deviceCodeName; }
    public String androidVersion() { return androidVersion; }
    public Integer sdkInt() { return sdkInt; }
    public String supportedAbis() { return supportedAbis; }
    public Integer availableProcessors() { return availableProcessors; }
    public Long totalRamBytes() { return totalRamBytes; }
    public Long availableRamBytes() { return availableRamBytes; }
    public Long totalStorageBytes() { return totalStorageBytes; }
    public Long availableStorageBytes() { return availableStorageBytes; }
    public Integer screenWidth() { return screenWidth; }
    public Integer screenHeight() { return screenHeight; }
    public Boolean televisionMode() { return televisionMode; }
    public LocalDateTime deviceInfoCapturedAt() { return deviceInfoCapturedAt; }
    public LocalDateTime deviceInfoUpdatedAt() { return deviceInfoUpdatedAt; }
    public LocalDateTime inventoryCapturedAt() { return inventoryCapturedAt; }
    public LocalDateTime inventoryUpdatedAt() { return inventoryUpdatedAt; }
    public long policyRevision() { return policyRevision; }

    public void updateInfo(String manufacturer, String brand, String model, String deviceCodeName,
            String androidVersion, Integer sdkInt, String supportedAbis, Integer availableProcessors,
            Long totalRamBytes, Long availableRamBytes, Long totalStorageBytes, Long availableStorageBytes,
            Integer screenWidth, Integer screenHeight, Boolean televisionMode,
            LocalDateTime capturedAt, LocalDateTime serverNow) {
        this.manufacturer = manufacturer;
        this.brand = brand;
        this.model = model;
        this.deviceCodeName = deviceCodeName;
        this.androidVersion = androidVersion;
        this.sdkInt = sdkInt;
        this.supportedAbis = supportedAbis;
        this.availableProcessors = availableProcessors;
        this.totalRamBytes = totalRamBytes;
        this.availableRamBytes = availableRamBytes;
        this.totalStorageBytes = totalStorageBytes;
        this.availableStorageBytes = availableStorageBytes;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.televisionMode = televisionMode;
        this.deviceInfoCapturedAt = capturedAt;
        this.deviceInfoUpdatedAt = serverNow;
        this.updatedAt = serverNow;
    }

    public boolean acceptsDeviceInfo(LocalDateTime capturedAt) {
        return deviceInfoCapturedAt == null || capturedAt.isAfter(deviceInfoCapturedAt);
    }

    public boolean acceptsInventory(LocalDateTime capturedAt) {
        return inventoryCapturedAt == null || capturedAt.isAfter(inventoryCapturedAt);
    }

    public void inventoryAccepted(LocalDateTime capturedAt, LocalDateTime serverNow) {
        inventoryCapturedAt = capturedAt;
        inventoryUpdatedAt = serverNow;
        updatedAt = serverNow;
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

    public long incrementPolicyRevision() {
        if (policyRevision == Long.MAX_VALUE) throw new IllegalStateException("Policy revision overflow.");
        return ++policyRevision;
    }
}
