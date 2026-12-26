package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
@Import(ReusableGuestQrAndLiveQueueTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_qr_links_test;DB_CLOSE_DELAY=-1",
        "app.public-url=http://test.local"
})
class ReusableGuestQrAndLiveQueueTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired MutableClock clock;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            // 2026-12-25 09:50:00 GMT+7
            return new MutableClock(Instant.parse("2026-12-25T02:50:00Z"), ClockConfig.STUDIO_ZONE);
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

    private Cookie createAndLoginStaff(Cookie adminCookie, String loginId, String displayName) throws Exception {
        mvc.perform(json(post("/api/team/accounts").cookie(adminCookie),
                        """
                        {"loginId":"%s","displayName":"%s","role":"STAFF","password":"secret1"}"""
                                .formatted(loginId, displayName)))
                .andExpect(status().isCreated());
        return mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"%s","password":"secret1"}"""
                                .formatted(loginId)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");
    }

    private long createRoom(Cookie adminCookie, String name, String desc, String backdrop, int durationMinutes) throws Exception {
        var res = mvc.perform(json(post("/api/rooms").cookie(adminCookie),
                        """
                        {"name":"%s","description":"%s","backdropTheme":"%s","defaultDurationMinutes":%d}"""
                                .formatted(name, desc, backdrop, durationMinutes)))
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
    void qrLinkIssuanceIsReusableStudioScopedAndExpiresThreeHoursAfterFinalSessionEnd() throws Exception {
        clock.set(Instant.parse("2026-12-25T02:50:00Z")); // 09:50 GMT+7

        Cookie ownerA = signUpStudio("Favori Garden Studio", "Owner A", "owner-qr1@studio.vn");
        Cookie staffA = createAndLoginStaff(ownerA, "staff.qr1", "Mia Staff");
        Cookie ownerB = signUpStudio("Rival Studio", "Owner B", "owner-qr2@studio.vn");

        long room1 = createRoom(ownerA, "Garden Room", "Natural daylight", "Botanical Green", 10);
        long room2 = createRoom(ownerA, "Retro Room", "Warm studio lamps", "Vintage Cream", 15);

        // Chained booking: Room 1 10:00-10:10, Room 2 10:10-10:25 GMT+7
        // Final session ends 10:25 GMT+7 -> expiresAt = 13:25 GMT+7 = 2026-12-25T06:25:00Z
        JsonNode created = createBooking(staffA, "Lan", "VIP note", """
                [
                  {"roomId":%d,"scheduledStart":"10:00","durationMinutes":10},
                  {"roomId":%d,"scheduledStart":"10:10","durationMinutes":15}
                ]""".formatted(room1, room2));
        long bookingId = created.path("booking").path("id").asLong();

        // Unauthenticated is rejected with 401
        mvc.perform(post("/api/board/bookings/" + bookingId + "/qr"))
                .andExpect(status().isUnauthorized());

        // Cross-studio isolation: Studio B cannot issue or inspect Studio A's Booking QR
        mvc.perform(post("/api/board/bookings/" + bookingId + "/qr").cookie(ownerB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        // First call creates the persistent 24-char Base64URL QR Link (201 Created)
        var first = mvc.perform(post("/api/board/bookings/" + bookingId + "/qr").cookie(staffA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(true))
                .andExpect(jsonPath("$.bookingId").value(bookingId))
                .andExpect(jsonPath("$.ticketNumber").value(1))
                .andExpect(jsonPath("$.guestName").value("Lan"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T06:25:00Z"))
                .andReturn();
        JsonNode firstBody = om.readTree(first.getResponse().getContentAsString());
        String token = firstBody.path("token").asText();
        assertEquals(24, token.length());
        assertTrue(token.matches("^[A-Za-z0-9_-]{24}$"));
        assertEquals("http://test.local/guest?token=" + token, firstBody.path("url").asText());

        // Second call (re-opening QR dialog) reuses the exact same token without creating duplicates (200 OK)
        var second = mvc.perform(post("/api/board/bookings/" + bookingId + "/qr").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false))
                .andExpect(jsonPath("$.token").value(token))
                .andExpect(jsonPath("$.url").value("http://test.local/guest?token=" + token))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T06:25:00Z"))
                .andReturn();
        assertFalse(om.readTree(second.getResponse().getContentAsString()).path("created").asBoolean());
    }

    @Test
    void publicGuestViewIsAnonymizedStudioScopedComputesQueuePositionAndSweepsRemind() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00:00 GMT+7

        Cookie ownerA = signUpStudio("Sunny Photo Studio", "Owner Sun", "owner-view1@studio.vn");
        Cookie staffA = createAndLoginStaff(ownerA, "staff.view1", "Linh Staff");
        Cookie ownerB = signUpStudio("Secret Rival Studio", "Owner Rival", "owner-view2@studio.vn");

        long roomA1 = createRoom(ownerA, "Botanical Room", "Bright natural windows", "Green Leaves", 10);
        long roomA2 = createRoom(ownerA, "Velvet Room", "Moody cinema lighting", "Deep Burgundy", 15);
        long roomB1 = createRoom(ownerB, "Rival Neon Room", "Private room", "Neon", 10);

        // Studio B creates an active Booking that must never leak into Studio A's Guest view
        createBooking(ownerB, "RivalSecretGuest", "Rival secret note", """
                [{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]""".formatted(roomB1));

        // Studio A: Guest #1 (Huy) booked at 10:00-10:10 in Botanical Room and starts shooting
        JsonNode b1 = createBooking(staffA, "Huy Private", "Internal staff memo", """
                [{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]""".formatted(roomA1));
        long s1Id = b1.path("sessions").get(0).path("id").asLong();
        mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(staffA))
                .andExpect(status().isOk());

        // Studio A: Guest #2 (Lan) chained booking Botanical Room 10:10-10:20 -> Velvet Room 10:20-10:35
        JsonNode b2 = createBooking(staffA, "Lan", "VIP Birthday Surprise", """
                [
                  {"roomId":%d,"scheduledStart":"10:10","durationMinutes":10},
                  {"roomId":%d,"scheduledStart":"10:20","durationMinutes":15}
                ]""".formatted(roomA1, roomA2));
        long b2Id = b2.path("booking").path("id").asLong();
        long b2s1Id = b2.path("sessions").get(0).path("id").asLong();

        String token = om.readTree(
                        mvc.perform(post("/api/board/bookings/" + b2Id + "/qr").cookie(staffA))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString())
                .path("token").asText();

        // Unknown token returns 404 with structured error code QR_LINK_NOT_FOUND
        mvc.perform(get("/api/guest/unknown-token-1234567890"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("QR_LINK_NOT_FOUND"));

        // Public GET /api/guest/{token} requires no cookie and returns anonymized multi-room itinerary
        clock.set(Instant.parse("2026-12-25T03:04:00Z")); // 10:04:00 GMT+7 (Huy has 6m left in Botanical)
        var viewRes = mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studioName").value("Sunny Photo Studio"))
                .andExpect(jsonPath("$.serverNow").value("2026-12-25T03:04:00Z"))
                .andExpect(jsonPath("$.booking.ticketNumber").value(2))
                .andExpect(jsonPath("$.booking.guestName").value("Lan"))
                .andExpect(jsonPath("$.booking.overallStatus").value("WAITING"))
                .andExpect(jsonPath("$.booking.activeSessionId").value(b2s1Id))
                .andExpect(jsonPath("$.booking.allSessionsFinished").value(false))
                .andExpect(jsonPath("$.booking.sessions.length()").value(2))
                .andExpect(jsonPath("$.booking.sessions[0].roomName").value("Botanical Room"))
                .andExpect(jsonPath("$.booking.sessions[0].roomDescription").value("Bright natural windows"))
                .andExpect(jsonPath("$.booking.sessions[0].roomBackdropTheme").value("Green Leaves"))
                .andExpect(jsonPath("$.booking.sessions[0].scheduledStart").value("10:10"))
                .andExpect(jsonPath("$.booking.sessions[0].scheduledEnd").value("10:20"))
                .andExpect(jsonPath("$.booking.sessions[0].queuePosition").value(1))
                .andExpect(jsonPath("$.booking.sessions[0].estimatedWaitMinutes").value(6))
                .andExpect(jsonPath("$.booking.sessions[1].roomName").value("Velvet Room"))
                .andExpect(jsonPath("$.booking.sessions[1].queuePosition").value(0))
                .andReturn();
        String rawJson = viewRes.getResponse().getContentAsString();
        assertFalse(rawJson.contains("Huy Private"), "Must never leak other Guests' names");
        assertFalse(rawJson.contains("VIP Birthday Surprise"), "Must never leak internal staffNote");
        assertFalse(rawJson.contains("RivalSecretGuest"), "Must never leak other Studios' Guests");
        assertFalse(rawJson.contains("Secret Rival Studio"), "Must never leak other Studios' names");
        assertFalse(rawJson.contains("Rival Neon Room"), "Must never leak other Studios' Rooms");

        // Finish Huy, start Lan's Session 1 at 10:10 GMT+7 -> ON_AIR
        clock.set(Instant.parse("2026-12-25T03:10:00Z"));
        mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staffA)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + b2s1Id + "/start").cookie(staffA)).andExpect(status().isOk());

        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("ON_AIR"))
                .andExpect(jsonPath("$.booking.sessions[0].status").value("ON_AIR"))
                .andExpect(jsonPath("$.booking.sessions[0].startedAt").value("2026-12-25T03:10:00Z"))
                .andExpect(jsonPath("$.booking.sessions[0].queuePosition").value(0));

        // Advance clock past 10m duration WITHOUT polling /api/board -> GET /api/guest/{token} sweeps ON_AIR -> REMIND!
        clock.set(Instant.parse("2026-12-25T03:20:05Z")); // 10:20:05 GMT+7
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("REMIND"))
                .andExpect(jsonPath("$.booking.sessions[0].status").value("REMIND"));
    }

    @Test
    void guestSurveyRatingAndClearableFeedbackPersistCleanly() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00 GMT+7

        Cookie owner = signUpStudio("Warm Portrait Studio", "Owner Warm", "owner-fb@studio.vn");
        Cookie staff = createAndLoginStaff(owner, "staff.fb1", "An Staff");
        long room1 = createRoom(owner, "Sun Room", "Bright", "Cream", 10);
        long room2 = createRoom(owner, "Moon Room", "Cozy", "Navy", 10);

        JsonNode created = createBooking(staff, "Minh", "", """
                [
                  {"roomId":%d,"scheduledStart":"10:00","durationMinutes":10},
                  {"roomId":%d,"scheduledStart":"10:10","durationMinutes":10}
                ]""".formatted(room1, room2));
        long bookingId = created.path("booking").path("id").asLong();
        long s1Id = created.path("sessions").get(0).path("id").asLong();
        long s2Id = created.path("sessions").get(1).path("id").asLong();

        String token = om.readTree(
                        mvc.perform(post("/api/board/bookings/" + bookingId + "/qr").cookie(staff))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString())
                .path("token").asText();

        // Save waiting survey profile, then edit/re-save cleanly
        mvc.perform(json(post("/api/guest/" + token + "/profile"),
                        """
                        {"profile":{"name":"Minh Anh","firstVisit":true,"source":"social_media","social":"Instagram"}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.survey.name").value("Minh Anh"))
                .andExpect(jsonPath("$.survey.firstVisit").value(true))
                .andExpect(jsonPath("$.survey.source").value("social_media"))
                .andExpect(jsonPath("$.survey.social").value("Instagram"))
                .andExpect(jsonPath("$.survey.submitted").value(true));

        mvc.perform(json(post("/api/guest/" + token + "/profile"),
                        """
                        {"profile":{"name":"Minh Anh","firstVisit":false,"source":"friends","social":""}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.survey.firstVisit").value(false))
                .andExpect(jsonPath("$.survey.source").value("friends"));

        // Finish only Session 1 -> allSessionsFinished must still be false
        mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(staff)).andExpect(status().isOk());
        clock.set(Instant.parse("2026-12-25T03:09:00Z"));
        mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staff)).andExpect(status().isOk());
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("WAITING"))
                .andExpect(jsonPath("$.booking.allSessionsFinished").value(false));

        // Finish Session 2 (final Session) -> allSessionsFinished flips to true
        mvc.perform(post("/api/board/sessions/" + s2Id + "/start").cookie(staff)).andExpect(status().isOk());
        clock.set(Instant.parse("2026-12-25T03:20:00Z"));
        mvc.perform(post("/api/board/sessions/" + s2Id + "/finish").cookie(staff)).andExpect(status().isOk());
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("DONE"))
                .andExpect(jsonPath("$.booking.allSessionsFinished").value(true));

        // Rating validation & persistence
        mvc.perform(json(post("/api/guest/" + token + "/rating"), """
                {"rating":"amazing"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RATING"));
        mvc.perform(json(post("/api/guest/" + token + "/rating"), """
                {"rating":"happy"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value("happy"));

        // Feedback submit, over-limit validation, and clean clearing to empty string
        mvc.perform(json(post("/api/guest/" + token + "/feedback"), """
                {"feedback":"Great lighting and lovely staff!"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback").value("Great lighting and lovely staff!"))
                .andExpect(jsonPath("$.feedbackSubmitted").value(true));

        String tooLong = "x".repeat(1001);
        mvc.perform(json(post("/api/guest/" + token + "/feedback"),
                        """
                        {"feedback":"%s"}""".formatted(tooLong)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FEEDBACK"));

        // Clearing feedback to empty string succeeds and persists
        mvc.perform(json(post("/api/guest/" + token + "/feedback"), """
                {"feedback":""}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback").value(""));

        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value("happy"))
                .andExpect(jsonPath("$.feedback").value(""))
                .andExpect(jsonPath("$.feedbackSubmitted").value(true));
    }

    @Test
    void threeHourExpiryRecalculatesOnMoveFinishCancelAndNoShowAndReturns410Gone() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 10:00:00 GMT+7

        Cookie owner = signUpStudio("Expiry Test Studio", "Owner Exp", "owner-exp@studio.vn");
        Cookie staff = createAndLoginStaff(owner, "staff.exp1", "Staff Exp");
        long room1 = createRoom(owner, "Studio A", "Desc", "White", 10);

        // --- Booking 1: move extends expiry, then finish aligns expiry to finishedAt + 3h ---
        JsonNode b1 = createBooking(staff, "Linh", "", """
                [{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]""".formatted(room1));
        long b1Id = b1.path("booking").path("id").asLong();
        long s1Id = b1.path("sessions").get(0).path("id").asLong();

        // Initially ends 10:10 GMT+7 -> expiresAt = 13:10 GMT+7 = 2026-12-25T06:10:00Z
        String token1 = om.readTree(
                        mvc.perform(post("/api/board/bookings/" + b1Id + "/qr").cookie(staff))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T06:10:00Z"))
                                .andReturn().getResponse().getContentAsString())
                .path("token").asText();

        // Move Session to 11:30-11:40 GMT+7 -> expiresAt MUST recalculate to 14:40 GMT+7 = 2026-12-25T07:40:00Z
        mvc.perform(json(post("/api/board/sessions/" + s1Id + "/move").cookie(staff),
                        """
                        {"roomId":%d,"scheduledStart":"11:30"}""".formatted(room1)))
                .andExpect(status().isOk());

        mvc.perform(get("/api/guest/" + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T07:40:00Z"));

        // Start & finish at 11:35:00 GMT+7 (04:35:00Z) -> expiresAt MUST recalculate to 14:35:00 GMT+7 (07:35:00Z)
        clock.set(Instant.parse("2026-12-25T04:30:00Z"));
        mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(staff)).andExpect(status().isOk());
        clock.set(Instant.parse("2026-12-25T04:35:00Z"));
        mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staff)).andExpect(status().isOk());

        mvc.perform(get("/api/guest/" + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T07:35:00Z"));

        // At exact expiresAt -> still 200 OK
        clock.set(Instant.parse("2026-12-25T07:35:00Z"));
        mvc.perform(get("/api/guest/" + token1)).andExpect(status().isOk());

        // 1 second after expiresAt -> 410 Gone (QR_LINK_EXPIRED) on GET and all POST mutations
        clock.set(Instant.parse("2026-12-25T07:35:01Z"));
        mvc.perform(get("/api/guest/" + token1))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("QR_LINK_EXPIRED"));
        mvc.perform(json(post("/api/guest/" + token1 + "/rating"), """
                {"rating":"happy"}"""))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("QR_LINK_EXPIRED"));
        mvc.perform(json(post("/api/guest/" + token1 + "/profile"), """
                {"profile":{"name":"Late"}}"""))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("QR_LINK_EXPIRED"));
        mvc.perform(json(post("/api/guest/" + token1 + "/feedback"), """
                {"feedback":"Late feedback"}"""))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("QR_LINK_EXPIRED"));

        // --- Booking 2: Cancel all Sessions recalculates expiresAt to cancelTime + 3h ---
        clock.set(Instant.parse("2026-12-25T05:00:00Z")); // 12:00 GMT+7
        JsonNode b2 = createBooking(staff, "Khoa", "", """
                [{"roomId":%d,"scheduledStart":"18:00","durationMinutes":10}]""".formatted(room1));
        long b2Id = b2.path("booking").path("id").asLong();
        long s2Id = b2.path("sessions").get(0).path("id").asLong();
        String token2 = om.readTree(
                        mvc.perform(post("/api/board/bookings/" + b2Id + "/qr").cookie(staff))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString())
                .path("token").asText();

        clock.set(Instant.parse("2026-12-25T05:10:00Z")); // 12:10 GMT+7 -> cancel sets expiresAt = 08:10:00Z
        mvc.perform(post("/api/board/sessions/" + s2Id + "/cancel").cookie(staff)).andExpect(status().isOk());
        mvc.perform(get("/api/guest/" + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T08:10:00Z"));

        // --- Booking 3: No-Show all Sessions recalculates expiresAt to noShowTime + 3h ---
        JsonNode b3 = createBooking(staff, "Trang", "", """
                [{"roomId":%d,"scheduledStart":"18:30","durationMinutes":10}]""".formatted(room1));
        long b3Id = b3.path("booking").path("id").asLong();
        long s3Id = b3.path("sessions").get(0).path("id").asLong();
        String token3 = om.readTree(
                        mvc.perform(post("/api/board/bookings/" + b3Id + "/qr").cookie(staff))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString())
                .path("token").asText();

        clock.set(Instant.parse("2026-12-25T05:20:00Z")); // 12:20 GMT+7 -> no-show sets expiresAt = 08:20:00Z
        mvc.perform(post("/api/board/sessions/" + s3Id + "/no-show").cookie(staff)).andExpect(status().isOk());
        mvc.perform(get("/api/guest/" + token3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresAt").value("2026-12-25T08:20:00Z"));

        clock.set(Instant.parse("2026-12-25T08:20:01Z"));
        mvc.perform(get("/api/guest/" + token3))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("QR_LINK_EXPIRED"));
    }

    @Test
    void delayedActiveBookingQrLinkNeverExpiresWhileSessionIsActiveAndExpiresThreeHoursAfterFinish() throws Exception {
        // 2026-12-26 09:50 GMT+7
        clock.set(Instant.parse("2026-12-26T02:50:00Z"));
        Cookie owner = signUpStudio("Delayed Queue Studio", "Owner Delay", "owner-delay@studio.vn");
        Cookie staff = createAndLoginStaff(owner, "staff.delay", "Delay Staff");
        long room = createRoom(owner, "Delay Room", "Studio room", "Beige", 10);

        // Booking scheduled 10:00-10:10 GMT+7 -> initial expiresAt = 13:10 GMT+7 (06:10:00Z)
        JsonNode created = createBooking(staff, "Ngọc", "", """
                [{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]""".formatted(room));
        long bookingId = created.path("booking").path("id").asLong();
        long sessionId = created.path("sessions").get(0).path("id").asLong();

        String token = om.readTree(
                        mvc.perform(post("/api/board/bookings/" + bookingId + "/qr").cookie(staff))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString())
                .path("token").asText();

        // Advance >3h past originally scheduled end (13:30 GMT+7 = 06:30:00Z) while still WAITING
        clock.set(Instant.parse("2026-12-26T06:30:00Z"));
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("WAITING"));
        // Guest survey submission also works while still active
        mvc.perform(json(post("/api/guest/" + token + "/profile"), """
                {"profile":{"firstVisit":true,"source":"walk_in"}}"""))
                .andExpect(status().isOk());

        // Start session at 13:35 GMT+7 (06:35:00Z) -> expiresAt updated to >= 13:35 + 10m + 3h = 16:45 GMT+7 (09:45:00Z)
        clock.set(Instant.parse("2026-12-26T06:35:00Z"));
        mvc.perform(post("/api/board/sessions/" + sessionId + "/start").cookie(staff))
                .andExpect(status().isOk());
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("ON_AIR"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-26T09:45:00Z"));

        // Even if ON_AIR/REMIND runs way past 3h (17:00 GMT+7 = 10:00:00Z), link still returns 200 OK while active
        clock.set(Instant.parse("2026-12-26T10:00:00Z"));
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("REMIND"));

        // Finish at 17:05 GMT+7 (10:05:00Z) -> expiresAt recalculated to 20:05 GMT+7 (13:05:00Z)
        clock.set(Instant.parse("2026-12-26T10:05:00Z"));
        mvc.perform(post("/api/board/sessions/" + sessionId + "/finish").cookie(staff))
                .andExpect(status().isOk());
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.overallStatus").value("DONE"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-26T13:05:00Z"));

        // 1 second past 3h after actual finish -> 410 Gone
        clock.set(Instant.parse("2026-12-26T13:05:01Z"));
        mvc.perform(get("/api/guest/" + token))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("QR_LINK_EXPIRED"));
    }
}
