package com.tvmonitoring.backend.repository;

import com.tvmonitoring.backend.entity.ParentAccount;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ParentAccountRepository extends JpaRepository<ParentAccount, Long> {
    Optional<ParentAccount> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ParentAccount p where p.id = :id")
    Optional<ParentAccount> lockById(long id);
}
