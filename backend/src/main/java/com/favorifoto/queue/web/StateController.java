package com.favorifoto.queue.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.StateService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The staff board. Everything here needs a staff (or manager) login. */
@RestController
@Tag(name = "Board")
public class StateController {
    private final StateService state;
    private final Auth auth;

    public StateController(StateService state, Auth auth) {
        this.state = state;
        this.auth = auth;
    }

    /** With ?since=N, answers {unchanged:true} when the board is still at revision N (cheap polling). */
    @Operation(summary = "Read the board (or poll for changes)", security = @SecurityRequirement(name = "staffCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.BoardState.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @GetMapping("/api/state")
    public Map<String, Object> get(@RequestParam(required = false) Long since, HttpServletRequest req) {
        auth.requireStaff(req);
        return since == null ? state.read() : state.readIfChanged(since);
    }

    @Operation(summary = "Replace the whole board (legacy; kept for the old index.html)", security = @SecurityRequirement(name = "staffCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.SaveBoardRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.SaveBoardResponse.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/state")
    public Map<String, Object> save(@RequestBody JsonNode body, HttpServletRequest req) {
        long revision = state.save(body, auth.requireStaff(req).manager());
        return Map.of("ok", true, "revision", revision);
    }

    @Operation(summary = "Clock a staff member in or out", security = @SecurityRequirement(name = "staffCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.AttendanceRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.AttendanceResponse.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/attendance")
    public Map<String, Object> attendance(@RequestBody JsonNode body, HttpServletRequest req) {
        Auth.Principal who = auth.requireStaff(req);
        // Staff are recorded under their own account name, never a name typed into the form.
        Map<String, Object> board = state.addAttendance(body, who.manager() ? null : who.name());
        return Map.of("ok", true, "state", board);
    }
}
