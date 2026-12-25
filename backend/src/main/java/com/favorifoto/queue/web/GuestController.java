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
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Guest")
public class GuestController {
    private final GuestService guests;
    private final Auth auth;
    private final String publicUrl;

    public GuestController(GuestService guests, Auth auth, @Value("${app.public-url:}") String publicUrl) {
        this.guests = guests;
        this.auth = auth;
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim();
    }

    @Operation(summary = "Create the QR link token for a booked guest (staff only)", security = @SecurityRequirement(name = "staffCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.GuestLinkRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.GuestLinkResponse.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/guest-link")
    public ResponseEntity<Map<String, Object>> createLink(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireStaff(req);
        String token = guests.createLink(body);
        String base = publicUrl;
        if (base.isEmpty()) {
            String proto = req.getHeader("X-Forwarded-Proto");
            String scheme = proto == null || proto.isBlank() ? "http" : proto.split(",")[0].trim();
            String host = req.getHeader("Host");
            base = scheme + "://" + (host == null || host.isBlank() ? "localhost:8000" : host);
        }
        base = base.replaceAll("/+$", "");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", token);
        out.put("url", base + "/guest?token=" + token);
        return ResponseEntity.status(HttpStatus.CREATED).body(out);
    }

    @Operation(summary = "The guest's own page data; other guests' names are blanked")
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.GuestView.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @GetMapping("/api/guest/{token}")
    public Map<String, Object> view(@PathVariable String token) {
        return guests.view(token);
    }

    @Operation(summary = "Guest submits a rating, profile or feedback (action = rating | profile | feedback)")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.GuestActionRequest.class)))
    @ApiResponses({@ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))), @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))), @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))})
    @PostMapping("/api/guest/{token}/{action}")
    public Map<String, Object> update(@PathVariable String token, @PathVariable String action,
                                      @RequestBody JsonNode body) {
        guests.update(token, action, body);
        return Map.of("ok", true);
    }
}
