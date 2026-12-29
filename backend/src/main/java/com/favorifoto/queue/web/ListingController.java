package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.ListingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Owner Admin Studio Listing editor endpoints (strictly OWNER_ADMIN only). */
@RestController
@Tag(name = "Studio Listing")
public class ListingController {
    private final ListingService listingService;
    private final Auth auth;

    public ListingController(ListingService listingService, Auth auth) {
        this.listingService = listingService;
        this.auth = auth;
    }

    @Operation(summary = "Read or initialize this Studio's marketplace Listing (Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @GetMapping("/api/listing")
    public Map<String, Object> getListing(HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        return listingService.getOwnerListing(owner.studioId());
    }

    @Operation(summary = "Update Listing profile fields (Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @PutMapping("/api/listing")
    public Map<String, Object> updateListing(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        return listingService.updateOwnerListing(
                owner.studioId(),
                text(body, "tagline"),
                text(body, "address"),
                text(body, "district"),
                text(body, "city"),
                text(body, "description"));
    }

    @Operation(summary = "Submit Listing for Platform Admin approval (Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/listing/submit")
    public Map<String, Object> submitListing(HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        return listingService.submitListing(owner.studioId());
    }

    @Operation(summary = "Toggle visibility of an APPROVED Listing (Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @PatchMapping("/api/listing/visibility")
    public Map<String, Object> setVisibility(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        if (body == null || !body.has("visible") || !body.get("visible").isBoolean()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY", "Thiếu trạng thái hiển thị");
        }
        return listingService.setVisibility(owner.studioId(), body.get("visible").asBoolean());
    }

    @Operation(summary = "Upload cover or gallery photo (max 5 MB, JPEG/PNG/WebP; Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping(value = "/api/listing/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadImage(
            @RequestParam("slot") String slot,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        try {
            return listingService.uploadImage(owner.studioId(), slot, file.getBytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_UPLOAD_FAILED", "Không đọc được tệp ảnh");
        }
    }

    @Operation(summary = "Remove cover or gallery photo (Owner Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @DeleteMapping("/api/listing/images")
    public Map<String, Object> removeImage(
            @RequestParam("slot") String slot,
            @RequestParam(value = "key", required = false) String key,
            HttpServletRequest req) {
        AuthPrincipal owner = auth.requireOwnerAdmin(req);
        return listingService.removeImage(owner.studioId(), slot, key);
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }
}
