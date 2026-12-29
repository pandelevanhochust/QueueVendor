package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.entity.BookingType;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.BookingThrottle;
import com.favorifoto.queue.service.GuestBookingService;
import com.favorifoto.queue.service.GuestBookingService.BookingRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public self-booking. Nothing here needs a login, so the Studio always comes from the link or Checkout token. */
@RestController
@Tag(name = "Guest Booking")
public class GuestBookingController {
    private final GuestBookingService booking;
    private final BookingThrottle throttle;

    public GuestBookingController(GuestBookingService booking, BookingThrottle throttle) {
        this.booking = booking;
        this.throttle = throttle;
    }

    @Operation(summary = "Rooms, Themes with waiting counts, and Packages offered through a Booking Link")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.PublicCatalog.class)))
    @GetMapping("/api/public/studios/{code}")
    public Map<String, Object> catalog(@PathVariable String code) {
        return booking.catalog(code);
    }

    @Operation(summary = "Free start times today for a Room and Package, never within the next 30 minutes")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.PublicSlots.class)))
    @GetMapping("/api/public/studios/{code}/slots")
    public Map<String, Object> slots(@PathVariable String code, @RequestParam long roomId, @RequestParam long packageId) {
        return booking.slots(code, roomId, packageId);
    }

    @Operation(summary = "Book a slot, or hold it for 10 minutes when online payment is needed")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.PublicBookingRequest.class)))
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.PublicBookingResult.class)))
    @PostMapping("/api/public/studios/{code}/bookings")
    public ResponseEntity<Map<String, Object>> book(
            @PathVariable String code, @RequestBody JsonNode body, HttpServletRequest req) {
        throttle.check(ClientIp.resolve(req));
        return ResponseEntity.status(HttpStatus.CREATED).body(booking.book(code, new BookingRequest(
                text(body, "guestPhone"),
                text(body, "guestName"),
                id(body, "roomId"),
                id(body, "themeId"),
                id(body, "packageId"),
                text(body, "scheduledStart"),
                parseBookingType(text(body, "bookingType")))));
    }

    private static BookingType parseBookingType(String raw) {
        if (raw == null || raw.isBlank()) return BookingType.FIXED_TIME;
        try {
            return BookingType.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_TYPE",
                    "Loại đặt lượt không hợp lệ");
        }
    }

    @Operation(summary = "Read a Checkout; bank details are present only while the slot is held")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.CheckoutView.class)))
    @GetMapping("/api/public/checkouts/{token}")
    public Map<String, Object> checkout(@PathVariable String token) {
        return booking.checkout(token);
    }

    @Operation(summary = "Guest reports the transfer as sent; creates the Booking for Staff to verify. Safe to repeat")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.PublicBookingResult.class)))
    @PostMapping("/api/public/checkouts/{token}/confirm")
    public Map<String, Object> confirm(@PathVariable String token) {
        return booking.confirm(token);
    }

    @Operation(summary = "Give up an unpaid Checkout and release its slot")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.CheckoutView.class)))
    @PostMapping("/api/public/checkouts/{token}/cancel")
    public Map<String, Object> cancel(@PathVariable String token) {
        return booking.cancel(token);
    }

    private static String text(JsonNode body, String field) {
        return body.path(field).isTextual() ? body.get(field).asText() : null;
    }

    private static Long id(JsonNode body, String field) {
        return body.path(field).canConvertToLong() ? body.get(field).asLong() : null;
    }
}
