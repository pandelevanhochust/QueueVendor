package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.OperatingDay;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperatingDayRepository extends JpaRepository<OperatingDay, Long> {
    Optional<OperatingDay> findByStudioIdAndDayDate(Long studioId, LocalDate dayDate);

    List<OperatingDay> findByStudioIdAndDayDateBetweenOrderByDayDateDesc(
            Long studioId, LocalDate from, LocalDate to);

    List<OperatingDay> findByStudioIdAndDayDateBetweenOrderByDayDateAsc(
            Long studioId, LocalDate from, LocalDate to);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from OperatingDay d where d.id = :id")
    Optional<OperatingDay> lockById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from OperatingDay d where d.studioId = :studioId and d.dayDate = :dayDate")
    Optional<OperatingDay> lockByStudioIdAndDayDate(@Param("studioId") Long studioId, @Param("dayDate") LocalDate dayDate);

    @Modifying
    @Query("delete from OperatingDay d where d.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
