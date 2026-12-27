package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import com.favorifoto.queue.service.TaskService;
import com.favorifoto.queue.service.TaskService.ChecklistItem;
import com.favorifoto.queue.service.TaskService.CreateTaskInput;
import com.favorifoto.queue.service.TaskService.UpdateTaskInput;
import com.favorifoto.queue.service.TaskTagService;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Shifts & Tasks")
public class TaskController {
    private final TaskService tasks;
    private final TaskTagService tags;
    private final Auth auth;

    public TaskController(TaskService tasks, TaskTagService tags, Auth auth) {
        this.tasks = tasks;
        this.tags = tags;
        this.auth = auth;
    }

    // ---- Studio Tasks (/api/task) --------------------------------------------------------------------

    @Operation(
            summary = "Get today's Studio Tasks, colored Task Tags, caller-targeted due reminders, and Task completion history",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.TaskBoardView.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @GetMapping("/api/task")
    public Map<String, Object> board(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return tasks.getBoard(caller);
    }

    @Operation(
            summary = "Create and assign a Studio Task (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(schema = @Schema(implementation = ApiModels.CreateTaskRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = ApiModels.TaskBoardView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "401", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PostMapping("/api/task")
    public ResponseEntity<Map<String, Object>> create(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        String title = text(body, "title");
        Long tagId = nullableLong(body, "tagId");
        Long assignedAccountId = nullableLong(body, "assignedAccountId");
        String dueTime = text(body, "dueTime");
        boolean reminderEnabled = body != null && body.has("reminderEnabled") && body.get("reminderEnabled").asBoolean(false);
        Integer interval = nullableInt(body, "reminderIntervalMinutes");

        List<String> checklist = new ArrayList<>();
        if (body != null && body.has("checklist") && body.get("checklist").isArray()) {
            for (JsonNode n : body.get("checklist")) {
                if (n.isTextual()) {
                    checklist.add(n.asText());
                } else if (n.isObject() && n.has("label") && !n.get("label").isNull()) {
                    checklist.add(n.get("label").asText());
                }
            }
        }

        Map<String, Object> result = tasks.createTask(
                caller,
                new CreateTaskInput(title, tagId, assignedAccountId, dueTime, reminderEnabled, interval, checklist));
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @Operation(
            summary = "Update a Studio Task's title, tag, assignee, deadline, reminder toggle/interval, or checklist (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(schema = @Schema(implementation = ApiModels.UpdateTaskRequest.class)))
    @ApiResponses({
            @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApiModels.TaskBoardView.class))),
            @ApiResponse(responseCode = "400", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "403", content = @Content(schema = @Schema(implementation = ApiModels.Error.class))),
            @ApiResponse(responseCode = "404", content = @Content(schema = @Schema(implementation = ApiModels.Error.class)))
    })
    @PatchMapping("/api/task/{id}")
    public Map<String, Object> update(
            @PathVariable("id") long id,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        String title = text(body, "title");
        boolean hasTagId = body != null && body.has("tagId");
        Long tagId = hasTagId ? nullableLong(body, "tagId") : null;
        boolean hasAssignedAccountId = body != null && body.has("assignedAccountId");
        Long assignedAccountId = hasAssignedAccountId ? nullableLong(body, "assignedAccountId") : null;
        boolean hasDueTime = body != null && body.has("dueTime");
        String dueTime = hasDueTime ? text(body, "dueTime") : null;
        Boolean reminderEnabled = body != null && body.has("reminderEnabled") && body.get("reminderEnabled").isBoolean()
                ? body.get("reminderEnabled").asBoolean()
                : null;
        boolean hasInterval = body != null && body.has("reminderIntervalMinutes");
        Integer interval = hasInterval ? nullableInt(body, "reminderIntervalMinutes") : null;

        List<ChecklistItem> checklist = null;
        if (body != null && body.has("checklist") && body.get("checklist").isArray()) {
            checklist = new ArrayList<>();
            for (JsonNode n : body.get("checklist")) {
                if (n.isTextual()) {
                    checklist.add(new ChecklistItem(null, n.asText(), false));
                } else if (n.isObject()) {
                    String itemId = n.has("id") && !n.get("id").isNull() ? n.get("id").asText() : null;
                    String label = n.has("label") && !n.get("label").isNull() ? n.get("label").asText() : null;
                    boolean checked = n.has("checked") && n.get("checked").asBoolean(false);
                    checklist.add(new ChecklistItem(itemId, label, checked));
                }
            }
        }

        return tasks.updateTask(
                caller,
                id,
                new UpdateTaskInput(
                        title,
                        hasTagId,
                        tagId,
                        hasAssignedAccountId,
                        assignedAccountId,
                        hasDueTime,
                        dueTime,
                        reminderEnabled,
                        hasInterval,
                        interval,
                        checklist));
    }

    @Operation(
            summary = "Delete a Studio Task (Owner Admin / Co-Admin only; preserves completion history)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @DeleteMapping("/api/task/{id}")
    public Map<String, Object> delete(@PathVariable("id") long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return tasks.deleteTask(caller, id);
    }

    @Operation(
            summary = "Add a checklist item to a Studio Task (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/task/{id}/items")
    public Map<String, Object> addItem(
            @PathVariable("id") long id,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return tasks.addChecklistItem(caller, id, text(body, "label"));
    }

    @Operation(
            summary = "Remove a checklist item from a Studio Task (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @DeleteMapping("/api/task/{id}/items/{itemId}")
    public Map<String, Object> removeItem(
            @PathVariable("id") long id,
            @PathVariable("itemId") String itemId,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return tasks.removeChecklistItem(caller, id, itemId);
    }

    @Operation(
            summary = "Toggle a single checklist item like a todo list (assigned Staff, any Staff if unassigned, or Admin)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PatchMapping("/api/task/{id}/items/{itemId}")
    public Map<String, Object> toggleItem(
            @PathVariable("id") long id,
            @PathVariable("itemId") String itemId,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        Boolean checked = body != null && body.has("checked") && body.get("checked").isBoolean()
                ? body.get("checked").asBoolean()
                : null;
        return tasks.toggleChecklistItem(caller, id, itemId, checked);
    }

    @Operation(
            summary = "Mark a Studio Task Done (logs history; if reminder ON, resets checklist & schedules next cycle; if OFF, marks Done for the day)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/task/{id}/complete")
    public Map<String, Object> complete(@PathVariable("id") long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return tasks.completeTask(caller, id);
    }

    @Operation(
            summary = "Snooze a currently due repeating Studio Task for 20 minutes",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/task/{id}/snooze")
    public Map<String, Object> snooze(@PathVariable("id") long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return tasks.snoozeTask(caller, id);
    }

    @Operation(
            summary = "Reopen a completed Studio Task back to OPEN (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/task/{id}/reopen")
    public Map<String, Object> reopen(@PathVariable("id") long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return tasks.reopenTask(caller, id);
    }

    // ---- Studio Task Tags (/api/task/tags) -----------------------------------------------------------

    @Operation(
            summary = "List colored Task Tags for the caller's Studio",
            security = @SecurityRequirement(name = "sessionCookie"))
    @GetMapping("/api/task/tags")
    public Map<String, Object> listTags(HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAuthenticated(req);
        return tags.list(caller);
    }

    @Operation(
            summary = "Create a colored Task Tag for the caller's Studio (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PostMapping("/api/task/tags")
    public ResponseEntity<Map<String, Object>> createTag(
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tags.create(caller, text(body, "name"), text(body, "color")));
    }

    @Operation(
            summary = "Update a Task Tag's name or color (Owner Admin / Co-Admin only)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @PatchMapping("/api/task/tags/{id}")
    public Map<String, Object> updateTag(
            @PathVariable("id") long id,
            @RequestBody(required = false) JsonNode body,
            HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return tags.update(caller, id, text(body, "name"), text(body, "color"));
    }

    @Operation(
            summary = "Delete a Task Tag (Owner Admin / Co-Admin only; including the default Cleaning tag)",
            security = @SecurityRequirement(name = "sessionCookie"))
    @DeleteMapping("/api/task/tags/{id}")
    public Map<String, Object> deleteTag(@PathVariable("id") long id, HttpServletRequest req) {
        AuthPrincipal caller = auth.requireAdmin(req);
        return tags.delete(caller, id);
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.has(field) && !body.get(field).isNull()
                ? body.get(field).asText()
                : null;
    }

    private static Long nullableLong(JsonNode body, String field) {
        if (body == null || !body.has(field) || body.get(field).isNull()) return null;
        return body.get(field).canConvertToLong() ? body.get(field).asLong() : null;
    }

    private static Integer nullableInt(JsonNode body, String field) {
        if (body == null || !body.has(field) || body.get(field).isNull()) return null;
        return body.get(field).canConvertToInt() ? body.get(field).asInt() : null;
    }
}
