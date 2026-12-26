package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Booking;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(Long studioId, Long operatingDayId);

    List<Booking> findByStudioIdAndOperatingDayIdInOrderByCreatedAtDescIdDesc(
            Long studioId, Collection<Long> operatingDayIds);

    Optional<Booking> findByIdAndStudioId(Long id, Long studioId);

    @Modifying
    @Query("delete from Booking b where b.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
