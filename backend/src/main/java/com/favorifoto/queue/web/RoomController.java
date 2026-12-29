package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.RoomService;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Rooms")
public class RoomController {
    private final RoomService rooms;
    private final Auth auth;

    public RoomController(RoomService rooms, Auth auth) {
        this.rooms = rooms;
        this.auth = auth;
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.has(field) && !body.get(field).isNull()
                ? body.get(field).asText()
                : null;
    }

    private static Integer intVal(JsonNode body, String field) {
        return body != null && body.has(field) && body.get(field).canConvertToInt()
                ? body.get(field).asInt()
                : null;
    }

    private static Boolean boolVal(JsonNode body, String field) {
        return body != null && body.path(field).isBoolean() ? body.get(field).asBoolean() : null;
    }

    @Operation(summary = "List flat Rooms belonging to the caller's Studio", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomList.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/rooms")
    public Map<String, Object> list(@RequestParam(name = "activeOnly", defaultValue = "false") boolean activeOnly,
                                    HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return Map.of("rooms", rooms.list(caller.studioId(), activeOnly));
    }

    @Operation(summary = "Create a flat Room in the caller's Studio (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.CreateRoomRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.RoomView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/rooms")
    public ResponseEntity<Map<String, Object>> create(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        Map<String, Object> created = rooms.create(
                caller.studioId(),
                text(body, "name"),
                text(body, "description"),
                text(body, "backdropTheme"),
                boolVal(body, "fixedDuration"),
                intVal(body, "defaultDurationMinutes"),
                intVal(body, "displayOrder"),
                intVal(body, "changeoverMinutes"),
                intVal(body, "maxFixedPerHour"));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @Operation(summary = "Update a Room's name, description, backdrop/theme, default duration, or display order (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.UpdateRoomRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PatchMapping("/api/rooms/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return rooms.update(
                caller.studioId(),
                id,
                text(body, "name"),
                text(body, "description"),
                text(body, "backdropTheme"),
                boolVal(body, "fixedDuration"),
                intVal(body, "defaultDurationMinutes"),
                intVal(body, "displayOrder"),
                intVal(body, "changeoverMinutes"),
                intVal(body, "maxFixedPerHour"));
    }

    @Operation(summary = "Reorder Rooms in the caller's Studio (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = ApiModels.ReorderRoomsRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomList.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/rooms/reorder")
    public Map<String, Object> reorder(@RequestBody JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        List<Long> ids = new ArrayList<>();
        if (body != null && body.path("roomIds").isArray()) {
            for (JsonNode n : body.get("roomIds")) {
                if (n.canConvertToLong()) ids.add(n.asLong());
            }
        }
        return Map.of("rooms", rooms.reorder(caller.studioId(), ids));
    }

    @Operation(summary = "Archive a Room (sets active=false; blocked with 409 if active today Sessions exist) (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/rooms/{id}/archive")
    public Map<String, Object> archive(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return rooms.archive(caller.studioId(), id);
    }

    @Operation(summary = "Restore an archived Room (sets active=true) (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.RoomView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/rooms/{id}/restore")
    public Map<String, Object> restore(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return rooms.restore(caller.studioId(), id);
    }

    @Operation(summary = "Permanently delete a Room (only allowed when zero historical Sessions exist) (Admin only)", security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.Ok.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "409", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @DeleteMapping("/api/rooms/{id}")
    public Map<String, Object> delete(@PathVariable long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        rooms.delete(caller.studioId(), id);
        return Map.of("ok", true);
    }
}
