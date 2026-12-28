package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Studio;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StudioRepository extends JpaRepository<Studio, Long> {
    Optional<Studio> findByBookingCode(String bookingCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Studio s where s.id = :id")
    Optional<Studio> lockById(@Param("id") Long id);
}
