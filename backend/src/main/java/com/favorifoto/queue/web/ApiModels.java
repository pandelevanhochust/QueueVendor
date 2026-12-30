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
            @Schema(example = "5") int arrivalWindowMinutes,
            @Schema(example = "3") int callTimeoutMinutes) {}

    record UpdateStudioSettingsRequest(
            @Schema(nullable = true, example = "Favori Studio Q1") String name,
            @Schema(nullable = true, example = "08:30") String defaultOpenTime,
            @Schema(nullable = true, example = "22:00") String defaultCloseTime,
            @Schema(nullable = true, example = "5") Integer arrivalWindowMinutes,
            @Schema(nullable = true, example = "3") Integer callTimeoutMinutes) {}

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
            @Schema(description = "Theme names joined for display", example = "Botanical Green") String backdropTheme,
            List<RoomThemeView> themes,
            @Schema(description = "false = flexible 7-10 minutes", example = "false") boolean fixedDuration,
            @Schema(description = "Minutes reserved for one shoot", example = "10") int defaultDurationMinutes,
            @Schema(description = "Minutes per shoot summed for 2+ shoots, then rounded up to 5", example = "7") int sessionMinMinutes,
            @Schema(description = "Minutes between Sessions kept separate from Session length", example = "2") int changeoverMinutes,
            @Schema(description = "Max Fixed-Time starts offered per clock hour", example = "2") int maxFixedPerHour,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") int displayOrder,
            @Schema(nullable = true) String createdAt) {}

    record RoomThemeView(
            @Schema(example = "7") long id,
            @Schema(example = "1") long roomId,
            @Schema(example = "Botanical Green") String name,
            @Schema(nullable = true, example = "https://images.example.com/themes/1/7-abc.webp") String previewUrl,
            @Schema(example = "0") int displayOrder) {}

    record ThemeRequest(@Schema(example = "Botanical Green") String name) {}

    record RoomList(List<RoomView> rooms) {}

    record CreateRoomRequest(
            @Schema(example = "Garden Room") String name,
            @Schema(nullable = true, example = "Natural light corner") String description,
            @Schema(nullable = true, example = "Botanical Green") String backdropTheme,
            @Schema(nullable = true, description = "true = every shoot takes defaultDurationMinutes; false = flexible 7-10", example = "true") Boolean fixedDuration,
            @Schema(nullable = true, example = "15") Integer defaultDurationMinutes,
            @Schema(nullable = true, example = "0") Integer displayOrder,
            @Schema(nullable = true, example = "2") Integer changeoverMinutes,
            @Schema(nullable = true, example = "2") Integer maxFixedPerHour) {}

    record UpdateRoomRequest(
            @Schema(nullable = true, example = "Sunlit Garden") String name,
            @Schema(nullable = true, example = "Natural light corner") String description,
            @Schema(nullable = true, example = "Olive & Linen") String backdropTheme,
            @Schema(nullable = true, example = "true") Boolean fixedDuration,
            @Schema(nullable = true, example = "20") Integer defaultDurationMinutes,
            @Schema(nullable = true, example = "1") Integer displayOrder,
            @Schema(nullable = true, example = "2") Integer changeoverMinutes,
            @Schema(nullable = true, example = "2") Integer maxFixedPerHour) {}

    record ReorderRoomsRequest(List<Long> roomIds) {}

    // ---- normalized queue board & chained bookings ------------------------------------------------------

    record BookingSegmentRequest(
            @Schema(example = "1") long roomId,
            @Schema(description = "24-hour GMT+7 start time, any minute", example = "10:07") String scheduledStart,
            @Schema(nullable = true, description = "Optional duration (5-480 min); defaults to the Room duration rule for shootCount", example = "15") Integer durationMinutes,
            @Schema(nullable = true, description = "Back-to-back shoots in this block (1-12)", example = "2") Integer shootCount,
            @Schema(nullable = true, example = "7") Long themeId) {}

    record CreateBookingRequest(
            @Schema(nullable = true, example = "Lan") String guestName,
            @Schema(nullable = true, example = "Birthday shoot") String staffNote,
            @Schema(nullable = true, allowableValues = {"LIVE", "FIXED_TIME"}, example = "FIXED_TIME") String type,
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
            @Schema(allowableValues = {"STAFF", "BOOKING_LINK"}, example = "BOOKING_LINK") String source,
            @Schema(allowableValues = {"LIVE", "FIXED_TIME"}, example = "FIXED_TIME") String type,
            @Schema(nullable = true) String arrivedAt,
            @Schema(nullable = true, example = "0901234567") String guestPhone,
            @Schema(nullable = true, example = "Couple") String packageName,
            @Schema(nullable = true, example = "150000") Long priceVnd,
            @Schema(allowableValues = {"NOT_REQUIRED", "TO_VERIFY", "PAID"}) String paymentStatus,
            @Schema(nullable = true, example = "FF7KQ2MX") String paymentRef,
            @Schema(description = "Online Booking nobody in the Studio has noticed yet") boolean unseen,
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
            @Schema(example = "1") int shootCount,
            @Schema(nullable = true) Long themeId,
            @Schema(nullable = true) String themeName,
            @Schema(allowableValues = {"WAITING", "ON_AIR", "REMIND", "DONE", "CANCELED", "NO_SHOW"}, example = "WAITING") String status,
            @Schema(nullable = true) String calledAt,
            @Schema(nullable = true) Integer queuePosition,
            int missedCalls,
            @Schema(nullable = true) String startedAt,
            @Schema(nullable = true) String finishedAt,
            @Schema(example = "false") boolean overrideUsed,
            @Schema(example = "false") boolean overrunWarning,
            @Schema(example = "false") boolean arrivalWindowExpired,
            @Schema(example = "false") boolean callTimedOut,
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

    record SlotHoldView(
            @Schema(example = "1") long roomId,
            @Schema(example = "10:35") String scheduledStart,
            @Schema(example = "15") int durationMinutes,
            String expiresAt) {}

    record SeenBookingsRequest(List<Long> bookingIds) {}

    record BoardAck(boolean ok, boolean changed, QueueBoardResponse board, long revision, String serverNow) {}

    record QueueBoardResponse(
            @Schema(example = "false") boolean unchanged,
            @Schema(nullable = true) OperatingDayView operatingDay,
            @Schema(nullable = true) List<RoomView> rooms,
            @Schema(nullable = true) List<BookingView> bookings,
            @Schema(nullable = true) List<SessionView> sessions,
            @Schema(nullable = true, description = "Slots held for online Guests who are paying") List<SlotHoldView> holds,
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
            @Schema(description = "24-hour GMT+7 start time, any minute", example = "11:03") String scheduledStart,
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

    // ---- shifts, studio tasks & task tags --------------------------------------------------------------

    record RecordShiftRequest(
            @Schema(description = "Ignored for STAFF (always self); optional for OWNER_ADMIN / CO_ADMIN", nullable = true, example = "5") Long accountId,
            @Schema(allowableValues = {"IN", "OUT"}, example = "IN") String action) {}

    record ShiftEventView(
            long id,
            @Schema(nullable = true) Long accountId,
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

    record TaskTagView(
            long id,
            @Schema(example = "Cleaning") String name,
            @Schema(example = "#2f6b47") String color,
            String createdAt) {}

    record TaskChecklistItemView(
            String id,
            String label,
            boolean checked) {}

    record CreateTaskRequest(
            @Schema(example = "Morning Studio Reset") String title,
            @Schema(nullable = true, example = "1") Long tagId,
            @Schema(nullable = true, example = "5") Long assignedAccountId,
            @Schema(nullable = true, example = "18:00") String dueTime,
            @Schema(example = "false") Boolean reminderEnabled,
            @Schema(nullable = true, example = "60") Integer reminderIntervalMinutes,
            @Schema(nullable = true) List<String> checklist) {}

    record UpdateTaskRequest(
            @Schema(nullable = true, example = "Afternoon Studio Reset") String title,
            @Schema(nullable = true, example = "1") Long tagId,
            @Schema(nullable = true, example = "5") Long assignedAccountId,
            @Schema(nullable = true, example = "18:00") String dueTime,
            @Schema(nullable = true, example = "true") Boolean reminderEnabled,
            @Schema(nullable = true, example = "120") Integer reminderIntervalMinutes,
            @Schema(nullable = true) List<TaskChecklistItemView> checklist) {}

    record StudioTaskView(
            long id,
            long operatingDayId,
            String title,
            @Schema(nullable = true) Long tagId,
            @Schema(nullable = true) String tagName,
            @Schema(nullable = true) String tagColor,
            @Schema(nullable = true) Long assignedAccountId,
            @Schema(nullable = true) String assignedDisplayName,
            @Schema(nullable = true) String dueTime,
            String effectiveDueTime,
            boolean isOverdue,
            boolean reminderEnabled,
            @Schema(nullable = true) Integer reminderIntervalMinutes,
            @Schema(allowableValues = {"OFF", "UPCOMING", "DUE", "SNOOZED", "OUTSIDE_HOURS", "DONE"}) String reminderState,
            boolean isDue,
            boolean isDueForMe,
            @Schema(nullable = true) String nextRemindAt,
            @Schema(nullable = true) String nextRemindTime,
            @Schema(nullable = true) String snoozedUntil,
            @Schema(nullable = true) String snoozedUntilTime,
            List<TaskChecklistItemView> checklist,
            int completedItemsCount,
            int totalItemsCount,
            @Schema(allowableValues = {"OPEN", "DONE"}) String status,
            boolean canAct,
            @Schema(nullable = true) Long createdById,
            String createdAt) {}

    record TaskCompletionItemView(
            long id,
            @Schema(nullable = true) Long taskId,
            String taskTitle,
            @Schema(nullable = true) String tagName,
            @Schema(nullable = true) String tagColor,
            List<String> checklist,
            @Schema(nullable = true) Long completedById,
            @Schema(nullable = true) String completedByName,
            String completedAt,
            String completedTime) {}

    record TaskBoardView(
            long operatingDayId,
            String dayDate,
            String timezone,
            String serverNow,
            long revision,
            String openTime,
            String closeTime,
            boolean withinOperatingHours,
            List<TaskTagView> tags,
            List<StudioTaskView> tasks,
            List<StudioTaskView> myDueTasks,
            boolean hasMyDue,
            List<TaskCompletionItemView> history) {}

    // ---- online booking ---------------------------------------------------------------------------------

    record PackageView(
            long id,
            @Schema(example = "Couple") String name,
            String description,
            @Schema(example = "2") int shootCount,
            @Schema(example = "150000") long priceVnd,
            boolean active,
            int displayOrder) {}

    record PackageRequest(
            @Schema(example = "Couple") String name,
            @Schema(nullable = true) String description,
            @Schema(nullable = true, example = "2") Integer shootCount,
            @Schema(nullable = true, example = "150000") Long priceVnd,
            @Schema(nullable = true) Boolean active) {}

    record OnlineBookingSettingsRequest(
            @Schema(nullable = true) Boolean onlineBookingEnabled,
            @Schema(nullable = true) Boolean paymentEnabled,
            @Schema(nullable = true, description = "NAPAS BIN of the receiving bank", example = "970436") String bankBin,
            @Schema(nullable = true) String bankAccountNumber,
            @Schema(nullable = true) String bankAccountName) {}

    record OnlineBookingSettingsView(
            @Schema(description = "Last part of the public link /book/{bookingCode}") String bookingCode,
            boolean onlineBookingEnabled,
            boolean paymentEnabled,
            @Schema(nullable = true) String bankBin,
            @Schema(nullable = true) String bankAccountNumber,
            @Schema(nullable = true) String bankAccountName,
            int leadMinutes,
            int holdMinutes,
            List<PackageView> packages) {}

    record PublicTheme(long id, String name, @Schema(nullable = true) String previewUrl, long waitingCount) {}

    record PublicRoom(
            long id,
            String name,
            String description,
            int waitingCount,
            @Schema(nullable = true, example = "10:35") String nextStart,
            @Schema(description = "Reserved minutes keyed by package id") Map<String, Integer> minutesByPackage,
            List<PublicTheme> themes) {}

    @Schema(description = "When bookingOpen is false only studioName and bookingOpen are present")
    record PublicCatalog(
            String studioName,
            boolean bookingOpen,
            String dayDate,
            String openTime,
            String closeTime,
            int leadMinutes,
            boolean paymentEnabled,
            List<PublicRoom> rooms,
            List<PackageView> packages) {}

    record PublicSlot(@Schema(example = "10:35") String start, @Schema(example = "10:50") String end) {}

    record PublicSlots(int durationMinutes, List<PublicSlot> slots) {}

    record PublicBookingRequest(
            @Schema(example = "0901234567") String guestPhone,
            @Schema(nullable = true, example = "Lan") String guestName,
            long roomId,
            @Schema(nullable = true, description = "Required when the Room has Themes") Long themeId,
            long packageId,
            @Schema(example = "10:35") String scheduledStart) {}

    record PublicBookingResult(
            @Schema(allowableValues = {"BOOKED", "AWAITING_PAYMENT"}) String status,
            @Schema(nullable = true, description = "Opens the ticket at /guest?token=") String guestToken,
            @Schema(nullable = true) String checkoutToken) {}

    record BankTransfer(String bankBin, String accountNumber, String accountName,
                        @Schema(description = "VietQR text to render as a QR code") String qrPayload) {}

    record CheckoutView(
            @Schema(allowableValues = {"OPEN", "EXPIRED", "COMPLETED", "CANCELED"}) String status,
            String studioName,
            String bookingCode,
            String roomName,
            String packageName,
            String scheduledStart,
            String scheduledEnd,
            long priceVnd,
            String paymentRef,
            String expiresAt,
            String serverNow,
            @Schema(nullable = true, description = "Present only while the slot is held") BankTransfer transfer) {}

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
            @Schema(nullable = true) String themeName,
            @Schema(nullable = true) String themePreviewUrl,
            int shootCount,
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
            @Schema(nullable = true) String packageName,
            @Schema(nullable = true) Long priceVnd,
            @Schema(allowableValues = {"NOT_REQUIRED", "TO_VERIFY", "PAID"}) String paymentStatus,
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

    record GuestProfile(String name, Boolean firstVisit,
                        @Schema(example = "social_media") String source, @Schema(example = "TikTok") String social) {}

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
            @Schema(nullable = true) String guestPhone,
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
            @Schema(nullable = true) Long accountId,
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
