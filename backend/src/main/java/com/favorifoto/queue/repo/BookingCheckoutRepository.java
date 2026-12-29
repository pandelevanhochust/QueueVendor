package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.BookingCheckout;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingCheckoutRepository extends JpaRepository<BookingCheckout, String> {
    /** Checkouts still holding a slot on the given Operating Day. */
    @Query("""
            select c from BookingCheckout c
            where c.studioId = :studioId and c.operatingDayId = :dayId
              and c.status = com.favorifoto.queue.entity.BookingCheckout.Status.OPEN and c.expiresAt > :now""")
    List<BookingCheckout> findHolding(
            @Param("studioId") long studioId, @Param("dayId") long dayId, @Param("now") Instant now);

    /** Reads only the owner, so the Checkout itself is loaded fresh after the day lock is taken. */
    @Query("select c.studioId from BookingCheckout c where c.token = :token")
    Optional<Long> findStudioId(@Param("token") String token);

    boolean existsByRoomIdAndStatusAndExpiresAtAfter(Long roomId, BookingCheckout.Status status, Instant now);

    List<BookingCheckout> findByStudioIdAndOperatingDayIdAndStatusAndExpiresAtLessThanEqual(
            long studioId, long operatingDayId, BookingCheckout.Status status, Instant now);

    @Modifying
    @Query("delete from BookingCheckout c where c.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
