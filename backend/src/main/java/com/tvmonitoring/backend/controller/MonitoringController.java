package com.tvmonitoring.backend.controller;

import com.tvmonitoring.backend.dto.MonitoringPayloads.ApplicationPage;
import com.tvmonitoring.backend.dto.MonitoringPayloads.DeviceInfoResponse;
import com.tvmonitoring.backend.dto.MonitoringPayloads.UsagePage;
import com.tvmonitoring.backend.dto.MonitoringPayloads.UsageSummaryResponse;
import com.tvmonitoring.backend.service.MonitoringService;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/devices/{id}")
public class MonitoringController {
    private final MonitoringService monitoring;

    public MonitoringController(MonitoringService monitoring) {
        this.monitoring = monitoring;
    }

    @GetMapping("/info")
    DeviceInfoResponse info(@AuthenticationPrincipal Long parentId, @PathVariable long id) {
        return monitoring.info(parentId, id);
    }

    @GetMapping("/applications")
    ApplicationPage applications(@AuthenticationPrincipal Long parentId, @PathVariable long id,
            @RequestParam(defaultValue = "false") boolean includeAbsent,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return monitoring.applications(parentId, id, includeAbsent, page, size);
    }

    @GetMapping("/usage")
    UsagePage usage(@AuthenticationPrincipal Long parentId, @PathVariable long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String packageName,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return monitoring.usage(parentId, id, from, to, packageName, page, size);
    }

    @GetMapping("/usage/summary")
    UsageSummaryResponse summary(@AuthenticationPrincipal Long parentId, @PathVariable long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String packageName) {
        return monitoring.summary(parentId, id, from, to, packageName);
    }
}
