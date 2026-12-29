package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.SessionEvent;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SessionEventRepository extends JpaRepository<SessionEvent, Long> {
    Optional<SessionEvent> findByIdAndStudioId(Long id, Long studioId);

    List<SessionEvent> findByStudioIdAndOperatingDayIdOrderByCreatedAtDescIdDesc(Long studioId, Long operatingDayId);

    List<SessionEvent> findByStudioIdAndOperatingDayIdAndRoomIdAndIdGreaterThanAndUndoneAtIsNull(
            Long studioId, Long operatingDayId, Long roomId, Long id);

    List<SessionEvent> findByStudioIdAndOperatingDayIdAndBookingIdAndIdGreaterThanAndUndoneAtIsNull(
            Long studioId, Long operatingDayId, Long bookingId, Long id);

    @Modifying
    @Query("delete from SessionEvent e where e.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
