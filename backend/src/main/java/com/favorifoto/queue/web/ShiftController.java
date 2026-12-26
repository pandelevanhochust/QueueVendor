package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.ShiftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Shifts & Cleaning")
public class ShiftController {
    private final ShiftService shifts;
    private final Auth auth;

    public ShiftController(ShiftService shifts, Auth auth) {
        this.shifts = shifts;
        this.auth = auth;
    }

    @Operation(
            summary = "Get today's GMT+7 Shift clock-in/out records and derived on-duty Staff list",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.TodayShiftsView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/shifts/today")
    public Map<String, Object> today(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return shifts.getToday(caller);
    }

    @Operation(
            summary = "Record a GMT+7 Shift clock-in (IN) or clock-out (OUT). STAFF always records for self; Admins may record for any account in their Studio.",
            security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(schema = @Schema(implementation = ApiModels.RecordShiftRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.TodayShiftsView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/shifts")
    public Map<String, Object> record(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Long accountId = body != null && body.has("accountId") && body.get("accountId").canConvertToLong()
                ? body.get("accountId").asLong()
                : null;
        String action = body != null && body.has("action") && !body.get("action").isNull()
                ? body.get("action").asText()
                : null;
        return shifts.recordShift(caller, accountId, action);
    }
}
