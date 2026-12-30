package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.favorifoto.queue.entity.Listing;
import com.favorifoto.queue.entity.ListingStatus;
import com.favorifoto.queue.service.PublicListingService;
import org.junit.jupiter.api.Test;

/**
 * Pure zero-DB unit tests for Ticket 07 BOOKING_APP_ENABLED and Listing public discoverability gating.
 */
class Ticket07BookingAppTest {

    @Test
    void disabledBookingAppHidesAllListings() {
        Listing l = new Listing();
        l.setStatus(ListingStatus.APPROVED);
        l.setVisible(true);
        assertFalse(PublicListingService.isPubliclyDiscoverable(false, l));
    }

    @Test
    void onlyApprovedAndVisibleListingsArePublicWhenEnabled() {
        Listing l = new Listing();
        l.setVisible(true);

        for (ListingStatus st : ListingStatus.values()) {
            l.setStatus(st);
            if (st == ListingStatus.APPROVED) {
                assertTrue(PublicListingService.isPubliclyDiscoverable(true, l));
            } else {
                assertFalse(PublicListingService.isPubliclyDiscoverable(true, l),
                        "Status " + st + " must never be publicly discoverable");
            }
        }

        l.setStatus(ListingStatus.APPROVED);
        l.setVisible(false);
        assertFalse(PublicListingService.isPubliclyDiscoverable(true, l),
                "Approved but hidden listing must return 404");
        assertFalse(PublicListingService.isPubliclyDiscoverable(true, null));
    }
}
