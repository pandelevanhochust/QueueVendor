package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.BookingPackage;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingPackageRepository extends JpaRepository<BookingPackage, Long> {
    List<BookingPackage> findByStudioIdOrderByDisplayOrderAscIdAsc(Long studioId);

    Optional<BookingPackage> findByIdAndStudioId(Long id, Long studioId);

    @Modifying
    @Query("delete from BookingPackage p where p.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
