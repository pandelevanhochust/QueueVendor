package com.favorifoto.queue.web;

import com.favorifoto.queue.service.AdminReportService;
import com.favorifoto.queue.service.AdminReportService.CsvExport;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin Daily Reports & UTF-8 CSV Export endpoints (OWNER_ADMIN and CO_ADMIN only, strictly Studio-scoped).
 */
@RestController
@Tag(name = "Guests & Reports")
public class AdminReportController {
    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final AdminReportService reports;
    private final Auth auth;

    public AdminReportController(AdminReportService reports, Auth auth) {
        this.reports = reports;
        this.auth = auth;
    }

    @Operation(
            summary = "Aggregated Studio Daily Report (Bookings, Sessions, Room utilization including archived Rooms, Ratings, Sources, and Staff Shift hours)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.AdminReportResponse.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/admin/reports")
    public Map<String, Object> report(
            @Parameter(description = "Start Operating Day (YYYY-MM-DD, GMT+7)")
            @RequestParam(required = false) String from,
            @Parameter(description = "End Operating Day (YYYY-MM-DD, GMT+7)")
            @RequestParam(required = false) String to,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return reports.buildReport(caller, from, to);
    }

    @Operation(
            summary = "Download Studio Daily Report as UTF-8 CSV with RFC-4180 escaping and formula-injection protection",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(mediaType = "text/csv")),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/admin/reports/export.csv")
    public ResponseEntity<byte[]> exportCsv(
            @Parameter(description = "Start Operating Day (YYYY-MM-DD, GMT+7)")
            @RequestParam(required = false) String from,
            @Parameter(description = "End Operating Day (YYYY-MM-DD, GMT+7)")
            @RequestParam(required = false) String to,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        CsvExport exported = reports.exportCsv(caller, from, to);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(ContentDisposition.attachment().filename(exported.filename()).build());
        return ResponseEntity.ok().headers(headers).body(exported.content());
    }
}
