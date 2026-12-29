package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.favorifoto.queue.entity.BookingCheckout;
import com.favorifoto.queue.entity.BookingType;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Pure zero-DB unit tests for Ticket 05 Payment Verification Gate checkout hold semantics.
 */
class Ticket05PaymentGateTest {

    @Test
    void openCheckoutHoldsSlotStrictlyBeforeExpiryOnly() {
        Instant t0 = Instant.parse("2026-12-25T03:00:00Z");
        Instant exp = Instant.parse("2026-12-25T03:10:00Z");
        BookingCheckout c = new BookingCheckout();
        c.setBookingType(BookingType.FIXED_TIME);
        c.setStatus(BookingCheckout.Status.OPEN);
        c.setExpiresAt(exp);

        assertTrue(c.holdsSlot(t0));
        assertTrue(c.holdsSlot(exp.minusSeconds(1)));
        assertFalse(c.holdsSlot(exp), "Strict 10-min expiry: at expiresAt slot is no longer held");
        assertFalse(c.holdsSlot(exp.plusSeconds(1)));
    }

    @Test
    void liveCheckoutNeverHoldsRoomSlot() {
        Instant now = Instant.parse("2026-12-25T03:00:00Z");
        BookingCheckout c = new BookingCheckout();
        c.setBookingType(BookingType.LIVE);
        c.setStatus(BookingCheckout.Status.OPEN);
        c.setExpiresAt(now.plusSeconds(600));
        assertFalse(c.holdsSlot(now), "Live Checkouts must hold no Room time");
        c.setStatus(BookingCheckout.Status.AWAITING_VERIFICATION);
        assertFalse(c.holdsSlot(now), "Live Checkouts awaiting verification must still hold no Room time");
    }

    @Test
    void awaitingVerificationHoldsSlotUntilExtendedThirtyMinuteExpiry() {
        Instant t0 = Instant.parse("2026-12-25T03:05:00Z");
        Instant exp = Instant.parse("2026-12-25T03:35:00Z");
        BookingCheckout c = new BookingCheckout();
        c.setStatus(BookingCheckout.Status.AWAITING_VERIFICATION);
        c.setExpiresAt(exp);

        assertTrue(c.holdsSlot(t0));
        assertTrue(c.holdsSlot(exp.minusSeconds(1)));
        assertFalse(c.holdsSlot(exp));
    }

    @Test
    void completedAndCanceledCheckoutsNeverHoldSlot() {
        Instant now = Instant.parse("2026-12-25T03:05:00Z");
        BookingCheckout c = new BookingCheckout();
        c.setExpiresAt(now.plusSeconds(600));

        c.setStatus(BookingCheckout.Status.COMPLETED);
        assertFalse(c.holdsSlot(now));

        c.setStatus(BookingCheckout.Status.CANCELED);
        assertFalse(c.holdsSlot(now));
    }
}
