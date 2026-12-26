package com.favorifoto.queue.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/**
 * Documentation-only request/response shapes for Swagger.
 */
final class ApiModels {
    private ApiModels() {}

    @Schema(description = "Structured error body returned with every 4xx/5xx status")
    record Error(
            @Schema(example = "UNAUTHORIZED") String code,
            @Schema(description = "Optional interpolation parameters for localized messages", example = "{}") Map<String, Object> params,
            @Schema(example = "Vui lòng đăng nhập để tiếp tục") String message) {}

    @Schema(description = "Simple acknowledgement")
    record Ok(@Schema(example = "true") boolean ok) {}

    // ---- multi-studio auth & team ----------------------------------------------------------------------

    record SignUpRequest(
            @Schema(example = "Favori Studio Q1") String studioName,
            @Schema(example = "Minh Anh") String ownerName,
            @Schema(example = "owner@favorifoto.vn") String email,
            @Schema(description = "At least 8 characters", example = "password123") String password) {}

    record LoginRequest(
            @Schema(description = "Globally unique email or username (case-insensitive)", example = "owner@favorifoto.vn") String loginId,
            @Schema(example = "password123") String password) {}

    record ChangePasswordRequest(
            @Schema(example = "password123") String currentPassword,
            @Schema(description = "At least 8 characters for Admins, 6 for Staff", example = "newpassword99") String newPassword) {}

    record AccountView(
            @Schema(example = "1") long id,
            @Schema(example = "1") long studioId,
            @Schema(example = "owner@favorifoto.vn") String loginId,
            @Schema(example = "Minh Anh") String displayName,
            @Schema(allowableValues = {"OWNER_ADMIN", "CO_ADMIN", "STAFF"}, example = "OWNER_ADMIN") String role,
            @Schema(example = "true") boolean active,
            @Schema(nullable = true) Long createdById,
            @Schema(nullable = true) String createdAt) {}

    record StudioSummary(
            @Schema(example = "1") long id,
            @Schema(example = "Favori Studio Q1") String name,
            @Schema(example = "09:00") String defaultOpenTime,
            @Schema(example = "21:00") String defaultCloseTime) {}

    record AuthSessionResponse(
            @Schema(example = "true") boolean authenticated,
            @Schema(nullable = true) AccountView account,
            @Schema(nullable = true) StudioSummary studio) {}

    record CreateTeamAccountRequest(
            @Schema(description = "Globally unique email or username", example = "mia.staff") String loginId,
            @Schema(example = "Mia Lê") String displayName,
            @Schema(allowableValues = {"CO_ADMIN", "STAFF"}, example = "STAFF") String role,
            @Schema(description = "At least 8 chars for CO_ADMIN, 6 chars for STAFF", example = "secret123") String password) {}

    record UpdateTeamAccountRequest(
            @Schema(nullable = true, example = "Mia Lê") String displayName,
            @Schema(nullable = true, example = "true") Boolean active) {}

    record ResetPasswordRequest(
            @Schema(description = "At least 8 chars for CO_ADMIN, 6 chars for STAFF", example = "newsecret123") String password) {}

    record TeamAccountList(List<AccountView> accounts) {}

    // ---- studio settings, operating days & flat rooms --------------------------------------------------

    record StudioSettingsView(
            @Schema(example = "1") long id,
            @Schema(example = "Favori Studio Q1") String name,
            @Schema(example = "09:00") String defaultOpenTime,
            @Schema(example = "21:00") String defaultCloseTime,
            @Schema(example = "120") int cleaningIntervalMinutes,
            List<String> cleaningChecklist) {}

    record UpdateStudioSettingsRequest(
            @Schema(nullable = true, example = "Favori Studio Q1") String name,
            @Schema(nullable = true, example = "08:30") String defaultOpenTime,
            @Schema(nullable = true, example = "22:00") String defaultCloseTime,
            @Schema(nullable = true, example = "90") Integer cleaningIntervalMinutes,
            @Schema(nullable = true) List<String> cleaningChecklist) {}

    record OperatingDayView(
            @Schema(example = "1") long id,
            @Schema(example = "1") long studioId,
            @Schema(example = "2026-12-25") String dayDate,
            @Schema(example = "09:00") String openTime,
            @Schema(example = "21:00") String closeTime,
            @Schema(example = "1") int nextTicketNumber,
            @Schema(example = "0") long revision,
            @Schema(example = "2026-12-25T10:00:00Z") String serverNow,
            @Schema(example = "Asia/Ho_Chi_Minh") String timezone) {}

    record RoomView(
            @Schema(example = "1") long id,
            @Schema(example = "1") long studioId,
            @Schema(example = "Garden Room") String name,
            @Schema(example = "Natural light corner") String description,
            @Schema(example = "Botanical Green") String backdropTheme,
            @Schema(example = "15") int defaultDurationMinutes,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") int displayOrder,
            @Schema(nullable = true) String createdAt) {}

    record RoomList(List<RoomView> rooms) {}

    record CreateRoomRequest(
            @Schema(example = "Garden Room") String name,
            @Schema(nullable = true, example = "Natural light corner") String description,
            @Schema(nullable = true, example = "Botanical Green") String backdropTheme,
            @Schema(nullable = true, example = "15") Integer defaultDurationMinutes,
            @Schema(nullable = true, example = "0") Integer displayOrder) {}

    record UpdateRoomRequest(
            @Schema(nullable = true, example = "Sunlit Garden") String name,
            @Schema(nullable = true, example = "Natural light corner") String description,
            @Schema(nullable = true, example = "Olive & Linen") String backdropTheme,
            @Schema(nullable = true, example = "20") Integer defaultDurationMinutes,
            @Schema(nullable = true, example = "1") Integer displayOrder) {}

    record ReorderRoomsRequest(List<Long> roomIds) {}

    // ---- normalized queue board & chained bookings ------------------------------------------------------

    record BookingSegmentRequest(
            @Schema(example = "1") long roomId,
            @Schema(description = "24-hour GMT+7 start time in 5-minute steps", example = "10:00") String scheduledStart,
            @Schema(nullable = true, description = "Optional duration (5-120 min, multiple of 5); defaults to Room defaultDurationMinutes", example = "15") Integer durationMinutes) {}

    record CreateBookingRequest(
            @Schema(nullable = true, example = "Lan") String guestName,
            @Schema(nullable = true, example = "Birthday shoot") String staffNote,
            List<BookingSegmentRequest> segments) {}

    record BookingView(
            @Schema(example = "100") long id,
            @Schema(example = "1") long studioId,
            @Schema(example = "10") long operatingDayId,
            @Schema(example = "1") int ticketNumber,
            @Schema(example = "Lan") String guestName,
            @Schema(example = "Birthday shoot") String staffNote,
            @Schema(nullable = true, example = "5") Long createdById,
            @Schema(nullable = true) String createdAt,
            List<Long> sessionIds,
            @Schema(example = "false") boolean overrunWarning) {}

    record SessionView(
            @Schema(example = "200") long id,
            @Schema(example = "1") long studioId,
            @Schema(example = "10") long operatingDayId,
            @Schema(example = "100") long bookingId,
            @Schema(example = "1") Integer ticketNumber,
            @Schema(example = "Lan") String guestName,
            @Schema(example = "1") long roomId,
            @Schema(example = "Garden Room") String roomName,
            @Schema(example = "1") int sequenceOrder,
            @Schema(example = "10:00") String scheduledStart,
            @Schema(example = "10:15") String scheduledEnd,
            @Schema(example = "15") int durationMinutes,
            @Schema(allowableValues = {"WAITING", "ON_AIR", "REMIND", "DONE", "CANCELED", "NO_SHOW"}, example = "WAITING") String status,
            @Schema(nullable = true) String startedAt,
            @Schema(nullable = true) String finishedAt,
            @Schema(example = "false") boolean overrideUsed,
            @Schema(example = "false") boolean overrunWarning,
            @Schema(nullable = true) String createdAt) {}

    record NextGuestReminderView(
            @Schema(example = "1") long roomId,
            @Schema(example = "Garden Room") String roomName,
            @Schema(example = "200") long lastFinishedSessionId,
            @Schema(example = "2026-12-25T03:12:00Z") String lastFinishedAt,
            @Schema(example = "2") long idleMinutes,
            @Schema(example = "201") long nextSessionId,
            @Schema(example = "101") long nextBookingId,
            @Schema(example = "2") Integer nextTicketNumber,
            @Schema(example = "Huy") String nextGuestName,
            @Schema(example = "10:15") String nextScheduledStart) {}

    record QueueBoardResponse(
            @Schema(example = "false") boolean unchanged,
            @Schema(nullable = true) OperatingDayView operatingDay,
            @Schema(nullable = true) List<RoomView> rooms,
            @Schema(nullable = true) List<BookingView> bookings,
            @Schema(nullable = true) List<SessionView> sessions,
            List<NextGuestReminderView> nextGuestReminders,
            List<Long> overrunBookingIds,
            List<Long> overrunSessionIds,
            @Schema(example = "1") long revision,
            @Schema(example = "2026-12-25T03:00:00Z") String serverNow) {}

    record CreateBookingResponse(
            @Schema(example = "true") boolean ok,
            BookingView booking,
            List<SessionView> sessions,
            QueueBoardResponse board,
            @Schema(example = "1") long revision,
            @Schema(example = "2026-12-25T03:00:00Z") String serverNow) {}

    record MoveSessionRequest(
            @Schema(nullable = true, example = "2") Long roomId,
            @Schema(description = "24-hour GMT+7 start time in 5-minute steps", example = "11:00") String scheduledStart,
            @Schema(nullable = true, description = "OWNER_ADMIN / CO_ADMIN only: bypass Room overlap within Operating Hours", example = "false") Boolean override) {}

    record UpdateBookingRequest(
            @Schema(nullable = true, example = "Lan Nguyen") String guestName,
            @Schema(nullable = true, example = "Bring birthday props") String staffNote) {}

    record UpdateBookingResponse(
            @Schema(example = "true") boolean ok,
            @Schema(example = "true") boolean changed,
            BookingView booking,
            QueueBoardResponse board,
            @Schema(example = "3") long revision,
            @Schema(example = "2026-12-25T03:00:00Z") String serverNow) {}

    record SessionActionResponse(
            @Schema(example = "true") boolean ok,
            @Schema(example = "true") boolean changed,
            SessionView session,
            @Schema(nullable = true) BookingView booking,
            QueueBoardResponse board,
            @Schema(example = "2") long revision,
            @Schema(example = "2026-12-25T03:00:00Z") String serverNow) {}

    // ---- shifts & shared cleaning tasks ----------------------------------------------------------------

    record RecordShiftRequest(
            @Schema(description = "Ignored for STAFF (always self); optional for OWNER_ADMIN / CO_ADMIN", nullable = true, example = "5") Long accountId,
            @Schema(allowableValues = {"IN", "OUT"}, example = "IN") String action) {}

    record ShiftEventView(
            long id,
            long accountId,
            String accountName,
            @Schema(allowableValues = {"IN", "OUT"}) String action,
            Long recordedById,
            String recordedByName,
            String recordedAt,
            String recordedTime) {}

    record OnDutyStaffView(
            long accountId,
            String displayName,
            String role,
            String checkedInAt,
            String checkedInTime,
            Long recordedById,
            String recordedByName) {}

    record ShiftMemberView(
            long accountId,
            String displayName,
            String role,
            boolean active,
            boolean onDuty,
            String checkedInAt,
            String checkedInTime,
            long workedMinutesToday) {}

    record MyShiftStatusView(
            long accountId,
            boolean onDuty,
            String checkedInAt,
            String checkedInTime,
            long workedMinutesToday) {}

    record TodayShiftsView(
            long operatingDayId,
            String dayDate,
            String timezone,
            String serverNow,
            long revision,
            int onDutyCount,
            List<OnDutyStaffView> onDuty,
            List<ShiftMemberView> members,
            List<ShiftEventView> events,
            MyShiftStatusView myStatus) {}

    record CompleteCleaningRequest(
            @Schema(nullable = true, example = "7") Long taskId,
            @Schema(nullable = true) List<String> completedItems) {}

    record ActiveCleaningTaskView(
            long id,
            @Schema(allowableValues = {"DUE", "SNOOZED"}) String status,
            String dueAt,
            String dueTime,
            @Schema(nullable = true) String snoozedUntil,
            @Schema(nullable = true) String snoozedUntilTime,
            List<String> checklist) {}

    record CleaningHistoryItemView(
            long id,
            String status,
            String dueAt,
            String dueTime,
            Long completedById,
            String completedByName,
            String completedAt,
            String completedTime,
            List<String> checklist) {}

    record CleaningStatusView(
            long operatingDayId,
            String dayDate,
            String timezone,
            String serverNow,
            long revision,
            String openTime,
            String closeTime,
            boolean withinOperatingHours,
            int intervalMinutes,
            List<String> checklist,
            @Schema(allowableValues = {"DUE", "SNOOZED", "UPCOMING", "OUTSIDE_HOURS"}) String status,
            boolean isDue,
            @Schema(nullable = true) String nextDueAt,
            @Schema(nullable = true) String nextDueTime,
            @Schema(nullable = true) String snoozedUntil,
            @Schema(nullable = true) String snoozedUntilTime,
            @Schema(nullable = true) ActiveCleaningTaskView activeTask,
            List<CleaningHistoryItemView> history) {}

    // ---- board (legacy transitional) --------------------------------------------------------------------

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
            @Schema(description = "Legacy field; may be null") Object activeGuest,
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
            @Schema(description = "Admin only: allow the new time to overlap another option of the same room", example = "false") Boolean override) {}

    record AttendanceRequest(
            @Schema(description = "Ignored for Staff (their account display name is used); required for Admins", example = "Mia Lê") String name,
            @Schema(allowableValues = {"in", "out"}, example = "in") String action,
            @Schema(description = "Client-formatted local time, stored for display", example = "15/12/2026, 08:30:00") String at) {}

    record AttendanceResponse(boolean ok, BoardState state) {}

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

    // ---- guests ---------------------------------------------------------------------------------------

    record BookingQrLinkResponse(
            @Schema(description = "24-char Base64URL reusable QR Link token") String token,
            @Schema(description = "Full public Guest URL", example = "http://localhost:8000/guest?token=abc") String url,
            long bookingId,
            int ticketNumber,
            String guestName,
            @Schema(description = "ISO-8601 expiry timestamp (3 hours after final Session end)") String expiresAt,
            @Schema(description = "true on first issuance, false when reusing the existing QR Link") boolean created) {}

    record GuestQrSessionView(
            long id,
            int sequenceOrder,
            long roomId,
            String roomName,
            String roomDescription,
            String roomBackdropTheme,
            @Schema(example = "10:00") String scheduledStart,
            @Schema(example = "10:10") String scheduledEnd,
            int durationMinutes,
            @Schema(allowableValues = {"WAITING", "ON_AIR", "REMIND", "DONE", "CANCELED", "NO_SHOW"}) String status,
            @Schema(nullable = true) String startedAt,
            @Schema(nullable = true) String finishedAt,
            int queuePosition,
            int estimatedWaitMinutes) {}

    record GuestQrBookingView(
            long id,
            int ticketNumber,
            String guestName,
            @Schema(allowableValues = {"WAITING", "ON_AIR", "REMIND", "DONE", "CANCELED", "NO_SHOW"}) String overallStatus,
            @Schema(nullable = true) Long activeSessionId,
            boolean allSessionsFinished,
            List<GuestQrSessionView> sessions) {}

    record GuestQrSurveyView(
            @Schema(nullable = true) String name,
            @Schema(nullable = true) Boolean firstVisit,
            @Schema(nullable = true) String source,
            @Schema(nullable = true) String social,
            boolean submitted) {}

    record GuestQrLiveView(
            String token,
            String studioName,
            String dayDate,
            String serverNow,
            String expiresAt,
            GuestQrBookingView booking,
            GuestQrSurveyView survey,
            @Schema(allowableValues = {"sad", "neutral", "happy"}, nullable = true) String rating,
            String feedback,
            boolean feedbackSubmitted) {}

    record GuestLinkRequest(@Schema(example = "21") int number, @Schema(example = "Lan") String name,
                            @Schema(example = "Phòng vườn") String room, @Schema(example = "A") String label,
                            @Schema(example = "10:40") String time) {}

    record GuestLinkResponse(@Schema(description = "Secret credential of the guest page") String token,
                             @Schema(description = "Backend-built URL", example = "http://localhost:8000/guest?token=abc") String url) {}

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

    // ---- guests directory & admin daily reports --------------------------------------------------------

    record RoomVisitSummary(
            long roomId,
            String name,
            boolean archived) {}

    record GuestDirectoryRecord(
            long bookingId,
            String dayDate,
            boolean isToday,
            int ticketNumber,
            String guestName,
            @Schema(nullable = true) String profileName,
            String staffNote,
            List<RoomVisitSummary> roomsVisited,
            List<String> sessionStatuses,
            int sessionCount,
            boolean hasQrLink,
            @Schema(nullable = true) Boolean firstVisit,
            @Schema(nullable = true) String source,
            @Schema(nullable = true) String social,
            @Schema(allowableValues = {"sad", "neutral", "happy"}, nullable = true) String rating,
            String feedback,
            String createdAt) {}

    record GuestsDirectoryResponse(
            String from,
            String to,
            String today,
            String timezone,
            String serverNow,
            int totalCount,
            List<GuestDirectoryRecord> guests) {}

    record ReportBookingsSummary(int total, int withQrLink, int multiSession) {}

    record ReportSessionsSummary(
            int total,
            int done,
            int canceled,
            int noShow,
            int waiting,
            int onAir,
            int remind,
            long completionRate) {}

    record ReportRoomUtilization(
            long roomId,
            String name,
            boolean archived,
            String backdropTheme,
            int totalSessions,
            int done,
            int canceled,
            int noShow,
            int waiting,
            int onAir,
            int remind,
            int completedMinutes,
            int scheduledMinutes) {}

    record ReportRatingsSummary(int happy, int neutral, int sad, int unrated, int ratedTotal) {}

    record ReportCountEntry(String key, int count) {}

    record ReportFirstVisitSummary(int yes, int no, int unknown) {}

    record ReportStaffShiftSummary(
            long accountId,
            String displayName,
            String role,
            boolean active,
            int daysWorked,
            int shiftEventsCount,
            long workedMinutes,
            double workedHours,
            boolean currentlyOnDuty) {}

    record ReportDailyBreakdown(
            String dayDate,
            int bookings,
            int sessionsTotal,
            int done,
            int canceled,
            int noShow,
            long workedMinutes) {}

    record AdminReportResponse(
            String from,
            String to,
            String today,
            String timezone,
            String serverNow,
            String studioName,
            ReportBookingsSummary bookings,
            ReportSessionsSummary sessions,
            List<ReportRoomUtilization> rooms,
            ReportRatingsSummary ratings,
            List<ReportCountEntry> sources,
            List<ReportCountEntry> socials,
            ReportFirstVisitSummary firstVisit,
            List<ReportStaffShiftSummary> staffShifts,
            List<ReportDailyBreakdown> dailyBreakdown) {}
}
