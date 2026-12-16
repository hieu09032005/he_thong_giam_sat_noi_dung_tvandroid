package com.tvmonitoring.backend.controller;

import com.tvmonitoring.backend.dto.AuthPayloads.AccessToken;
import com.tvmonitoring.backend.dto.AuthPayloads.Login;
import com.tvmonitoring.backend.dto.AuthPayloads.ParentProfile;
import com.tvmonitoring.backend.dto.AuthPayloads.Registration;
import com.tvmonitoring.backend.service.ParentAuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class ParentAuthController {
    private final ParentAuthService auth;

    public ParentAuthController(ParentAuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    ParentProfile register(@Valid @RequestBody Registration request) {
        return auth.register(request);
    }

    @PostMapping("/login")
    AccessToken login(@Valid @RequestBody Login request) {
        return auth.login(request);
    }

    @GetMapping("/me")
    ParentProfile me(@AuthenticationPrincipal Long parentId) {
        return auth.me(parentId);
    }
}
