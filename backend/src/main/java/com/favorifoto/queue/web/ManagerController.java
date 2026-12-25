package com.favorifoto.queue.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.GuestService;
import com.favorifoto.queue.service.LoginThrottle;
import com.favorifoto.queue.service.ManagerService;
import com.favorifoto.queue.service.StaffService;
import com.favorifoto.queue.service.StateService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Manager")
public class ManagerController {
    private final ManagerService managers;
    private final StaffService staff;
    private final StateService state;
    private final GuestService guests;
    private final Auth auth;
    private final LoginThrottle throttle;

    public ManagerController(ManagerService managers, StaffService staff, StateService state, GuestService guests,
                             Auth auth, LoginThrottle throttle) {
        this.managers = managers;
        this.staff = staff;
        this.state = state;
        this.guests = guests;
        this.auth = auth;
        this.throttle = throttle;
    }

    private ResponseEntity<Map<String, Object>> withSession(String token, HttpServletRequest req) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, Cookies.session(req, ManagerService.COOKIE, token, managers.ttl()))
                .body(Map.of("ok", true, "role", "manager"));
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }

    @Operation(summary = "Is a manager password set, and am I signed in?")
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.ManagerStatus.class)))})
    @GetMapping("/api/manager/status")
    public Map<String, Object> status(HttpServletRequest req) {
        return Map.of("configured", managers.configured(),
                "authenticated", managers.isAuthenticated(Cookies.get(req, ManagerService.COOKIE)));
    }

    @Operation(summary = "First-time setup: set the manager password (only works once)")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.PasswordRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.ManagerSession.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/manager/setup")
    public ResponseEntity<Map<String, Object>> setup(@RequestBody JsonNode body, HttpServletRequest req) {
        return withSession(managers.setup(text(body, "password")), req);
    }

    @Operation(summary = "Sign in as manager; sets the favori_manager cookie")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.PasswordRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.ManagerSession.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "429", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/manager/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody JsonNode body, HttpServletRequest req) {
        String token = throttle.guard("manager:" + req.getRemoteAddr(), () -> managers.login(text(body, "password")));
        return withSession(token, req);
    }

    @Operation(summary = "Sign out the manager")
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class)))})
    @PostMapping("/api/manager/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest req) {
        managers.logout(Cookies.get(req, ManagerService.COOKIE));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, Cookies.clear(ManagerService.COOKIE))
                .body(Map.of("ok", true));
    }

    @Operation(summary = "Replace the rooms/options layout, keeping bookings of options that carry a sourceIndex", security = @SecurityRequirement(name = "managerCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.RoomsRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomsResponse.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/manager/rooms")
    public Map<String, Object> rooms(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireManager(req);
        JsonNode options = state.saveRooms(body);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("options", options);
        out.put("revision", state.revision());
        return out;
    }

    @Operation(summary = "Stored customers, attendance log and who is clocked in", security = @SecurityRequirement(name = "managerCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.StorageResponse.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @GetMapping("/api/manager/storage")
    public Map<String, Object> storage(HttpServletRequest req) {
        auth.requireManager(req);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customers", guests.customers());
        out.put("attendance", state.attendanceLog());
        out.put("checkedIn", state.checkedIn());
        return out;
    }

    // ---- staff accounts -------------------------------------------------------------------------

    @Operation(summary = "List staff accounts", security = @SecurityRequirement(name = "managerCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.StaffList.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @GetMapping("/api/manager/staff")
    public Map<String, Object> listStaff(HttpServletRequest req) {
        auth.requireManager(req);
        return Map.of("staff", staff.list());
    }

    @Operation(summary = "Create a staff account", security = @SecurityRequirement(name = "managerCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.StaffAccountRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.StaffAccount.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/manager/staff")
    public ResponseEntity<Map<String, Object>> createStaff(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireManager(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(staff.create(text(body, "name"), text(body, "password")));
    }

    @Operation(summary = "Reset a staff password (signs that person out everywhere)", security = @SecurityRequirement(name = "managerCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.PasswordRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/manager/staff/{id}/password")
    public Map<String, Object> resetStaffPassword(@PathVariable long id, @RequestBody JsonNode body,
                                                  HttpServletRequest req) {
        auth.requireManager(req);
        staff.resetPassword(id, text(body, "password"));
        return Map.of("ok", true);
    }

    @Operation(summary = "Delete a staff account and its sessions", security = @SecurityRequirement(name = "managerCookie"))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @DeleteMapping("/api/manager/staff/{id}")
    public Map<String, Object> deleteStaff(@PathVariable long id, HttpServletRequest req) {
        auth.requireManager(req);
        staff.delete(id);
        return Map.of("ok", true);
    }
}
