package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Booking;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(Long studioId, Long operatingDayId);

    Optional<Booking> findByIdAndStudioId(Long id, Long studioId);
}
