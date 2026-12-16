package com.tvmonitoring.backend.controller;

import com.tvmonitoring.backend.dto.DevicePayloads.PairingCodeResponse;
import com.tvmonitoring.backend.service.PairingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PairingController {
    private final PairingService pairing;

    public PairingController(PairingService pairing) {
        this.pairing = pairing;
    }

    @PostMapping("/api/v1/pairing/codes")
    @ResponseStatus(HttpStatus.CREATED)
    PairingCodeResponse create(@AuthenticationPrincipal Long parentId) {
        return pairing.generate(parentId);
    }
}
