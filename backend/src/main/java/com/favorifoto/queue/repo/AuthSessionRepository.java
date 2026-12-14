package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.AuthSession;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthSessionRepository extends JpaRepository<AuthSession, String> {
    @Modifying
    @Query("delete from AuthSession s where s.staffId = :staffId")
    int deleteByStaffId(@Param("staffId") long staffId);

    @Modifying
    @Query("delete from AuthSession s where s.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
