package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.AppState;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AppStateRepository extends JpaRepository<AppState, Long> {
    /** Row lock so concurrent staff devices cannot interleave read-validate-write cycles. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AppState s where s.id = 1")
    Optional<AppState> lockState();
}
