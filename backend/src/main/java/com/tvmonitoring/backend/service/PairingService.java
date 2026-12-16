package com.tvmonitoring.backend.service;

import com.tvmonitoring.backend.controller.ApiProblem;
import com.tvmonitoring.backend.dto.DevicePayloads.PairRequest;
import com.tvmonitoring.backend.dto.DevicePayloads.PairResponse;
import com.tvmonitoring.backend.dto.DevicePayloads.PairingCodeResponse;
import com.tvmonitoring.backend.entity.Device;
import com.tvmonitoring.backend.entity.DeviceToken;
import com.tvmonitoring.backend.entity.PairingCode;
import com.tvmonitoring.backend.repository.DeviceRepository;
import com.tvmonitoring.backend.repository.DeviceTokenRepository;
import com.tvmonitoring.backend.repository.PairingCodeRepository;
import com.tvmonitoring.backend.repository.ParentAccountRepository;
import com.tvmonitoring.backend.security.DeviceCredentials;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PairingService {
    private final ParentAccountRepository parents;
    private final PairingCodeRepository codes;
    private final DeviceRepository devices;
    private final DeviceTokenRepository tokens;
    private final DeviceCredentials credentials;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public PairingService(ParentAccountRepository parents, PairingCodeRepository codes, DeviceRepository devices,
            DeviceTokenRepository tokens, DeviceCredentials credentials, PlatformTransactionManager transactions, Clock clock) {
        this.parents = parents;
        this.codes = codes;
        this.devices = devices;
        this.tokens = tokens;
        this.credentials = credentials;
        this.transactions = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    public PairingCodeResponse generate(long parentId) {
        for (int attempt = 0; attempt < 12; attempt++) {
            String code = credentials.newPairingCode();
            String hash = credentials.codeHash(code);
            try {
                PairingCodeResponse generated = transactions.execute(transaction -> {
                    parents.lockById(parentId).orElseThrow(() ->
                            new ApiProblem(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required or invalid."));
                    if (codes.findCurrentHash(parentId).filter(hash::equals).isPresent()) return null;
                    LocalDateTime now = now();
                    LocalDateTime expiry = now.plusMinutes(5);
                    codes.revokePrevious(parentId, now);
                    codes.retireExpiredCandidate(hash, now);
                    codes.saveAndFlush(new PairingCode(parentId, hash, now, expiry));
                    return new PairingCodeResponse(code, expiry.toInstant(ZoneOffset.UTC));
                });
                if (generated != null) return generated;
            } catch (DataIntegrityViolationException conflict) {
                if (!DatabaseConstraints.duplicate(conflict, "uq_pairing_active_code")) throw conflict;
                // The transaction rolled back the old code revocation before trying another code.
            } catch (PessimisticLockingFailureException contention) {
                // Retry a fresh transaction if MySQL aborted concurrent writes to the unique index.
            }
        }
        throw new ApiProblem(HttpStatus.SERVICE_UNAVAILABLE, "pairing_unavailable", "Try creating a pairing code later.");
    }

    @Transactional
    public PairResponse pair(PairRequest request) {
        String hash = credentials.codeHash(request.pairingCode());
        var candidate = codes.findActiveCandidate(hash).orElseThrow(PairingService::invalidCode);
        long parentId = candidate.getUserId();
        // Generation and redemption both lock the parent before touching this parent's code row.
        parents.lockById(parentId).orElseThrow(PairingService::invalidCode);
        PairingCode code = codes.lockActive(candidate.getId(), hash).orElseThrow(PairingService::invalidCode);
        LocalDateTime now = now();
        if (!code.isRedeemable(now)) throw invalidCode();

        String agentId = UUID.fromString(request.agentId()).toString();
        Device device;
        try {
            device = devices.saveAndFlush(new Device(parentId, agentId, request.deviceName().strip(), now));
        } catch (DataIntegrityViolationException conflict) {
            if (DatabaseConstraints.duplicate(conflict, "uq_devices_agent")) {
                throw new ApiProblem(HttpStatus.CONFLICT, "pairing_conflict", "Device could not be paired.");
            }
            throw conflict;
        }
        String rawToken = credentials.newDeviceToken();
        tokens.saveAndFlush(new DeviceToken(device.id(), credentials.tokenHash(rawToken), now));
        code.consume(now);
        return new PairResponse(device.id(), agentId, rawToken, "Bearer");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static ApiProblem invalidCode() {
        return new ApiProblem(HttpStatus.BAD_REQUEST, "invalid_pairing_code", "Pairing code is invalid or unavailable.");
    }
}
