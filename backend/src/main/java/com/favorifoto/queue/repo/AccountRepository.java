package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Account;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {
    Optional<Account> findByLoginId(String loginId);
    boolean existsByLoginId(String loginId);
    List<Account> findByStudioIdOrderByCreatedAtAscIdAsc(Long studioId);
    Optional<Account> findByIdAndStudioId(Long id, Long studioId);

    @Modifying
    @Query("update Account a set a.createdById = null where a.studioId = :studioId")
    int clearCreatedByForStudio(@Param("studioId") long studioId);

    @Modifying
    @Query("delete from Account a where a.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
