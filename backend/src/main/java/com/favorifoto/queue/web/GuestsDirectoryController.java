package com.favorifoto.queue.web;

import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.GuestsDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated Guests & Feedback directory endpoint scoped strictly to the caller's Studio.
 */
@RestController
@Tag(name = "Guests & Reports")
public class GuestsDirectoryController {
    private final GuestsDirectoryService guestsDirectory;
    private final Auth auth;

    public GuestsDirectoryController(GuestsDirectoryService guestsDirectory, Auth auth) {
        this.guestsDirectory = guestsDirectory;
        this.auth = auth;
    }

    @Operation(
            summary = "List unified per-Booking Guests & Feedback records. STAFF is limited to today's GMT+7 Operating Day; Admins may query any [from, to] range.",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.GuestsDirectoryResponse.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/guests")
    public Map<String, Object> list(
            @Parameter(description = "Start Operating Day (YYYY-MM-DD, GMT+7)")
            @RequestParam(required = false) String from,
            @Parameter(description = "End Operating Day (YYYY-MM-DD, GMT+7)")
            @RequestParam(required = false) String to,
            @Parameter(description = "Search query across Guest name, ticket #, staff note, Room name, or feedback")
            @RequestParam(required = false) String q,
            @Parameter(description = "Filter by rating: happy | neutral | sad | unrated")
            @RequestParam(required = false) String rating,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return guestsDirectory.listGuests(caller, from, to, q, rating);
    }
}
