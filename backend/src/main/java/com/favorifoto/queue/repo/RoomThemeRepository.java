package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.RoomTheme;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoomThemeRepository extends JpaRepository<RoomTheme, Long> {
    List<RoomTheme> findByStudioIdOrderByDisplayOrderAscIdAsc(Long studioId);

    List<RoomTheme> findByStudioIdAndRoomIdOrderByDisplayOrderAscIdAsc(Long studioId, Long roomId);

    Optional<RoomTheme> findByIdAndStudioId(Long id, Long studioId);

    @Modifying
    @Query("delete from RoomTheme t where t.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
