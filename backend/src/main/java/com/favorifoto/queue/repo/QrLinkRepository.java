package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.QrLink;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QrLinkRepository extends JpaRepository<QrLink, String> {
    Optional<QrLink> findByBookingId(Long bookingId);

    Optional<QrLink> findByBookingIdAndStudioId(Long bookingId, Long studioId);

    List<QrLink> findByStudioIdOrderByCreatedAtDesc(Long studioId);

    List<QrLink> findByBookingIdIn(Collection<Long> bookingIds);
}
