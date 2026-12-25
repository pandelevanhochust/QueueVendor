package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.GuestService;
import com.favorifoto.queue.service.StateService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Transitional admin endpoints for legacy rooms & storage views until replaced by normalized domain APIs. */
@RestController
@Tag(name = "Studio Admin")
public class ManagerController {
    private final StateService state;
    private final GuestService guests;
    private final Auth auth;

    public ManagerController(StateService state, GuestService guests, Auth auth) {
        this.state = state;
        this.guests = guests;
        this.auth = auth;
    }

    @Operation(summary = "Replace the rooms/options layout, keeping bookings of options that carry a sourceIndex", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.RoomsRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomsResponse.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/manager/rooms")
    public Map<String, Object> rooms(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireAdmin(req);
        JsonNode options = state.saveRooms(body);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("options", options);
        out.put("revision", state.revision());
        return out;
    }

    @Operation(summary = "Stored customers, attendance log and who is clocked in", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.StorageResponse.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @GetMapping("/api/manager/storage")
    public Map<String, Object> storage(HttpServletRequest req) {
        auth.requireAdmin(req);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customers", guests.customers());
        out.put("attendance", state.attendanceLog());
        out.put("checkedIn", state.checkedIn());
        return out;
    }
}
