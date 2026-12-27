package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.TaskTag;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TaskTagRepository extends JpaRepository<TaskTag, Long> {
    List<TaskTag> findByStudioIdOrderByIdAsc(Long studioId);

    Optional<TaskTag> findByIdAndStudioId(Long id, Long studioId);

    boolean existsByStudioIdAndNameIgnoreCase(Long studioId, String name);

    boolean existsByStudioIdAndNameIgnoreCaseAndIdNot(Long studioId, String name, Long id);

    @Modifying
    @Query("delete from TaskTag t where t.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
