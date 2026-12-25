package com.favorifoto.queue.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/**
 * Documentation-only request/response shapes for Swagger. The controllers exchange raw JSON, so these records
 * exist purely to describe it; they are not used at runtime.
 */
final class ApiModels {
    private ApiModels() {}

    @Schema(description = "Structured error body returned with every 4xx/5xx status")
    record Error(
            @Schema(example = "UNAUTHORIZED") String code,
            @Schema(description = "Optional interpolation parameters for localized messages", example = "{}") Map<String, Object> params,
            @Schema(example = "Cần đăng nhập nhân viên") String message) {}

    @Schema(description = "Simple acknowledgement")
    record Ok(@Schema(example = "true") boolean ok) {}

    // ---- board ------------------------------------------------------------------------------------------

    @Schema(description = "One 10-minute round for one guest")
    record Round(
            @Schema(description = "Ticket number, unique per day/board", example = "21") int number,
            @Schema(example = "Lan") String name,
            @Schema(description = "waiting → on air → done; 'remind' = the 10 minutes ran out, check on the guest",
                    allowableValues = {"waiting", "on air", "remind", "done"}, example = "waiting") String status,
            @Schema(description = "Epoch millis when the round started (server clock); only for 'on air'/'remind'/'done'", example = "1766000000000") Long startedAt) {}

    @Schema(description = "One option (A, B, …) of a room with its rounds keyed by start time")
    record BoardOption(
            @Schema(example = "Phòng vườn") String room,
            @Schema(example = "A") String label,
            @Schema(description = "Start time (HH:mm, 10:00–12:00 every 5 min) → round", example = "{\"10:30\": {\"number\": 21, \"name\": \"Lan\", \"status\": \"waiting\"}}")
            Map<String, Round> slots) {}

    @Schema(description = "The whole board plus its revision")
    record BoardState(
            List<BoardOption> options,
            @Schema(description = "Next ticket number to hand out", example = "22") int nextGuest,
            @Schema(description = "Names of staff currently clocked in", example = "[\"Mia Lê\"]") List<String> checkedIn,
            @Schema(description = "Legacy per-device field kept for the old index.html; may be null") Object activeGuest,
            @Schema(description = "Increases on every change; use it with GET /api/state?since=", example = "42") long revision) {}

    @Schema(description = "Poll answer when nothing changed")
    record Unchanged(@Schema(example = "true") boolean unchanged, @Schema(example = "42") long revision) {}

    @Schema(description = "Result of an atomic board action")
    record BoardResult(@Schema(example = "true") boolean ok, BoardState state) {}

    record SaveBoardRequest(
            List<BoardOption> options,
            @Schema(example = "22") Integer nextGuest,
            List<String> checkedIn,
            @Schema(description = "If sent and no longer the current revision, the save is refused with 409", example = "42") Long baseRevision) {}

    record SaveBoardResponse(@Schema(example = "true") boolean ok, @Schema(example = "43") long revision) {}

    record BookingRequest(
            @Schema(example = "Phòng vườn") String room,
            @Schema(example = "A") String label,
            @Schema(description = "First round's start time", example = "10:40") String time,
            @Schema(description = "Consecutive rounds, 10 minutes apart (1–12)", example = "2") int rounds,
            @Schema(description = "Optional; defaults to 'Khách'", example = "Lan") String name) {}

    record BookingResponse(
            boolean ok,
            @Schema(description = "First ticket number assigned", example = "21") int number,
            @Schema(description = "How many rounds were created", example = "2") int count,
            BoardState state) {}

    record MoveRequest(
            @Schema(example = "11:10") String time,
            @Schema(description = "Manager only: allow the new time to overlap another option of the same room", example = "false") Boolean override) {}

    record AttendanceRequest(
            @Schema(description = "Ignored for staff (their account name is used); required for managers", example = "Mia Lê") String name,
            @Schema(allowableValues = {"in", "out"}, example = "in") String action,
            @Schema(description = "Client-formatted local time, stored for display", example = "15/12/2026, 08:30:00") String at) {}

    record AttendanceResponse(boolean ok, BoardState state) {}

    // ---- staff / manager auth --------------------------------------------------------------------------

    record StaffStatus(@Schema(example = "true") boolean authenticated, @Schema(example = "Mia Lê", nullable = true) String name) {}

    record StaffLoginRequest(@Schema(description = "Case-insensitive", example = "Mia Lê") String name,
                             @Schema(example = "secret1") String password) {}

    record StaffLoginResponse(boolean ok, @Schema(example = "Mia Lê") String name) {}

    record ManagerStatus(@Schema(description = "A manager password has been set", example = "true") boolean configured,
                         @Schema(example = "false") boolean authenticated) {}

    record PasswordRequest(@Schema(description = "At least 8 characters for the manager; at least 6 for staff", example = "password123") String password) {}

    record ManagerSession(boolean ok, @Schema(example = "manager") String role) {}

    record RoomItem(@Schema(example = "Phòng vườn") String room,
                    @Schema(example = "A") String label,
                    @Schema(description = "Index of this option in the current board to keep its bookings; null = new option", example = "2", nullable = true) Integer sourceIndex) {}

    record RoomsRequest(List<RoomItem> options) {}

    record RoomsResponse(boolean ok, List<BoardOption> options, long revision) {}

    record Customer(String token, int number, String name, Boolean firstVisit, String source, String social,
                    @Schema(allowableValues = {"sad", "neutral", "happy"}, nullable = true) String rating,
                    String feedback, boolean feedbackSubmitted) {}

    record AttendanceRow(String name, @Schema(allowableValues = {"in", "out"}) String action, String at) {}

    record StorageResponse(List<Customer> customers,
                           @Schema(description = "Oldest first, last 1000") List<AttendanceRow> attendance,
                           List<String> checkedIn) {}

    record StaffAccountRequest(@Schema(example = "Mia Lê") String name,
                               @Schema(description = "At least 6 characters", example = "secret1") String password) {}

    record StaffAccount(@Schema(example = "1") long id, @Schema(example = "Mia Lê") String name) {}

    record StaffList(List<StaffAccount> staff) {}

    // ---- guests ---------------------------------------------------------------------------------------

    record GuestLinkRequest(@Schema(example = "21") int number, @Schema(example = "Lan") String name,
                            @Schema(example = "Phòng vườn") String room, @Schema(example = "A") String label,
                            @Schema(example = "10:40") String time) {}

    record GuestLinkResponse(@Schema(description = "Secret credential of the guest page") String token,
                             @Schema(description = "Backend-built URL (the Next.js app builds its own from the token)", example = "http://localhost:8000/guest?token=abc") String url) {}

    record GuestProfile(String name, Boolean firstVisit,
                        @Schema(example = "Mạng xã hội") String source, @Schema(example = "TikTok") String social) {}

    record GuestInfo(int number, String name, String room, String label, String time,
                     GuestProfile profile,
                     @Schema(allowableValues = {"sad", "neutral", "happy"}) String rating,
                     String feedback, Boolean feedbackSubmitted) {}

    record GuestView(GuestInfo guest,
                     @Schema(description = "The board with other guests' names blanked out, so the page can compute waits") List<BoardOption> options) {}

    @Schema(description = "Body depends on {action}: rating → {rating}; profile → {profile}; feedback → {feedback}")
    record GuestActionRequest(
            @Schema(description = "action=rating", allowableValues = {"sad", "neutral", "happy"}) String rating,
            @Schema(description = "action=profile") GuestProfile profile,
            @Schema(description = "action=feedback, max 1000 characters", example = "Phòng hơi nóng") String feedback) {}
}
