package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.PairingCode;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PairingCodeRepository extends JpaRepository<PairingCode, Long> {
    interface Candidate {
        long getId();
        long getUserId();
    }

    @Query(value = """
            SELECT id, user_id AS userId FROM device_pairing_codes
            WHERE active_code_hash = :hash
            """, nativeQuery = true)
    Optional<Candidate> findActiveCandidate(String hash);

    @Query(value = "SELECT active_code_hash FROM device_pairing_codes WHERE active_user_id = :ownerId", nativeQuery = true)
    Optional<String> findCurrentHash(long ownerId);

    @Query(value = """
            SELECT * FROM device_pairing_codes
            WHERE id = :id AND active_code_hash = :hash
            FOR UPDATE
            """, nativeQuery = true)
    Optional<PairingCode> lockActive(long id, String hash);

    @Modifying
    @Query(value = """
            UPDATE device_pairing_codes SET revoked_at = :now
            WHERE active_user_id = :ownerId
            """, nativeQuery = true)
    void revokePrevious(long ownerId, LocalDateTime now);

    @Modifying
    @Query(value = """
            UPDATE device_pairing_codes SET revoked_at = :now
            WHERE active_code_hash = :hash AND expires_at <= :now
            """, nativeQuery = true)
    void retireExpiredCandidate(String hash, LocalDateTime now);
}
