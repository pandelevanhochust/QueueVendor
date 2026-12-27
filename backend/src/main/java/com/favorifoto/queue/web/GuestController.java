package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.QrLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Guest QR")
public class GuestController {
    private final QrLinkService qrLinks;

    public GuestController(QrLinkService qrLinks) {
        this.qrLinks = qrLinks;
    }

    @Operation(summary = "Public Guest live queue view resolved strictly from qr_link; anonymized and Studio-scoped; 410 Gone after 3-hour expiry")
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.GuestQrLiveView.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "410", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/guest/{token}")
    public Map<String, Object> view(@PathVariable String token) {
        return qrLinks.getGuestView(token);
    }

    @Operation(summary = "Guest submits waiting survey profile, rating, or clearable feedback (action = profile | rating | feedback); 410 Gone after expiry")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.GuestActionRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "410", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/guest/{token}/{action}")
    public Map<String, Object> update(@PathVariable String token, @PathVariable String action,
                                      @RequestBody JsonNode body) {
        return qrLinks.updateGuestSubmission(token, action, body);
    }
}
