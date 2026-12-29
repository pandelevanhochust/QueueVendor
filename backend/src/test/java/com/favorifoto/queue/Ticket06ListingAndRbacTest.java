package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.entity.ListingStatus;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Pure zero-DB unit tests for Ticket 06 Listing lifecycle transitions and Platform Admin RBAC isolation.
 */
class Ticket06ListingAndRbacTest {

    @Test
    void listingStatusLifecycleTransitions() {
        assertTrue(ListingStatus.DRAFT.canSubmit());
        assertTrue(ListingStatus.REJECTED.canSubmit());
        assertFalse(ListingStatus.SUBMITTED.canSubmit());
        assertFalse(ListingStatus.APPROVED.canSubmit());
        assertFalse(ListingStatus.SUSPENDED.canSubmit());

        assertTrue(ListingStatus.APPROVED.canToggleVisible());
        assertFalse(ListingStatus.DRAFT.canToggleVisible());
        assertFalse(ListingStatus.SUBMITTED.canToggleVisible());
        assertFalse(ListingStatus.REJECTED.canToggleVisible());
        assertFalse(ListingStatus.SUSPENDED.canToggleVisible());

        assertEquals(ListingStatus.APPROVED, ListingStatus.SUBMITTED.transitionByPlatformAction("APPROVE"));
        assertEquals(ListingStatus.REJECTED, ListingStatus.SUBMITTED.transitionByPlatformAction("REJECT"));
        assertEquals(ListingStatus.SUSPENDED, ListingStatus.APPROVED.transitionByPlatformAction("SUSPEND"));
        assertEquals(ListingStatus.APPROVED, ListingStatus.SUSPENDED.transitionByPlatformAction("APPROVE"));

        assertThrows(ApiException.class, () -> ListingStatus.DRAFT.transitionByPlatformAction("APPROVE"));
        assertThrows(ApiException.class, () -> ListingStatus.REJECTED.transitionByPlatformAction("APPROVE"));
        assertThrows(ApiException.class, () -> ListingStatus.APPROVED.transitionByPlatformAction("REJECT"));
        assertThrows(ApiException.class, () -> ListingStatus.SUBMITTED.transitionByPlatformAction("SUSPEND"));
    }

    @Test
    void platformAdminPrincipalCannotAccessStudioContext() {
        AuthPrincipal platform = new AuthPrincipal(
                99L, null, AccountRole.PLATFORM_ADMIN, "Platform Admin", "admin", null, null, null);
        assertTrue(platform.isPlatformAdmin());
        assertFalse(platform.isAdmin());
        assertFalse(platform.isOwnerAdmin());
        assertFalse(platform.isStaff());

        ApiException ex = assertThrows(ApiException.class, platform::studioId);
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }
}
