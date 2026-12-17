package com.tvmonitoring.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDateTime;

@Entity
@Table(name = "device_applications")
public class DeviceApplication {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private long deviceId;
    @Column(length = 255, nullable = false) private String packageName;
    @Column(length = 255) private String appName;
    @Column(length = 255) private String versionName;
    private Long versionCode;
    @Column(name = "is_system_app") private Boolean systemApp;
    @Column(name = "is_updated_system_app") private Boolean updatedSystemApp;
    @Column(name = "is_enabled") private Boolean enabled;
    @Column(name = "has_tv_launcher") private Boolean tvLauncher;
    @Column(name = "has_standard_launcher") private Boolean standardLauncher;
    private LocalDateTime firstInstallAt;
    private LocalDateTime lastUpdateAt;
    @Column(name = "is_present", nullable = false) private boolean present;
    @Column(nullable = false) private LocalDateTime createdAt;
    @Column(nullable = false) private LocalDateTime updatedAt;

    protected DeviceApplication() {}

    public DeviceApplication(long deviceId, String packageName, String appName, String versionName,
            Long versionCode, Boolean systemApp, Boolean updatedSystemApp, Boolean enabled,
            Boolean tvLauncher, Boolean standardLauncher, LocalDateTime firstInstallAt,
            LocalDateTime lastUpdateAt, LocalDateTime now) {
        this.deviceId = deviceId;
        this.packageName = packageName;
        this.appName = appName;
        this.versionName = versionName;
        this.versionCode = versionCode;
        this.systemApp = systemApp;
        this.updatedSystemApp = updatedSystemApp;
        this.enabled = enabled;
        this.tvLauncher = tvLauncher;
        this.standardLauncher = standardLauncher;
        this.firstInstallAt = firstInstallAt;
        this.lastUpdateAt = lastUpdateAt;
        this.present = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public long id() { return id; }
    public long deviceId() { return deviceId; }
    public String packageName() { return packageName; }
    public String appName() { return appName; }
    public String versionName() { return versionName; }
    public Long versionCode() { return versionCode; }
    public Boolean systemApp() { return systemApp; }
    public Boolean updatedSystemApp() { return updatedSystemApp; }
    public Boolean enabled() { return enabled; }
    public Boolean tvLauncher() { return tvLauncher; }
    public Boolean standardLauncher() { return standardLauncher; }
    public LocalDateTime firstInstallAt() { return firstInstallAt; }
    public LocalDateTime lastUpdateAt() { return lastUpdateAt; }
    public boolean present() { return present; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    public void observed(String appName, String versionName, Long versionCode, Boolean systemApp,
            Boolean updatedSystemApp,
            Boolean enabled, Boolean tvLauncher, Boolean standardLauncher,
            LocalDateTime firstInstallAt, LocalDateTime lastUpdateAt, LocalDateTime now) {
        this.appName = appName;
        this.versionName = versionName;
        this.versionCode = versionCode;
        this.systemApp = systemApp;
        this.updatedSystemApp = updatedSystemApp;
        this.enabled = enabled;
        this.tvLauncher = tvLauncher;
        this.standardLauncher = standardLauncher;
        this.firstInstallAt = firstInstallAt;
        this.lastUpdateAt = lastUpdateAt;
        this.present = true;
        this.updatedAt = now;
    }

    public void absent(LocalDateTime now) {
        present = false;
        updatedAt = now;
    }

    public Instant firstInstallInstant() { return firstInstallAt == null ? null : firstInstallAt.toInstant(java.time.ZoneOffset.UTC); }
    public Instant lastUpdateInstant() { return lastUpdateAt == null ? null : lastUpdateAt.toInstant(java.time.ZoneOffset.UTC); }
    public Instant updatedInstant() { return updatedAt.toInstant(java.time.ZoneOffset.UTC); }
}
