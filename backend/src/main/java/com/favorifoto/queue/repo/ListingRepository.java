package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Listing;
import com.favorifoto.queue.entity.ListingStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ListingRepository extends JpaRepository<Listing, Long> {
    Optional<Listing> findByStudioId(long studioId);

    List<Listing> findAllByOrderByUpdatedAtDescIdDesc();

    List<Listing> findByStatusOrderBySubmittedAtAscIdAsc(ListingStatus status);

    List<Listing> findByStatusAndVisibleTrueOrderByUpdatedAtDescIdDesc(ListingStatus status);

    @Modifying
    @Query("delete from Listing l where l.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
