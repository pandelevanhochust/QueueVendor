package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.OnlineBookingSettingsService;
import com.favorifoto.queue.service.OnlineBookingSettingsService.PackageInput;
import com.favorifoto.queue.service.OnlineBookingSettingsService.SettingsInput;
import com.favorifoto.queue.service.RoomThemeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Admin-only setup of what Guests see through the Booking Link: settings, Packages and Room Themes. */
@RestController
@Tag(name = "Online Booking")
@SecurityRequirement(name = "sessionCookie")
public class OnlineBookingController {
    private final OnlineBookingSettingsService settings;
    private final RoomThemeService themes;
    private final Auth auth;

    public OnlineBookingController(OnlineBookingSettingsService settings, RoomThemeService themes, Auth auth) {
        this.settings = settings;
        this.themes = themes;
        this.auth = auth;
    }

    @Operation(summary = "Read the Booking Link code, payment settings and Packages")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.OnlineBookingSettingsView.class)))
    @GetMapping("/api/online-booking")
    public Map<String, Object> get(HttpServletRequest req) {
        return settings.getSettings(auth.requireAdmin(req).studioId());
    }

    @Operation(summary = "Turn online booking or payment on/off and set the receiving bank account")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.OnlineBookingSettingsRequest.class)))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.OnlineBookingSettingsView.class)))
    @PatchMapping("/api/online-booking")
    public Map<String, Object> update(@RequestBody JsonNode body, HttpServletRequest req) {
        return settings.updateSettings(auth.requireAdmin(req).studioId(), new SettingsInput(
                bool(body, "onlineBookingEnabled"),
                bool(body, "paymentEnabled"),
                text(body, "bankBin"),
                text(body, "bankAccountNumber"),
                text(body, "bankAccountName")));
    }

    @Operation(summary = "Replace the Booking Link; the old link stops working immediately")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.OnlineBookingSettingsView.class)))
    @PostMapping("/api/online-booking/link")
    public Map<String, Object> regenerate(HttpServletRequest req) {
        return settings.regenerateCode(auth.requireAdmin(req).studioId());
    }

    @Operation(summary = "Create a Package")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.PackageRequest.class)))
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.PackageView.class)))
    @PostMapping("/api/online-booking/packages")
    public ResponseEntity<Map<String, Object>> createPackage(@RequestBody JsonNode body, HttpServletRequest req) {
        long studioId = auth.requireAdmin(req).studioId();
        return ResponseEntity.status(HttpStatus.CREATED).body(settings.createPackage(studioId, packageInput(body)));
    }

    @Operation(summary = "Update a Package; existing Bookings keep the name and price they were made with")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.PackageRequest.class)))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.PackageView.class)))
    @PatchMapping("/api/online-booking/packages/{id}")
    public Map<String, Object> updatePackage(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        return settings.updatePackage(auth.requireAdmin(req).studioId(), id, packageInput(body));
    }

    @Operation(summary = "Delete a Package")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class)))
    @DeleteMapping("/api/online-booking/packages/{id}")
    public Map<String, Object> deletePackage(@PathVariable long id, HttpServletRequest req) {
        settings.deletePackage(auth.requireAdmin(req).studioId(), id);
        return Map.of("ok", true);
    }

    @Operation(summary = "Add a Theme to a Room")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.ThemeRequest.class)))
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.RoomThemeView.class)))
    @PostMapping("/api/rooms/{roomId}/themes")
    public ResponseEntity<Map<String, Object>> createTheme(
            @PathVariable long roomId, @RequestBody JsonNode body, HttpServletRequest req) {
        long studioId = auth.requireAdmin(req).studioId();
        return ResponseEntity.status(HttpStatus.CREATED).body(themes.create(studioId, roomId, text(body, "name")));
    }

    @Operation(summary = "Rename a Theme")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.ThemeRequest.class)))
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomThemeView.class)))
    @PatchMapping("/api/themes/{id}")
    public Map<String, Object> renameTheme(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        return themes.rename(auth.requireAdmin(req).studioId(), id, text(body, "name"));
    }

    @Operation(summary = "Delete a Theme and its preview image; past Sessions keep the Theme name")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class)))
    @DeleteMapping("/api/themes/{id}")
    public Map<String, Object> deleteTheme(@PathVariable long id, HttpServletRequest req) {
        themes.delete(auth.requireAdmin(req).studioId(), id);
        return Map.of("ok", true);
    }

    @Operation(summary = "Upload or replace a Theme's preview image (JPEG, PNG or WebP, up to 5 MB)")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomThemeView.class)))
    @PutMapping(value = "/api/themes/{id}/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadPreview(
            @PathVariable long id, @RequestPart("file") MultipartFile file, HttpServletRequest req) throws IOException {
        return themes.setPreviewImage(auth.requireAdmin(req).studioId(), id, file.getBytes());
    }

    private static PackageInput packageInput(JsonNode body) {
        return new PackageInput(
                text(body, "name"),
                text(body, "description"),
                body.path("shootCount").canConvertToInt() ? body.get("shootCount").asInt() : null,
                body.path("priceVnd").canConvertToLong() ? body.get("priceVnd").asLong() : null,
                bool(body, "active"));
    }

    private static String text(JsonNode body, String field) {
        return body.path(field).isTextual() ? body.get(field).asText() : null;
    }

    private static Boolean bool(JsonNode body, String field) {
        return body.path(field).isBoolean() ? body.get(field).asBoolean() : null;
    }
}
