package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.PolicyViolation;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PolicyViolationRepository extends JpaRepository<PolicyViolation, Long> {
    Optional<PolicyViolation> findByDeviceIdAndEventId(long deviceId, String eventId);

    Page<PolicyViolation> findByDeviceIdAndUsageDateBetweenOrderByOccurredAtDescIdDesc(
            long deviceId, LocalDate from, LocalDate to, Pageable pageable);

    Page<PolicyViolation> findByDeviceIdAndPackageNameAndUsageDateBetweenOrderByOccurredAtDescIdDesc(
            long deviceId, String packageName, LocalDate from, LocalDate to, Pageable pageable);

    Page<PolicyViolation> findByDeviceIdAndViolationTypeAndUsageDateBetweenOrderByOccurredAtDescIdDesc(
            long deviceId, String violationType, LocalDate from, LocalDate to, Pageable pageable);

    Page<PolicyViolation> findByDeviceIdAndPackageNameAndViolationTypeAndUsageDateBetweenOrderByOccurredAtDescIdDesc(
            long deviceId, String packageName, String violationType, LocalDate from, LocalDate to, Pageable pageable);
}
