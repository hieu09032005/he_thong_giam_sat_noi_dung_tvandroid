package com.tvmonitoring.backend.controller;

import com.tvmonitoring.backend.dto.PolicyPayloads.CreatePolicyRequest;
import com.tvmonitoring.backend.dto.PolicyPayloads.PolicyPage;
import com.tvmonitoring.backend.dto.PolicyPayloads.PolicyResponse;
import com.tvmonitoring.backend.dto.PolicyPayloads.UpdatePolicyRequest;
import com.tvmonitoring.backend.dto.PolicyPayloads.ViolationPage;
import com.tvmonitoring.backend.service.PolicyService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/devices/{id}")
public class PolicyController {
    private final PolicyService policies;

    public PolicyController(PolicyService policies) { this.policies = policies; }

    @GetMapping("/policies")
    PolicyPage list(@AuthenticationPrincipal Long parentId, @PathVariable long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return policies.list(parentId, id, page, size);
    }

    @PostMapping("/policies")
    @ResponseStatus(HttpStatus.CREATED)
    PolicyResponse create(@AuthenticationPrincipal Long parentId, @PathVariable long id,
            @Valid @RequestBody CreatePolicyRequest request) {
        return policies.create(parentId, id, request);
    }

    @GetMapping("/policies/{policyId:[0-9]+}")
    PolicyResponse get(@AuthenticationPrincipal Long parentId, @PathVariable long id, @PathVariable long policyId) {
        return policies.get(parentId, id, policyId);
    }

    @PutMapping("/policies/{policyId:[0-9]+}")
    PolicyResponse update(@AuthenticationPrincipal Long parentId, @PathVariable long id, @PathVariable long policyId,
            @Valid @RequestBody UpdatePolicyRequest request) {
        return policies.update(parentId, id, policyId, request);
    }

    @DeleteMapping("/policies/{policyId:[0-9]+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Long parentId, @PathVariable long id, @PathVariable long policyId,
            @RequestParam(required = false) Long expectedVersion) {
        policies.delete(parentId, id, policyId, expectedVersion);
    }

    @GetMapping("/violations")
    ViolationPage violations(@AuthenticationPrincipal Long parentId, @PathVariable long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String packageName,
            @RequestParam(required = false) String violationType,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return policies.violations(parentId, id, from, to, packageName, violationType, page, size);
    }
}
