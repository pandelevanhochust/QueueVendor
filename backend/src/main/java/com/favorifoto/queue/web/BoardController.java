package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.entity.BookingType;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.GuestBookingService;
import com.favorifoto.queue.service.QueueBoardService;
import com.favorifoto.queue.service.BookingPlacement.SegmentInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Live Queue Board queries & atomic multi-segment Booking mutations scoped to the caller's Studio.
 */
@RestController
@Tag(name = "Queue Board")
public class BoardController {
    private final QueueBoardService queueBoard;
    private final GuestBookingService guestBookings;
    private final Auth auth;

    public BoardController(QueueBoardService queueBoard, GuestBookingService guestBookings, Auth auth) {
        this.queueBoard = queueBoard;
        this.guestBookings = guestBookings;
        this.auth = auth;
    }

    @Operation(summary = "Read today's GMT+7 Operating Day Queue Board (or delta-poll via ?since=<revision>)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.QueueBoardResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/board")
    public Map<String, Object> getBoard(@RequestParam(required = false) Long since, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.getBoard(caller.studioId(), since);
    }

    @Operation(summary = "Atomically create one Booking with 1..12 Sessions (same-room multi-session or multi-room chained)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.CreateBookingRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.CreateBookingResponse.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/bookings")
    public ResponseEntity<Map<String, Object>> book(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        List<SegmentInput> segments = parseSegments(body);
        BookingType type = parseBookingType(text(body, "type"));
        Map<String, Object> result = queueBoard.createBooking(
                caller.studioId(),
                caller.accountId(),
                text(body, "guestName"),
                text(body, "staffNote"),
                type,
                segments);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @Operation(summary = "Record a Guest's Arrival at the Studio counter (idempotent)", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/bookings/{id}/arrival")
    public Map<String, Object> recordArrival(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.recordArrival(caller.studioId(), id, caller.accountId());
    }

    @Operation(summary = "Convert a late FIXED_TIME Booking to LIVE, releasing unstarted reservations and preserving ticket & QR Link", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/bookings/{id}/convert-to-live")
    public Map<String, Object> convertToLive(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.convertBookingToLive(caller.studioId(), id, caller.accountId());
    }

    @Operation(summary = "Call the next eligible Guest into a Room via R4 (or explicit sessionId with override=true)", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/rooms/{roomId}/call-next")
    public Map<String, Object> callNext(
            @PathVariable long roomId,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Long sessionId = body != null && body.has("sessionId") && body.get("sessionId").canConvertToLong()
                ? body.get("sessionId").asLong()
                : null;
        boolean override = body != null && body.path("override").asBoolean(false);
        return queueBoard.callNext(caller.studioId(), roomId, sessionId, override, caller.accountId());
    }

    @Operation(summary = "Start the earliest eligible WAITING Session in a Room (WAITING -> ON_AIR)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SessionActionResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/sessions/{id}/start")
    public Map<String, Object> startSession(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.startSession(caller.studioId(), id, caller.accountId());
    }

    @Operation(summary = "Finish an ON_AIR or REMIND Session (-> DONE), optionally chaining Call Next; idempotent when already DONE", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SessionActionResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/sessions/{id}/finish")
    public Map<String, Object> finishSession(
            @PathVariable long id,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        boolean callNext = body != null && body.path("callNext").asBoolean(false);
        return queueBoard.finishSession(caller.studioId(), id, callNext, caller.accountId());
    }

    @Operation(summary = "Handle Missed Call on a currently called Session (R5: +2 places/NO_SHOW for LIVE; Convert to Live for FIXED_TIME)", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/sessions/{id}/missed-call")
    public Map<String, Object> missedCall(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.missedCall(caller.studioId(), id, caller.accountId());
    }

    @Operation(summary = "Undo a Staff queue action within 30 seconds if no later dependent event occurred", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/session-events/{id}/undo")
    public Map<String, Object> undoSessionEvent(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.undoSessionEvent(caller.studioId(), id, caller.accountId());
    }

    @Operation(summary = "Cancel a WAITING Session (WAITING -> CANCELED); frees slot and unblocks later Sessions", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SessionActionResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/sessions/{id}/cancel")
    public Map<String, Object> cancelSession(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.cancelSession(caller.studioId(), id);
    }

    @Operation(summary = "Mark a WAITING Session as NO_SHOW (WAITING -> NO_SHOW); frees slot and unblocks later Sessions", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SessionActionResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/sessions/{id}/no-show")
    public Map<String, Object> noShowSession(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.noShowSession(caller.studioId(), id);
    }

    @Operation(summary = "Move a WAITING Session to another time or active Room (Admin-only bounded conflict override)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.MoveSessionRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SessionActionResponse.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/sessions/{id}/move")
    public Map<String, Object> moveSession(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Long roomId = body != null && body.has("roomId") && body.get("roomId").canConvertToLong()
                ? body.get("roomId").asLong()
                : null;
        String scheduledStart = text(body, "scheduledStart");
        boolean override = body != null && body.path("override").asBoolean(false);
        return queueBoard.moveSession(caller.studioId(), id, roomId, scheduledStart, override, caller.isAdmin());
    }

    @Operation(summary = "Edit guestName and/or staffNote on an active Booking", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.UpdateBookingRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.UpdateBookingResponse.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PatchMapping("/api/board/bookings/{id}")
    public Map<String, Object> updateBooking(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        boolean hasGuestName = body != null && body.has("guestName") && !body.get("guestName").isNull();
        boolean hasStaffNote = body != null && body.has("staffNote") && !body.get("staffNote").isNull();
        return queueBoard.updateBooking(
                caller.studioId(),
                id,
                hasGuestName,
                text(body, "guestName"),
                hasStaffNote,
                text(body, "staffNote"));
    }

    @Operation(summary = "List online Checkouts awaiting Staff bank-transfer verification", security = @SecurityRequirement(name = "sessionCookie"))
    @GetMapping("/api/board/checkouts/pending")
    public Map<String, Object> listPendingCheckouts(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return Map.of("pendingCheckouts", guestBookings.listPendingCheckouts(caller.studioId()));
    }

    @Operation(summary = "Confirm payment on a pending Checkout, atomically promoting its reservation into a PAID Booking on the Queue Board", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/checkouts/{token}/confirm-payment")
    public Map<String, Object> confirmCheckoutPayment(@PathVariable String token, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Map<String, Object> res = new java.util.LinkedHashMap<>(
                guestBookings.confirmCheckoutPayment(caller.studioId(), token, caller.accountId()));
        res.put("board", queueBoard.getBoard(caller.studioId(), null));
        return res;
    }

    @Operation(summary = "Reject a pending Checkout payment and release its reservation", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/board/checkouts/{token}/reject-payment")
    public Map<String, Object> rejectCheckoutPayment(
            @PathVariable String token,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        String reason = text(body, "reason");
        Map<String, Object> res = new java.util.LinkedHashMap<>(
                guestBookings.rejectCheckoutPayment(caller.studioId(), token, caller.accountId(), reason));
        res.put("board", queueBoard.getBoard(caller.studioId(), null));
        return res;
    }

    @Operation(summary = "Confirm that an online Guest's bank transfer arrived (TO_VERIFY -> PAID)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardAck.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/bookings/{id}/payment-verified")
    public Map<String, Object> verifyPayment(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.verifyPayment(caller.studioId(), id);
    }

    @Operation(summary = "Mark online Bookings as noticed so their notification clears for the whole Studio", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.SeenBookingsRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardAck.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/online-bookings/seen")
    public Map<String, Object> markSeen(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Set<Long> ids = new HashSet<>();
        for (JsonNode n : body.path("bookingIds")) {
            if (n.canConvertToLong()) ids.add(n.asLong());
        }
        return queueBoard.markOnlineBookingsSeen(caller.studioId(), ids);
    }

    private static List<SegmentInput> parseSegments(JsonNode body) {
        if (body == null || !body.path("segments").isArray()) {
            return List.of();
        }
        List<SegmentInput> out = new ArrayList<>();
        for (JsonNode item : body.get("segments")) {
            Long roomId = item.has("roomId") && item.get("roomId").canConvertToLong()
                    ? item.get("roomId").asLong()
                    : null;
            String start = item.has("scheduledStart") && item.get("scheduledStart").isTextual()
                    ? item.get("scheduledStart").asText()
                    : null;
            Integer duration = item.has("durationMinutes") && item.get("durationMinutes").canConvertToInt()
                    ? item.get("durationMinutes").asInt()
                    : null;
            Integer shoots = item.path("shootCount").canConvertToInt() ? item.get("shootCount").asInt() : null;
            Long themeId = item.path("themeId").canConvertToLong() ? item.get("themeId").asLong() : null;
            out.add(new SegmentInput(roomId, start, duration, shoots, themeId));
        }
        return out;
    }

    private static BookingType parseBookingType(String raw) {
        if (raw == null || raw.isBlank()) return BookingType.FIXED_TIME;
        try {
            return BookingType.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_TYPE",
                    "Loại đặt lịch không hợp lệ (chỉ chấp nhận LIVE hoặc FIXED_TIME)");
        }
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }
}
