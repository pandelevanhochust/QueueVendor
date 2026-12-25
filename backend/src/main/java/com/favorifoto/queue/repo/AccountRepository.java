package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Account;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long> {
    Optional<Account> findByLoginId(String loginId);
    boolean existsByLoginId(String loginId);
    List<Account> findByStudioIdOrderByCreatedAtAscIdAsc(Long studioId);
    Optional<Account> findByIdAndStudioId(Long id, Long studioId);
}
