package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.Device;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface DeviceRepository extends JpaRepository<Device, Long> {
    List<Device> findAllByOwnerIdAndUnpairedAtIsNullOrderById(long ownerId);
    Optional<Device> findByIdAndOwnerIdAndUnpairedAtIsNull(long id, long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Device d where d.id = :id and d.ownerId = :ownerId and d.unpairedAt is null")
    Optional<Device> lockOwned(long id, long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Device d where d.id = :id and d.unpairedAt is null")
    Optional<Device> lockActive(long id);
}
