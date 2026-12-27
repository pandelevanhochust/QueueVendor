package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Room;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoomRepository extends JpaRepository<Room, Long> {
    List<Room> findByStudioIdOrderByDisplayOrderAscIdAsc(Long studioId);

    List<Room> findByStudioIdAndActiveOrderByDisplayOrderAscIdAsc(Long studioId, boolean active);

    Optional<Room> findByIdAndStudioId(Long id, Long studioId);

    @Modifying
    @Query("delete from Room r where r.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
