package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.CleaningService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Shifts & Cleaning")
public class CleaningController {
    private final CleaningService cleaning;
    private final Auth auth;

    public CleaningController(CleaningService cleaning, Auth auth) {
        this.cleaning = cleaning;
        this.auth = auth;
    }

    @Operation(
            summary = "Get shared GMT+7 Cleaning Task due status, active checklist, and today's completion history",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.CleaningStatusView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/cleaning/status")
    public Map<String, Object> status(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return cleaning.getStatus(caller);
    }

    @Operation(
            summary = "Mark the current Studio Cleaning Task as Done (persisted with Staff name and GMT+7 timestamp)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(schema = @Schema(implementation = ApiModels.CompleteCleaningRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.CleaningStatusView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/cleaning/complete")
    public Map<String, Object> complete(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Long taskId = body != null && body.has("taskId") && body.get("taskId").canConvertToLong()
                ? body.get("taskId").asLong()
                : null;
        List<String> completedItems = null;
        if (body != null && body.has("completedItems") && body.get("completedItems").isArray()) {
            completedItems = new ArrayList<>();
            for (JsonNode n : body.get("completedItems")) {
                if (!n.isNull()) completedItems.add(n.asText());
            }
        }
        return cleaning.complete(caller, taskId, completedItems);
    }

    @Operation(
            summary = "Snooze the active due Cleaning Task for 20 minutes across all Studio devices",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.CleaningStatusView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/cleaning/snooze")
    public Map<String, Object> snooze(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return cleaning.snooze(caller);
    }
}
