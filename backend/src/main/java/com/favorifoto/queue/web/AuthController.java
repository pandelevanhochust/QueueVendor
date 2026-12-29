package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.AuthService.AuthResult;
import com.favorifoto.queue.service.LoginThrottle;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Auth")
public class AuthController {
    private final AuthService authService;
    private final Auth auth;
    private final LoginThrottle throttle;

    public AuthController(AuthService authService, Auth auth, LoginThrottle throttle) {
        this.authService = authService;
        this.auth = auth;
        this.throttle = throttle;
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }

    private ResponseEntity<Map<String, Object>> withCookie(HttpStatus status, AuthResult result, HttpServletRequest req) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, Cookies.session(req, AuthService.COOKIE, result.token(), authService.ttl()))
                .body(AuthService.sessionPayload(result.principal()));
    }

    @Operation(summary = "Register a new Studio and its founding Owner Admin; sets the unified HttpOnly favori_session cookie")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.SignUpRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.AuthSessionResponse.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/auth/signup")
    public ResponseEntity<Map<String, Object>> signUp(@RequestBody JsonNode body, HttpServletRequest req) {
        String studioName = text(body, "studioName");
        String ownerName = text(body, "ownerName");
        if (ownerName == null) ownerName = text(body, "displayName");
        String email = text(body, "email");
        if (email == null) email = text(body, "loginId");
        String password = text(body, "password");
        String role = text(body, "role");
        AuthResult result = authService.signUp(studioName, ownerName, email, password, role);
        return withCookie(HttpStatus.CREATED, result, req);
    }

    @Operation(summary = "Unified login for Owner Admin, Co-Admin, and Staff; sets the HttpOnly favori_session cookie")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.LoginRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.AuthSessionResponse.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "429", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/auth/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody JsonNode body, HttpServletRequest req) {
        String loginId = text(body, "loginId");
        if (loginId == null) loginId = text(body, "email");
        if (loginId == null) loginId = text(body, "username");
        String password = text(body, "password");
        String throttleKey = AuthService.normalizeLoginId(loginId) + "|" + ClientIp.resolve(req);
        final String resolvedLoginId = loginId;
        AuthResult result = throttle.guard(throttleKey, () -> authService.login(resolvedLoginId, password));
        return withCookie(HttpStatus.OK, result, req);
    }

    @Operation(summary = "Return the currently signed-in account and Studio (never fails; reports authenticated=false when signed out)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.AuthSessionResponse.class)))
    })
    @GetMapping("/api/auth/me")
    public Map<String, Object> me(HttpServletRequest req) {
        return AuthService.sessionPayload(auth.resolve(req).orElse(null));
    }

    @Operation(summary = "Sign out and revoke the current session")
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class)))
    })
    @PostMapping("/api/auth/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest req) {
        authService.logout(Cookies.get(req, AuthService.COOKIE));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, Cookies.clear(AuthService.COOKIE))
                .body(Map.of("ok", true));
    }

    @Operation(summary = "Change the signed-in account's own password and revoke other sessions", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.ChangePasswordRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/auth/password")
    public ResponseEntity<Map<String, Object>> changePassword(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAnyAuthenticated(req);
        String freshToken = authService.changeOwnPassword(caller, text(body, "currentPassword"), text(body, "newPassword"));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, Cookies.session(req, AuthService.COOKIE, freshToken, authService.ttl()))
                .body(Map.of("ok", true));
    }

    @Operation(summary = "Delete the current Studio and all associated accounts/sessions (Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @DeleteMapping("/api/studio")
    public ResponseEntity<Map<String, Object>> deleteStudio(HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        authService.deleteStudio(owner);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, Cookies.clear(AuthService.COOKIE))
                .body(Map.of("ok", true));
    }
}
