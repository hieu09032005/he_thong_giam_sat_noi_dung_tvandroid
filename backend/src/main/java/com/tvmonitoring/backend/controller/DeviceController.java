package com.tvmonitoring.backend.controller;

import com.tvmonitoring.backend.dto.DevicePayloads.DeviceProfile;
import com.tvmonitoring.backend.dto.DevicePayloads.PairRequest;
import com.tvmonitoring.backend.dto.DevicePayloads.PairResponse;
import com.tvmonitoring.backend.dto.MonitoringPayloads.SyncRequest;
import com.tvmonitoring.backend.dto.MonitoringPayloads.SyncResponse;
import com.tvmonitoring.backend.security.SecurityConfiguration.DevicePrincipal;
import com.tvmonitoring.backend.service.DeviceService;
import com.tvmonitoring.backend.service.PairingService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {
    private final DeviceService devices;
    private final PairingService pairing;
    private final com.tvmonitoring.backend.service.MonitoringService monitoring;

    public DeviceController(DeviceService devices, PairingService pairing,
            com.tvmonitoring.backend.service.MonitoringService monitoring) {
        this.devices = devices;
        this.pairing = pairing;
        this.monitoring = monitoring;
    }

    @PostMapping("/pair")
    @ResponseStatus(HttpStatus.CREATED)
    PairResponse pair(@Valid @RequestBody PairRequest request) {
        return pairing.pair(request);
    }

    @GetMapping("/me")
    DeviceProfile me(@AuthenticationPrincipal DevicePrincipal principal) {
        return devices.deviceMe(principal);
    }

    @PostMapping("/me/sync")
    SyncResponse sync(@AuthenticationPrincipal DevicePrincipal principal, @Valid @RequestBody SyncRequest request) {
        return monitoring.sync(principal, request);
    }

    @GetMapping
    List<DeviceProfile> list(@AuthenticationPrincipal Long parentId) {
        return devices.list(parentId);
    }

    @GetMapping("/{id:[0-9]+}")
    DeviceProfile get(@AuthenticationPrincipal Long parentId, @PathVariable long id) {
        return devices.details(parentId, id);
    }

    @DeleteMapping("/{id:[0-9]+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Long parentId, @PathVariable long id) {
        devices.unpair(parentId, id);
    }
}
