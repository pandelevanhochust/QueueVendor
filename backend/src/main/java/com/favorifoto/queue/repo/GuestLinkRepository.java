package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.GuestLink;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestLinkRepository extends JpaRepository<GuestLink, String> {
    List<GuestLink> findAllByOrderByCreatedAtAsc();
}
