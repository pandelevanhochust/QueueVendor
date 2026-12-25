package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.BoardService;
import com.favorifoto.queue.service.QueueBoardService;
import com.favorifoto.queue.service.QueueBoardService.SegmentInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
@Tag(name = "Board")
public class BoardController {
    private final QueueBoardService queueBoard;
    private final BoardService legacyBoard;
    private final Auth auth;

    public BoardController(QueueBoardService queueBoard, BoardService legacyBoard, Auth auth) {
        this.queueBoard = queueBoard;
        this.legacyBoard = legacyBoard;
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

    @Operation(summary = "Atomically create one Booking with 1..12 Sessions (same-room multi-round or multi-room chained)", security = @SecurityRequirement(name = "sessionCookie"))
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
        Map<String, Object> result = queueBoard.createBooking(
                caller.studioId(),
                caller.accountId(),
                text(body, "guestName"),
                text(body, "staffNote"),
                segments);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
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
        return queueBoard.startSession(caller.studioId(), id);
    }

    @Operation(summary = "Finish an ON_AIR or REMIND Session (-> DONE); idempotent when already DONE", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SessionActionResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/board/sessions/{id}/finish")
    public Map<String, Object> finishSession(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return queueBoard.finishSession(caller.studioId(), id);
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

    @Operation(summary = "Start a waiting round (legacy; replaced in Ticket 05)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/start")
    public Map<String, Object> start(@PathVariable int number, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return legacyBoard.start(number);
    }

    @Operation(summary = "Finish the round that is on air (legacy; replaced in Ticket 05)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/finish")
    public Map<String, Object> finish(@PathVariable int number, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return legacyBoard.finish(number);
    }

    @Operation(summary = "Mark an on-air round whose 10 minutes ran out as remind (legacy; replaced in Ticket 05)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/expire")
    public Map<String, Object> expire(@PathVariable int number, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return legacyBoard.expire(number);
    }

    @Operation(summary = "Move a waiting round to another start time (legacy; replaced in Ticket 05)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.MoveRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/move")
    public Map<String, Object> move(@PathVariable int number, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal who = auth.requireAuthenticated(req);
        boolean override = body.path("override").asBoolean(false);
        if (override && !who.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Chỉ quản trị viên mới có thể ghi đè lượt");
        }
        return legacyBoard.move(number, text(body, "time"), override);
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
            out.add(new SegmentInput(roomId, start, duration));
        }
        return out;
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }
}
