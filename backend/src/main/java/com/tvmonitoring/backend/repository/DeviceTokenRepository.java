package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.DeviceToken;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, Long> {
    Optional<DeviceToken> findByTokenHashAndRevokedAtIsNull(String hash);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select t from DeviceToken t where t.id = :tokenId and t.deviceId = :deviceId and t.revokedAt is null")
    Optional<DeviceToken> lockActive(long tokenId, long deviceId);

    @Modifying
    @Query("update DeviceToken t set t.revokedAt = :now where t.deviceId = :deviceId and t.revokedAt is null")
    void revokeAll(long deviceId, LocalDateTime now);
}
