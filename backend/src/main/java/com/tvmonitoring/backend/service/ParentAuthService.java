package com.tvmonitoring.backend.service;

import com.tvmonitoring.backend.controller.ApiProblem;
import com.tvmonitoring.backend.dto.AuthPayloads.AccessToken;
import com.tvmonitoring.backend.dto.AuthPayloads.Login;
import com.tvmonitoring.backend.dto.AuthPayloads.ParentProfile;
import com.tvmonitoring.backend.dto.AuthPayloads.Registration;
import com.tvmonitoring.backend.entity.ParentAccount;
import com.tvmonitoring.backend.repository.ParentAccountRepository;
import com.tvmonitoring.backend.security.ParentJwt;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class ParentAuthService {
    private final ParentAccountRepository parents;
    private final BCryptPasswordEncoder passwords;
    private final ParentJwt jwt;
    private final Clock clock;
    private final String dummyHash;

    public ParentAuthService(ParentAccountRepository parents, BCryptPasswordEncoder passwords, ParentJwt jwt, Clock clock) {
        this.parents = parents;
        this.passwords = passwords;
        this.jwt = jwt;
        this.clock = clock;
        dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    public ParentProfile register(Registration request) {
        String email = normalize(request.email());
        if (email.length() > 254 || !validBcryptInput(request.password()) ||
                request.password().codePointCount(0, request.password().length()) < 8) {
            throw new ApiProblem(HttpStatus.BAD_REQUEST, "invalid_request", "Request fields are invalid.");
        }
        var account = new ParentAccount(email, passwords.encode(request.password()), request.displayName().strip(),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
        try {
            return profile(parents.saveAndFlush(account));
        } catch (DataIntegrityViolationException failure) {
            if (DatabaseConstraints.duplicate(failure, "uq_users_email")) {
                throw new ApiProblem(HttpStatus.CONFLICT, "email_in_use", "Email is already registered.");
            }
            throw failure;
        }
    }

    public AccessToken login(Login request) {
        if (!validBcryptInput(request.password())) throw unauthorized();
        var account = parents.findByEmail(normalize(request.email()));
        boolean matches = passwords.matches(request.password(), account.map(ParentAccount::passwordHash).orElse(dummyHash));
        if (!matches || account.isEmpty()) throw unauthorized();
        return new AccessToken(jwt.issue(account.get().id()), "Bearer", ParentJwt.LIFETIME_SECONDS);
    }

    public ParentProfile me(long parentId) {
        return parents.findById(parentId).map(ParentAuthService::profile).orElseThrow(ParentAuthService::unauthorized);
    }

    private static boolean validBcryptInput(String value) {
        return value.indexOf('\0') < 0 && StandardCharsets.UTF_8.newEncoder().canEncode(value) &&
                value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static ParentProfile profile(ParentAccount account) {
        return new ParentProfile(account.id(), account.email(), account.displayName(),
                account.createdAt().toInstant(ZoneOffset.UTC), account.updatedAt().toInstant(ZoneOffset.UTC));
    }

    private static ApiProblem unauthorized() {
        return new ApiProblem(HttpStatus.UNAUTHORIZED, "invalid_credentials", "Authentication required or invalid.");
    }
}
