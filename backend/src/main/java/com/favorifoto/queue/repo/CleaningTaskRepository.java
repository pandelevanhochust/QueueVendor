package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.CleaningTask;
import com.favorifoto.queue.entity.CleaningTaskStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CleaningTaskRepository extends JpaRepository<CleaningTask, Long> {
    List<CleaningTask> findByStudioIdAndOperatingDayIdOrderByDueAtAscIdAsc(Long studioId, Long operatingDayId);

    Optional<CleaningTask> findByIdAndStudioId(Long id, Long studioId);

    List<CleaningTask> findByStudioIdAndOperatingDayIdAndStatusOrderByCompletedAtDescIdDesc(
            Long studioId, Long operatingDayId, CleaningTaskStatus status);

    @Modifying
    @Query("delete from CleaningTask c where c.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
