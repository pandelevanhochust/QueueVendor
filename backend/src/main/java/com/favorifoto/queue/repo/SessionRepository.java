package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SessionRepository extends JpaRepository<Session, Long> {
    List<Session> findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
            Long studioId, Long operatingDayId);

    List<Session> findByStudioIdAndOperatingDayIdInOrderByScheduledStartAscSequenceOrderAscIdAsc(
            Long studioId, Collection<Long> operatingDayIds);

    List<Session> findByStudioIdAndOperatingDayIdAndStatusIn(
            Long studioId, Long operatingDayId, Collection<SessionStatus> statuses);

    List<Session> findTop100ByStudioIdAndRoomIdAndStatusAndStartedAtIsNotNullAndFinishedAtIsNotNullOrderByFinishedAtDesc(
            Long studioId, Long roomId, SessionStatus status);

    List<Session> findByBookingIdOrderBySequenceOrderAscIdAsc(Long bookingId);

    Optional<Session> findByIdAndStudioId(Long id, Long studioId);

    boolean existsByStudioIdAndRoomIdAndOperatingDayIdAndStatusIn(
            Long studioId, Long roomId, Long operatingDayId, Collection<SessionStatus> statuses);

    boolean existsByStudioIdAndRoomId(Long studioId, Long roomId);

    @Modifying
    @Query("delete from Session s where s.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
