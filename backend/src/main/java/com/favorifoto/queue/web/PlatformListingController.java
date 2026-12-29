package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.ListingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform Admin moderation console endpoints (strictly PLATFORM_ADMIN only). */
@RestController
@Tag(name = "Platform Moderation")
public class PlatformListingController {
    private final ListingService listingService;
    private final Auth auth;

    public PlatformListingController(ListingService listingService, Auth auth) {
        this.listingService = listingService;
        this.auth = auth;
    }

    @Operation(summary = "List Studio Listings for Platform Admin review", security = @SecurityRequirement(name = "sessionCookie"))
    @GetMapping("/api/platform/listings")
    public Map<String, Object> listListings(
            @RequestParam(required = false) String status,
            HttpServletRequest req) {
        auth.requirePlatformAdmin(req);
        return Map.of("listings", listingService.listForPlatform(status));
    }

    @Operation(summary = "Approve, reject (with reviewNote), or suspend a Studio Listing", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/platform/listings/{id}/review")
    public Map<String, Object> reviewListing(
            @PathVariable long id,
            @RequestBody JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal admin = auth.requirePlatformAdmin(req);
        String action = body != null && body.path("action").isTextual() ? body.get("action").asText() : null;
        String reviewNote = body != null && body.path("reviewNote").isTextual() ? body.get("reviewNote").asText() : null;
        return listingService.reviewListing(id, admin.accountId(), action, reviewNote);
    }
}
