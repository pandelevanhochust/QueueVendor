package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.TeamService;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Team")
public class TeamController {
    private final TeamService team;
    private final Auth auth;

    public TeamController(TeamService team, Auth auth) {
        this.team = team;
        this.auth = auth;
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }

    @Operation(summary = "List team accounts belonging to the caller's Studio", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.TeamAccountList.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/team/accounts")
    public Map<String, Object> list(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return Map.of("accounts", team.list(caller));
    }

    @Operation(summary = "Create a Co-Admin (Owner Admin only) or Staff account in the caller's Studio", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.CreateTeamAccountRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.AccountView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/team/accounts")
    public ResponseEntity<Map<String, Object>> create(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        String loginId = text(body, "loginId");
        String displayName = text(body, "displayName");
        if (displayName == null) displayName = text(body, "name");
        String role = text(body, "role");
        String password = text(body, "password");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(team.create(caller, loginId, displayName, role, password));
    }

    @Operation(summary = "Reset a team member's password and immediately revoke all their active sessions", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.ResetPasswordRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/team/accounts/{id}/password")
    public Map<String, Object> resetPassword(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        team.resetPassword(caller, id, text(body, "password"));
        return Map.of("ok", true);
    }

    @Operation(summary = "Update a team member's display name or active status (deactivating revokes sessions immediately)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.UpdateTeamAccountRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.AccountView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PatchMapping("/api/team/accounts/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        String displayName = body != null && body.has("displayName") ? text(body, "displayName") : null;
        Boolean active = body != null && body.has("active") && body.get("active").isBoolean()
                ? body.get("active").asBoolean()
                : null;
        return team.update(caller, id, displayName, active);
    }

    @Operation(summary = "Delete a team member account and immediately revoke all their active sessions", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @DeleteMapping("/api/team/accounts/{id}")
    public Map<String, Object> delete(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        team.delete(caller, id);
        return Map.of("ok", true);
    }
}
