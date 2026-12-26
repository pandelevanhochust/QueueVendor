package com.favorifoto.queue.web;

import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.QrLinkService;
import com.favorifoto.queue.service.QrLinkService.QrLinkIssuance;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated Staff/Admin endpoint for persistent reusable Booking QR Links.
 */
@RestController
@Tag(name = "Guest QR")
public class QrLinkController {
    private final QrLinkService qrLinks;
    private final Auth auth;
    private final String publicUrl;

    public QrLinkController(QrLinkService qrLinks, Auth auth, @Value("${app.public-url:}") String publicUrl) {
        this.qrLinks = qrLinks;
        this.auth = auth;
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim();
    }

    @Operation(
            summary = "Get or create the single reusable QR Link for a Booking (201 on first create, 200 on reuse)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BookingQrLinkResponse.class))),
            @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.BookingQrLinkResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/bookings/{bookingId}/qr")
    public ResponseEntity<Map<String, Object>> getOrCreateBookingQr(
            @PathVariable long bookingId, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        QrLinkIssuance issued = qrLinks.getOrCreateForBooking(caller.studioId(), bookingId);
        String base = resolvePublicBase(req);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", issued.token());
        out.put("url", base + "/guest?token=" + issued.token());
        out.put("bookingId", issued.bookingId());
        out.put("ticketNumber", issued.ticketNumber());
        out.put("guestName", issued.guestName());
        out.put("expiresAt", issued.expiresAt().toString());
        out.put("created", issued.created());
        return ResponseEntity.status(issued.created() ? HttpStatus.CREATED : HttpStatus.OK).body(out);
    }

    private String resolvePublicBase(HttpServletRequest req) {
        String base = publicUrl;
        if (base.isEmpty()) {
            String proto = req.getHeader("X-Forwarded-Proto");
            String scheme = proto == null || proto.isBlank() ? "http" : proto.split(",")[0].trim();
            String host = req.getHeader("Host");
            base = scheme + "://" + (host == null || host.isBlank() ? "localhost:8000" : host);
        }
        return base.replaceAll("/+$", "");
    }
}
