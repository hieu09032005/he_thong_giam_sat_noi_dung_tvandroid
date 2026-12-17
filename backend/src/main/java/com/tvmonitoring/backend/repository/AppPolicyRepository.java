package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.AppPolicy;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AppPolicyRepository extends JpaRepository<AppPolicy, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from AppPolicy p where p.deviceId = :deviceId and p.packageName = :packageName")
    Optional<AppPolicy> lockByDeviceAndPackage(long deviceId, String packageName);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from AppPolicy p where p.id = :id and p.deviceId = :deviceId")
    Optional<AppPolicy> lockByIdAndDevice(long id, long deviceId);

    Page<AppPolicy> findByDeviceIdAndDeletedAtIsNullOrderByPackageNameAscIdAsc(long deviceId, Pageable pageable);
    List<AppPolicy> findAllByDeviceIdAndDeletedAtIsNullOrderByPackageNameAscIdAsc(long deviceId);
    long countByDeviceIdAndDeletedAtIsNull(long deviceId);
    Optional<AppPolicy> findByIdAndDeviceIdAndDeletedAtIsNull(long id, long deviceId);

    @Query("select p from AppPolicy p where p.deviceId = :deviceId and p.packageName = :packageName and p.policyVersion = :version")
    Optional<AppPolicy> findHistorical(long deviceId, String packageName, long version);
}
