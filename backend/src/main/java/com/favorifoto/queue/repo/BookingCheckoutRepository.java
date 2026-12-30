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
    /** Fixed-Time Checkouts still holding a Room slot on the given Operating Day (LIVE Checkouts never hold a slot). */
    @Query("""
            select c from BookingCheckout c
            where c.studioId = :studioId and c.operatingDayId = :dayId
              and c.bookingType = com.favorifoto.queue.entity.BookingType.FIXED_TIME
              and c.status in (
                  com.favorifoto.queue.entity.BookingCheckout.Status.OPEN,
                  com.favorifoto.queue.entity.BookingCheckout.Status.AWAITING_VERIFICATION
              )
              and c.expiresAt > :now""")
    List<BookingCheckout> findHolding(
            @Param("studioId") long studioId, @Param("dayId") long dayId, @Param("now") Instant now);

    /** All active (unexpired OPEN or AWAITING_VERIFICATION) Checkouts for quota counting (both LIVE and FIXED_TIME). */
    @Query("""
            select c from BookingCheckout c
            where c.studioId = :studioId and c.operatingDayId = :dayId
              and c.status in (
                  com.favorifoto.queue.entity.BookingCheckout.Status.OPEN,
                  com.favorifoto.queue.entity.BookingCheckout.Status.AWAITING_VERIFICATION
              )
              and c.expiresAt > :now""")
    List<BookingCheckout> findActiveForQuota(
            @Param("studioId") long studioId, @Param("dayId") long dayId, @Param("now") Instant now);

    /** Checkouts awaiting Staff bank-transfer verification on today's Operating Day. */
    @Query("""
            select c from BookingCheckout c
            where c.studioId = :studioId and c.operatingDayId = :dayId
              and c.status = com.favorifoto.queue.entity.BookingCheckout.Status.AWAITING_VERIFICATION
              and c.expiresAt > :now
            order by c.transferSubmittedAt asc, c.createdAt asc""")
    List<BookingCheckout> findPendingVerification(
            @Param("studioId") long studioId, @Param("dayId") long dayId, @Param("now") Instant now);

    /** Reads only the owner, so the Checkout itself is loaded fresh after the day lock is taken. */
    @Query("select c.studioId from BookingCheckout c where c.token = :token")
    Optional<Long> findStudioId(@Param("token") String token);

    boolean existsByRoomIdAndStatusInAndExpiresAtAfter(
            Long roomId, List<BookingCheckout.Status> statuses, Instant now);

    List<BookingCheckout> findByStudioIdAndOperatingDayIdAndStatusInAndExpiresAtLessThanEqual(
            long studioId, long operatingDayId, List<BookingCheckout.Status> statuses, Instant now);

    @Modifying
    @Query("delete from BookingCheckout c where c.studioId = :studioId")
    int deleteByStudioId(@Param("studioId") long studioId);
}
