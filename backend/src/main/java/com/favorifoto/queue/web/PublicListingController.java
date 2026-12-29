package com.favorifoto.queue.web;

import com.favorifoto.queue.service.PublicListingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gated public Booking App endpoints (returns 404 when BOOKING_APP_ENABLED=false or Listing not APPROVED & visible). */
@RestController
@Tag(name = "Public Booking App")
public class PublicListingController {
    private final PublicListingService publicListings;

    public PublicListingController(PublicListingService publicListings) {
        this.publicListings = publicListings;
    }

    @Operation(summary = "List approved & visible Studios with live Wait Estimates (gated by BOOKING_APP_ENABLED)")
    @GetMapping("/api/public/listings")
    public Map<String, Object> listStudios(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String district,
            @RequestParam(required = false) String city) {
        return publicListings.listPublicStudios(q, district, city);
    }

    @Operation(summary = "Show one approved & visible Studio with live Room showtimes & Wait Estimates (gated by BOOKING_APP_ENABLED)")
    @GetMapping("/api/public/listings/{id}")
    public Map<String, Object> getStudio(@PathVariable long id) {
        return publicListings.getPublicStudio(id);
    }
}
