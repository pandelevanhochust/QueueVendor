package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.BoardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Atomic board actions. Every response carries the resulting board as {"state": {...revision...}}. */
@RestController
@Tag(name = "Board")
public class BoardController {
    private final BoardService board;
    private final Auth auth;

    public BoardController(BoardService board, Auth auth) {
        this.board = board;
        this.auth = auth;
    }

    @Operation(summary = "Book 1–12 consecutive rounds; the server assigns ticket numbers", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.BookingRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BookingResponse.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/bookings")
    public Map<String, Object> book(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return board.book(text(body, "room"), text(body, "label"), text(body, "time"),
                body.path("rounds").asInt(1), text(body, "name"));
    }

    @Operation(summary = "Start a waiting round (only the earliest waiting round can start)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/start")
    public Map<String, Object> start(@PathVariable int number, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return board.start(number);
    }

    @Operation(summary = "Finish the round that is on air", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/finish")
    public Map<String, Object> finish(@PathVariable int number, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return board.finish(number);
    }

    @Operation(summary = "Mark an on-air round whose 10 minutes ran out as remind", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/expire")
    public Map<String, Object> expire(@PathVariable int number, HttpServletRequest req) {
        auth.requireAuthenticated(req);
        return board.expire(number);
    }

    @Operation(summary = "Move a waiting round to another start time", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.MoveRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardResult.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/board/rounds/{number}/move")
    public Map<String, Object> move(@PathVariable int number, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal who = auth.requireAuthenticated(req);
        boolean override = body.path("override").asBoolean(false);
        if (override && !who.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Chỉ quản trị viên mới có thể ghi đè lượt");
        }
        return board.move(number, text(body, "time"), override);
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }
}
