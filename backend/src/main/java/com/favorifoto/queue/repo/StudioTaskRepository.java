package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.StudioTask;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StudioTaskRepository extends JpaRepository<StudioTask, Long> {
    List<StudioTask> findByStudioIdAndOperatingDayIdOrderByIdAsc(Long studioId, Long operatingDayId);

    Optional<StudioTask> findByIdAndStudioId(Long id, Long studioId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update StudioTask t set t.tagId = null where t.studioId = :studioId and t.tagId = :tagId")
    void clearTagForStudio(@Param("studioId") Long studioId, @Param("tagId") Long tagId);

    @Modifying
    @Query("delete from StudioTask t where t.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
