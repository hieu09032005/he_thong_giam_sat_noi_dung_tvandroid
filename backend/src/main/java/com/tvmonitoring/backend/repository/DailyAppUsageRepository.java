package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.DailyAppUsage;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface DailyAppUsageRepository extends JpaRepository<DailyAppUsage, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from DailyAppUsage u where u.deviceId = :deviceId and u.packageName = :packageName and u.usageDate = :usageDate")
    Optional<DailyAppUsage> lockByKey(long deviceId, String packageName, LocalDate usageDate);

    @Query("select u from DailyAppUsage u where u.deviceId = :deviceId and u.usageDate between :from and :to and (:packageName is null or u.packageName = :packageName) order by u.usageDate asc, u.packageName asc")
    List<DailyAppUsage> findRange(long deviceId, LocalDate from, LocalDate to, String packageName);
}
