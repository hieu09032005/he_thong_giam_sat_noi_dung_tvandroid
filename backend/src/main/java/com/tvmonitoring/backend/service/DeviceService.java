package com.tvmonitoring.backend.service;

import com.tvmonitoring.backend.controller.ApiProblem;
import com.tvmonitoring.backend.dto.DevicePayloads.DeviceProfile;
import com.tvmonitoring.backend.entity.Device;
import com.tvmonitoring.backend.repository.DeviceRepository;
import com.tvmonitoring.backend.repository.DeviceTokenRepository;
import com.tvmonitoring.backend.security.SecurityConfiguration.DevicePrincipal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {
    private final DeviceRepository devices;
    private final DeviceTokenRepository tokens;
    private final Clock clock;

    public DeviceService(DeviceRepository devices, DeviceTokenRepository tokens, Clock clock) {
        this.devices = devices;
        this.tokens = tokens;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<DeviceProfile> list(long parentId) {
        return devices.findAllByOwnerIdAndUnpairedAtIsNullOrderById(parentId).stream()
                .map(DeviceService::profile).toList();
    }

    @Transactional(readOnly = true)
    public DeviceProfile details(long parentId, long id) {
        return devices.findByIdAndOwnerIdAndUnpairedAtIsNull(id, parentId)
                .map(DeviceService::profile).orElseThrow(DeviceService::notFound);
    }

    @Transactional
    public void unpair(long parentId, long id) {
        Device device = devices.lockOwned(id, parentId).orElseThrow(DeviceService::notFound);
        LocalDateTime now = now();
        tokens.revokeAll(id, now);
        device.unpair(now);
    }

    @Transactional
    public DeviceProfile deviceMe(DevicePrincipal principal) {
        Device device = devices.lockActive(principal.id()).orElseThrow(DeviceService::invalidToken);
        tokens.lockActive(principal.tokenId(), principal.id()).orElseThrow(DeviceService::invalidToken);
        device.seen(now());
        return profile(device);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static DeviceProfile profile(Device device) {
        return new DeviceProfile(device.id(), device.agentId(), device.deviceName(),
                device.pairedAt().toInstant(ZoneOffset.UTC),
                device.lastSeenAt() == null ? null : device.lastSeenAt().toInstant(ZoneOffset.UTC),
                device.createdAt().toInstant(ZoneOffset.UTC), device.updatedAt().toInstant(ZoneOffset.UTC));
    }

    private static ApiProblem notFound() {
        return new ApiProblem(HttpStatus.NOT_FOUND, "device_not_found", "Device not found.");
    }

    private static ApiProblem invalidToken() {
        return new ApiProblem(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required or invalid.");
    }
}
