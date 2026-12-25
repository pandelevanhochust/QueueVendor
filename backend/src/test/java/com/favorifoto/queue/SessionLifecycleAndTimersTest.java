package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@Import(SessionLifecycleAndTimersTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_lifecycle_timers_test;DB_CLOSE_DELAY=-1"
})
class SessionLifecycleAndTimersTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired MutableClock clock;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            // 2026-12-25 10:00:00 GMT+7
            return new MutableClock(Instant.parse("2026-12-25T03:00:00Z"), ClockConfig.STUDIO_ZONE);
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(Instant initial, ZoneId zone) {
            this.current = new AtomicReference<>(initial);
            this.zone = zone;
        }

        void set(Instant instant) {
            current.set(instant);
        }

        void advance(Duration d) {
            current.updateAndGet(t -> t.plus(d));
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current.get(), zone);
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private Cookie signUpStudio(String studioName, String ownerName, String email) throws Exception {
        return mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"%s","ownerName":"%s","email":"%s","password":"password123"}"""
                                .formatted(studioName, ownerName, email)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");
    }

    private Cookie createAndLoginAccount(Cookie adminCookie, String loginId, String displayName, String role, String password) throws Exception {
        mvc.perform(json(post("/api/team/accounts").cookie(adminCookie),
                        """
                        {"loginId":"%s","displayName":"%s","role":"%s","password":"%s"}"""
                                .formatted(loginId, displayName, role, password)))
                .andExpect(status().isCreated());
        return mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"%s","password":"%s"}"""
                                .formatted(loginId, password)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");
    }

    private long createRoom(Cookie adminCookie, String name, int defaultDurationMinutes) throws Exception {
        var res = mvc.perform(json(post("/api/rooms").cookie(adminCookie),
                        """
                        {"name":"%s","description":"Desc %s","backdropTheme":"Theme","defaultDurationMinutes":%d}"""
                                .formatted(name, name, defaultDurationMinutes)))
                .andExpect(status().isCreated())
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString()).path("id").asLong();
    }

    private JsonNode createBooking(Cookie cookie, String guestName, String staffNote, String segmentsJson) throws Exception {
        var res = mvc.perform(json(post("/api/board/bookings").cookie(cookie),
                        """
                        {"guestName":"%s","staffNote":"%s","segments":%s}"""
                                .formatted(guestName, staffNote, segmentsJson)))
                .andExpect(status().isCreated())
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString());
    }

    @Test
    void startFinishRoomOrderingIdempotencyAndServerDrivenRemindExpiration() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00:00 GMT+7

        Cookie owner = signUpStudio("Lifecycle Studio 1", "Owner One", "owner1@lifecycle.vn");
        Cookie staff = createAndLoginAccount(owner, "staff.lc1", "Staff One", "STAFF", "secret1");
        Cookie otherStudioOwner = signUpStudio("Other Studio", "Other Owner", "other@lifecycle.vn");

        long room1 = createRoom(owner, "Garden Room", 10);

        JsonNode b1 = createBooking(staff, "Lan", "", """
                [{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]""".formatted(room1));
        long s1Id = b1.path("sessions").get(0).path("id").asLong();

        JsonNode b2 = createBooking(staff, "Huy", "", """
                [{"roomId":%d,"scheduledStart":"10:15","durationMinutes":10}]""".formatted(room1));
        long s2Id = b2.path("sessions").get(0).path("id").asLong();

        // 1) Cannot start s2 while earlier s1 is still WAITING in the same Room
        mvc.perform(post("/api/board/sessions/" + s2Id + "/start").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EARLIER_SESSION_WAITING"));

        // Cannot finish a WAITING session
        mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SESSION_STATUS"));

        // Cross-studio isolation: other studio cannot start s1
        mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(otherStudioOwner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));

        // 2) Start s1 -> ON_AIR with authoritative GMT+7 server startedAt
        var startRes = mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.session.status").value("ON_AIR"))
                .andExpect(jsonPath("$.session.startedAt").value("2026-12-25T03:00:00Z"))
                .andExpect(jsonPath("$.serverNow").value("2026-12-25T03:00:00Z"))
                .andReturn();
        long revAfterStart = om.readTree(startRes.getResponse().getContentAsString()).path("revision").asLong();

        // Starting s1 again is idempotent without churning revision
        mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.revision").value(revAfterStart));

        // Single ON_AIR per Room: cannot start s2 while s1 is ON_AIR
        mvc.perform(post("/api/board/sessions/" + s2Id + "/start").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_BUSY"));

        // 3) Advance clock 9m59s -> still ON_AIR, delta poll returns unchanged=true
        clock.advance(Duration.ofSeconds(599));
        mvc.perform(get("/api/board").param("since", String.valueOf(revAfterStart)).cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(true))
                .andExpect(jsonPath("$.revision").value(revAfterStart));

        // 4) Advance 1 more second (total 10m00s) -> server automatically transitions ON_AIR -> REMIND!
        //    Even ?since=<revAfterStart> MUST immediately return the updated board with status=REMIND!
        clock.advance(Duration.ofSeconds(1));
        var remindBoardRes = mvc.perform(get("/api/board").param("since", String.valueOf(revAfterStart)).cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(false))
                .andExpect(jsonPath("$.sessions[0].id").value(s1Id))
                .andExpect(jsonPath("$.sessions[0].status").value("REMIND"))
                .andReturn();
        long revAfterRemind = om.readTree(remindBoardRes.getResponse().getContentAsString()).path("revision").asLong();
        assertTrue(revAfterRemind > revAfterStart);

        // Starting s2 while s1 is REMIND is still blocked by ROOM_BUSY
        mvc.perform(post("/api/board/sessions/" + s2Id + "/start").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_BUSY"));

        // 5) Finish s1 from REMIND -> DONE with authoritative finishedAt
        clock.advance(Duration.ofSeconds(30)); // 10:10:30 GMT+7
        var finishRes = mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.session.status").value("DONE"))
                .andExpect(jsonPath("$.session.finishedAt").value("2026-12-25T03:10:30Z"))
                .andReturn();
        long revAfterFinish = om.readTree(finishRes.getResponse().getContentAsString()).path("revision").asLong();

        // Finishing s1 again is idempotent without churning revision or overwriting finishedAt
        clock.advance(Duration.ofSeconds(10));
        var finishAgainRes = mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.session.status").value("DONE"))
                .andExpect(jsonPath("$.session.finishedAt").value("2026-12-25T03:10:30Z"))
                .andReturn();
        assertEquals(revAfterFinish, om.readTree(finishAgainRes.getResponse().getContentAsString()).path("revision").asLong());

        // Now s2 CAN start and finish directly from ON_AIR -> DONE
        mvc.perform(post("/api/board/sessions/" + s2Id + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("ON_AIR"));
        mvc.perform(post("/api/board/sessions/" + s2Id + "/finish").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("DONE"));
    }

    @Test
    void twoMinuteNextGuestReminderAndChainedOverrunWarningWithoutShiftingGuests() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00:00 GMT+7

        Cookie owner = signUpStudio("Timers Studio 2", "Owner Two", "owner2@lifecycle.vn");
        Cookie staff = createAndLoginAccount(owner, "staff.lc2", "Staff Two", "STAFF", "secret1");
        long room1 = createRoom(owner, "Garden Room", 10);
        long room2 = createRoom(owner, "Retro Room", 10);

        // Chained Booking #1 (Lan): Room 1 10:00-10:10 -> Room 2 10:10-10:20
        JsonNode chained = createBooking(staff, "Lan", "", """
                [
                  {"roomId":%d,"scheduledStart":"10:00","durationMinutes":10},
                  {"roomId":%d,"scheduledStart":"10:10","durationMinutes":10}
                ]""".formatted(room1, room2));
        long chainedBookingId = chained.path("booking").path("id").asLong();
        long chainS1 = chained.path("sessions").get(0).path("id").asLong();
        long chainS2 = chained.path("sessions").get(1).path("id").asLong();

        // Another Guest #2 (Minh) in Room 1 at 10:15-10:25 and Guest #3 (Tuan) in Room 2 at 10:20-10:30
        JsonNode guest2 = createBooking(staff, "Minh", "", """
                [{"roomId":%d,"scheduledStart":"10:15","durationMinutes":10}]""".formatted(room1));
        long minhS1 = guest2.path("sessions").get(0).path("id").asLong();

        JsonNode guest3 = createBooking(staff, "Tuan", "", """
                [{"roomId":%d,"scheduledStart":"10:20","durationMinutes":10}]""".formatted(room2));
        long tuanS1 = guest3.path("sessions").get(0).path("id").asLong();

        // Start Lan's Session 1 late at 10:05 GMT+7 (03:05Z) -> duration 10m -> expires at 10:15 GMT+7
        clock.set(Instant.parse("2026-12-25T03:05:00Z"));
        var startS1 = mvc.perform(post("/api/board/sessions/" + chainS1 + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.board.nextGuestReminders.length()").value(0))
                .andExpect(jsonPath("$.booking.overrunWarning").value(false))
                .andReturn();
        long revAfterStart = om.readTree(startS1.getResponse().getContentAsString()).path("revision").asLong();

        // Concurrent-start block: cannot start Lan's Session 2 while Session 1 is ON_AIR!
        mvc.perform(post("/api/board/sessions/" + chainS2 + "/start").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_ALREADY_ON_AIR"));

        // Advance to 10:09:59 GMT+7 -> still before Session 2 scheduled start (10:10) -> no overrunWarning
        clock.set(Instant.parse("2026-12-25T03:09:59Z"));
        mvc.perform(get("/api/board").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookings[0].overrunWarning").value(false))
                .andExpect(jsonPath("$.overrunBookingIds.length()").value(0));

        // Advance to 10:10:00 GMT+7 -> Session 1 is still ON_AIR past Session 2's 10:10 scheduled start!
        // overrunWarning MUST be true on Booking & Sessions, even on delta poll (?since=revAfterStart),
        // AND other Guests' scheduled times MUST NOT shift!
        clock.set(Instant.parse("2026-12-25T03:10:00Z"));
        mvc.perform(get("/api/board").param("since", String.valueOf(revAfterStart)).cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overrunBookingIds[0]").value(chainedBookingId));

        mvc.perform(get("/api/board").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookings[0].id").value(chainedBookingId))
                .andExpect(jsonPath("$.bookings[0].overrunWarning").value(true))
                .andExpect(jsonPath("$.sessions[?(@.id == " + chainS1 + ")].overrunWarning", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.sessions[?(@.id == " + chainS2 + ")].overrunWarning", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.sessions[?(@.id == " + chainS2 + ")].scheduledStart", org.hamcrest.Matchers.contains("10:10")))
                .andExpect(jsonPath("$.sessions[?(@.id == " + minhS1 + ")].scheduledStart", org.hamcrest.Matchers.contains("10:15")))
                .andExpect(jsonPath("$.sessions[?(@.id == " + tuanS1 + ")].scheduledStart", org.hamcrest.Matchers.contains("10:20")));

        // Finish Lan's Session 1 at 10:12:00 GMT+7 -> overrunWarning clears immediately
        clock.set(Instant.parse("2026-12-25T03:12:00Z"));
        var finishRes = mvc.perform(post("/api/board/sessions/" + chainS1 + "/finish").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overrunWarning").value(false))
                .andExpect(jsonPath("$.board.overrunBookingIds.length()").value(0))
                .andExpect(jsonPath("$.board.nextGuestReminders.length()").value(0))
                .andReturn();
        long revAfterFinish = om.readTree(finishRes.getResponse().getContentAsString()).path("revision").asLong();

        // Advance +1m59s (10:13:59 GMT+7) -> no 2-minute next-guest reminder yet
        clock.set(Instant.parse("2026-12-25T03:13:59Z"));
        mvc.perform(get("/api/board").param("since", String.valueOf(revAfterFinish)).cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(true))
                .andExpect(jsonPath("$.nextGuestReminders.length()").value(0));

        // Advance +1s (10:14:00 GMT+7, exactly 2m00s after Room 1 finished) ->
        // Room 1 now surfaces nextGuestReminders for Minh (#2), even on ?since=revAfterFinish!
        clock.set(Instant.parse("2026-12-25T03:14:00Z"));
        mvc.perform(get("/api/board").param("since", String.valueOf(revAfterFinish)).cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextGuestReminders.length()").value(1))
                .andExpect(jsonPath("$.nextGuestReminders[0].roomId").value(room1))
                .andExpect(jsonPath("$.nextGuestReminders[0].nextSessionId").value(minhS1))
                .andExpect(jsonPath("$.nextGuestReminders[0].nextGuestName").value("Minh"))
                .andExpect(jsonPath("$.nextGuestReminders[0].idleMinutes").value(2));

        // Start Minh in Room 1 -> nextGuestReminders immediately clears across all devices!
        mvc.perform(post("/api/board/sessions/" + minhS1 + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.board.nextGuestReminders.length()").value(0));

        // Meanwhile Lan's Session 2 in Room 2 is now unblocked and can start!
        mvc.perform(post("/api/board/sessions/" + chainS2 + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("ON_AIR"));
    }

    @Test
    void cancelAndNoShowFreeSlotUnblockLaterSessionsAndAreIdempotent() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00:00 GMT+7

        Cookie owner = signUpStudio("Cancel Studio 3", "Owner Three", "owner3@lifecycle.vn");
        Cookie staff = createAndLoginAccount(owner, "staff.lc3", "Staff Three", "STAFF", "secret1");
        long room1 = createRoom(owner, "Garden Room", 10);

        JsonNode b1 = createBooking(staff, "Guest Cancel", "", """
                [{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]""".formatted(room1));
        long s1Id = b1.path("sessions").get(0).path("id").asLong();

        JsonNode b2 = createBooking(staff, "Guest NoShow", "", """
                [{"roomId":%d,"scheduledStart":"10:15","durationMinutes":10}]""".formatted(room1));
        long s2Id = b2.path("sessions").get(0).path("id").asLong();

        JsonNode b3 = createBooking(staff, "Guest Third", "", """
                [{"roomId":%d,"scheduledStart":"10:30","durationMinutes":10}]""".formatted(room1));
        long s3Id = b3.path("sessions").get(0).path("id").asLong();

        // Initially s3 is blocked by earlier s1 and s2
        mvc.perform(post("/api/board/sessions/" + s3Id + "/start").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EARLIER_SESSION_WAITING"));

        // 1) Cancel s1 -> CANCELED, frees 10:00-10:10, unblocks s2 (not yet s3)
        var cancelRes = mvc.perform(post("/api/board/sessions/" + s1Id + "/cancel").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.session.status").value("CANCELED"))
                .andReturn();
        long revAfterCancel = om.readTree(cancelRes.getResponse().getContentAsString()).path("revision").asLong();

        // Idempotent cancel does NOT churn revision
        mvc.perform(post("/api/board/sessions/" + s1Id + "/cancel").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.revision").value(revAfterCancel));

        // Cannot mark a CANCELED session as NO_SHOW
        mvc.perform(post("/api/board/sessions/" + s1Id + "/no-show").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SESSION_STATUS"));

        // 2) Mark s2 as NO_SHOW -> NO_SHOW, frees 10:15-10:25, unblocks s3!
        var noShowRes = mvc.perform(post("/api/board/sessions/" + s2Id + "/no-show").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.session.status").value("NO_SHOW"))
                .andReturn();
        long revAfterNoShow = om.readTree(noShowRes.getResponse().getContentAsString()).path("revision").asLong();

        // Idempotent no-show does NOT churn revision
        mvc.perform(post("/api/board/sessions/" + s2Id + "/no-show").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.revision").value(revAfterNoShow));

        // 3) s3 is now unblocked and starts cleanly!
        mvc.perform(post("/api/board/sessions/" + s3Id + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("ON_AIR"));

        // Cannot cancel or mark no-show once ON_AIR
        mvc.perform(post("/api/board/sessions/" + s3Id + "/cancel").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SESSION_STATUS"));
        mvc.perform(post("/api/board/sessions/" + s3Id + "/no-show").cookie(staff))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SESSION_STATUS"));

        // 4) Freed slots 10:00 and 10:15 can immediately be booked by new Guests while history is preserved!
        createBooking(staff, "Replacement Guest", "", """
                [
                  {"roomId":%d,"scheduledStart":"10:00","durationMinutes":10},
                  {"roomId":%d,"scheduledStart":"10:15","durationMinutes":10}
                ]""".formatted(room1, room1));

        mvc.perform(get("/api/board").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessions[?(@.id == " + s1Id + ")].status", org.hamcrest.Matchers.contains("CANCELED")))
                .andExpect(jsonPath("$.sessions[?(@.id == " + s2Id + ")].status", org.hamcrest.Matchers.contains("NO_SHOW")))
                .andExpect(jsonPath("$.sessions.length()").value(5));
    }

    @Test
    void editActiveBookingAndMoveAcrossRoomsWithAdminOnlyBoundedOverride() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00:00 GMT+7

        Cookie owner = signUpStudio("Move Studio 4", "Owner Four", "owner4@lifecycle.vn");
        Cookie coAdmin = createAndLoginAccount(owner, "coadmin.lc4", "CoAdmin Four", "CO_ADMIN", "password123");
        Cookie staff = createAndLoginAccount(owner, "staff.lc4", "Staff Four", "STAFF", "secret1");
        Cookie otherStudioOwner = signUpStudio("Isolated Studio 4B", "Other Four", "other4@lifecycle.vn");

        long room1 = createRoom(owner, "Garden Room", 15);
        long room2 = createRoom(owner, "Retro Room", 15);
        long archivedRoom = createRoom(owner, "Archived Loft", 15);
        long otherStudioRoom = createRoom(otherStudioOwner, "Foreign Room", 15);

        mvc.perform(post("/api/rooms/" + archivedRoom + "/archive").cookie(owner))
                .andExpect(status().isOk());

        // Booking #1 (Lan): chained Room 1 10:00-10:15 -> Room 2 10:15-10:30
        JsonNode b1 = createBooking(staff, "Lan", "Initial note", """
                [
                  {"roomId":%d,"scheduledStart":"10:00","durationMinutes":15},
                  {"roomId":%d,"scheduledStart":"10:15","durationMinutes":15}
                ]""".formatted(room1, room2));
        long b1Id = b1.path("booking").path("id").asLong();
        long b1s1 = b1.path("sessions").get(0).path("id").asLong();
        long b1s2 = b1.path("sessions").get(1).path("id").asLong();

        // Booking #2 (Huy): Room 2 10:30-10:45
        JsonNode b2 = createBooking(staff, "Huy", "", """
                [{"roomId":%d,"scheduledStart":"10:30","durationMinutes":15}]""".formatted(room2));
        long b2Id = b2.path("booking").path("id").asLong();
        long b2s1 = b2.path("sessions").get(0).path("id").asLong();

        // 1) PATCH /api/board/bookings/{id}: Staff edits guestName & staffNote on active Booking
        var patchRes = mvc.perform(json(patch("/api/board/bookings/" + b1Id).cookie(staff),
                        """
                        {"guestName":"Lan Nguyen","staffNote":"Bring flowers"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.booking.guestName").value("Lan Nguyen"))
                .andExpect(jsonPath("$.booking.staffNote").value("Bring flowers"))
                .andReturn();
        long revAfterPatch = om.readTree(patchRes.getResponse().getContentAsString()).path("revision").asLong();

        // Idempotent PATCH does not churn revision
        mvc.perform(json(patch("/api/board/bookings/" + b1Id).cookie(staff),
                        """
                        {"guestName":"Lan Nguyen","staffNote":"Bring flowers"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.revision").value(revAfterPatch));

        // Cross-studio PATCH rejected with 404
        mvc.perform(json(patch("/api/board/bookings/" + b1Id).cookie(otherStudioOwner),
                        """
                        {"guestName":"Hacker"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        // 2) Staff free move of WAITING session across Rooms & times: move b2s1 from Room 2 10:30 -> Room 1 11:00
        var moveRes = mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"11:00"}""".formatted(room1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.session.roomId").value(room1))
                .andExpect(jsonPath("$.session.scheduledStart").value("11:00"))
                .andExpect(jsonPath("$.session.scheduledEnd").value("11:15"))
                .andExpect(jsonPath("$.session.overrideUsed").value(false))
                .andReturn();
        long revAfterMove = om.readTree(moveRes.getResponse().getContentAsString()).path("revision").asLong();

        // Idempotent move to same Room + time does NOT churn revision
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"11:00"}""".formatted(room1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.revision").value(revAfterMove));

        // Reject move to archived Room, foreign studio Room, outside Operating Hours, Room overlap, same-Booking overlap
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"11:30"}""".formatted(archivedRoom)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_ARCHIVED"));

        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"11:30"}""".formatted(otherStudioRoom)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));

        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"20:50"}""".formatted(room1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OUTSIDE_OPERATING_HOURS"));

        // Room conflict without override (Room 1 10:05 overlaps Lan 10:00-10:15)
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"10:05"}""".formatted(room1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_CONFLICT"));

        // Staff attempting override=true -> 403 FORBIDDEN!
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"10:05","override":true}""".formatted(room1)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // 3) Co-Admin bounded override:
        //    - STILL blocked outside [openTime, closeTime] (20:50 + 15m > 21:00)!
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(coAdmin),
                        """
                        {"roomId":%d,"scheduledStart":"20:50","override":true}""".formatted(room1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OUTSIDE_OPERATING_HOURS"));

        //    - STILL blocked on archived Room!
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(coAdmin),
                        """
                        {"roomId":%d,"scheduledStart":"10:05","override":true}""".formatted(archivedRoom)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_ARCHIVED"));

        //    - STILL blocked on same-Booking overlap (moving Lan's b1s2 onto 10:05 overlaps Lan's own b1s1 10:00-10:15)!
        mvc.perform(json(post("/api/board/sessions/" + b1s2 + "/move").cookie(coAdmin),
                        """
                        {"roomId":%d,"scheduledStart":"10:05","override":true}""".formatted(room2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_OVERLAP"));

        //    - SUCCEEDS on Room overlap within [openTime, closeTime], marking overrideUsed=true!
        mvc.perform(json(post("/api/board/sessions/" + b2s1 + "/move").cookie(coAdmin),
                        """
                        {"roomId":%d,"scheduledStart":"10:05","override":true}""".formatted(room1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.roomId").value(room1))
                .andExpect(jsonPath("$.session.scheduledStart").value("10:05"))
                .andExpect(jsonPath("$.session.overrideUsed").value(true));

        // 4) Cannot move an ON_AIR session; cannot PATCH a Booking once all its Sessions are terminal
        mvc.perform(post("/api/board/sessions/" + b1s1 + "/start").cookie(staff))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/board/sessions/" + b1s1 + "/move").cookie(owner),
                        """
                        {"roomId":%d,"scheduledStart":"14:00"}""".formatted(room1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_SESSION_STATUS"));

        // Cancel b2s1 -> Booking #2 now has 0 active sessions -> PATCH rejected with BOOKING_NOT_ACTIVE
        mvc.perform(post("/api/board/sessions/" + b2s1 + "/cancel").cookie(staff))
                .andExpect(status().isOk());
        mvc.perform(json(patch("/api/board/bookings/" + b2Id).cookie(staff),
                        """
                        {"guestName":"Huy Late Edit"}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_ACTIVE"));
    }
}
