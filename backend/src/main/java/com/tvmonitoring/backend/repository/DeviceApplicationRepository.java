package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.DeviceApplication;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface DeviceApplicationRepository extends JpaRepository<DeviceApplication, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from DeviceApplication a where a.deviceId = :deviceId and a.packageName = :packageName")
    Optional<DeviceApplication> lockByDeviceAndPackage(long deviceId, String packageName);

    Page<DeviceApplication> findByDeviceIdAndPresentTrueOrderByAppNameAscPackageNameAsc(long deviceId, Pageable pageable);
    Page<DeviceApplication> findByDeviceIdOrderByAppNameAscPackageNameAsc(long deviceId, Pageable pageable);
    List<DeviceApplication> findAllByDeviceId(long deviceId);
    boolean existsByDeviceIdAndPackageNameAndPresentTrue(long deviceId, String packageName);
}
