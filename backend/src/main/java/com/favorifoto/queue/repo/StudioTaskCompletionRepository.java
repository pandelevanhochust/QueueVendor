package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.StudioTaskCompletion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StudioTaskCompletionRepository extends JpaRepository<StudioTaskCompletion, Long> {
    List<StudioTaskCompletion> findByStudioIdAndOperatingDayIdOrderByCompletedAtDescIdDesc(
            Long studioId, Long operatingDayId);

    @Modifying
    @Query("delete from StudioTaskCompletion c where c.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
