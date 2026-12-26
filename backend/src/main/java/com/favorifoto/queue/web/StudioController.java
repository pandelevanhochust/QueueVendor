package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.OperatingDayService;
import com.favorifoto.queue.service.StudioSettingsService;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Studio & Operating Day")
public class StudioController {
    private final StudioSettingsService settings;
    private final OperatingDayService operatingDays;
    private final Auth auth;

    public StudioController(StudioSettingsService settings, OperatingDayService operatingDays, Auth auth) {
        this.settings = settings;
        this.operatingDays = operatingDays;
        this.auth = auth;
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.has(field) && !body.get(field).isNull()
                ? body.get(field).asText()
                : null;
    }

    @Operation(summary = "Read the caller's Studio settings including default GMT+7 Operating Hours", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.StudioSettingsView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/studio/settings")
    public Map<String, Object> getSettings(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return settings.getSettings(caller.studioId());
    }

    @Operation(summary = "Update the caller's Studio name and default 24-hour GMT+7 Operating Hours (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.UpdateStudioSettingsRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.StudioSettingsView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PatchMapping("/api/studio/settings")
    public Map<String, Object> updateSettings(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        String name = text(body, "name");
        String openTime = text(body, "defaultOpenTime");
        String closeTime = text(body, "defaultCloseTime");
        Boolean cleaningEnabled = body != null && body.has("cleaningEnabled")
                && body.get("cleaningEnabled").isBoolean()
                ? body.get("cleaningEnabled").asBoolean()
                : null;
        Integer cleaningIntervalMinutes = body != null && body.has("cleaningIntervalMinutes")
                && body.get("cleaningIntervalMinutes").canConvertToInt()
                ? body.get("cleaningIntervalMinutes").asInt()
                : null;
        List<String> cleaningChecklist = null;
        if (body != null && body.has("cleaningChecklist") && body.get("cleaningChecklist").isArray()) {
            cleaningChecklist = new ArrayList<>();
            for (JsonNode n : body.get("cleaningChecklist")) {
                if (!n.isNull()) cleaningChecklist.add(n.asText());
            }
        }
        return settings.updateSettings(
                caller.studioId(),
                name,
                openTime,
                closeTime,
                cleaningEnabled,
                cleaningIntervalMinutes,
                cleaningChecklist);
    }

    @Operation(summary = "Get or lazily create today's GMT+7 Operating Day (rolls over automatically at 00:00 GMT+7 resetting tickets to #1)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.OperatingDayView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/operating-day/today")
    public Map<String, Object> today(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return operatingDays.toView(operatingDays.getOrCreateToday(caller.studioId()));
    }
}
