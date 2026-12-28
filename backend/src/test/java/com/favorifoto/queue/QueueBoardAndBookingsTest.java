package com.favorifoto.queue;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
@Import(QueueBoardAndBookingsTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_board_bookings_test;DB_CLOSE_DELAY=-1"
})
class QueueBoardAndBookingsTest {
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

    private long createRoom(Cookie adminCookie, String name, int defaultDurationMinutes) throws Exception {
        var res = mvc.perform(json(post("/api/rooms").cookie(adminCookie),
                        """
                        {"name":"%s","description":"Desc %s","backdropTheme":"Theme","defaultDurationMinutes":%d}"""
                                .formatted(name, name, defaultDurationMinutes)))
                .andExpect(status().isCreated())
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString()).path("id").asLong();
    }

    @Test
    void singleRoomMultiRoundAndCrossRoomChainedBookingsWithConflictsAndRoomGuard() throws Exception {
        clock.set(Instant.parse("2026-12-25T03:00:00Z")); // 2026-12-25 10:00:00 GMT+7

        // Unauthenticated requests blocked
        mvc.perform(get("/api/board")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/board/bookings"), "{\"segments\":[]}")).andExpect(status().isUnauthorized());

        // Set up Studio A (Owner + Staff) and Studio B (Owner)
        Cookie ownerA = signUpStudio("Favori Studio A", "An Owner", "an@board-a.vn");
        Cookie ownerB = signUpStudio("Favori Studio B", "Binh Owner", "binh@board-b.vn");

        mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"staff.board.a","displayName":"Staff A","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated());
        Cookie staffA = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"staff.board.a","password":"secret1"}"""))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");

        long room1 = createRoom(ownerA, "Garden Room", 15);
        long room2 = createRoom(ownerA, "Retro Room", 10);
        long room3 = createRoom(ownerA, "Archived Loft", 10);
        // Archive room3 immediately while empty
        mvc.perform(post("/api/rooms/" + room3 + "/archive").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        // Initial board poll returns clean Operating Day, 2 active rooms (room3 excluded), 0 bookings/sessions
        var initialBoard = mvc.perform(get("/api/board").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(false))
                .andExpect(jsonPath("$.operatingDay.dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.operatingDay.openTime").value("09:00"))
                .andExpect(jsonPath("$.operatingDay.closeTime").value("21:00"))
                .andExpect(jsonPath("$.operatingDay.nextTicketNumber").value(1))
                .andExpect(jsonPath("$.rooms.length()").value(2))
                .andExpect(jsonPath("$.bookings.length()").value(0))
                .andExpect(jsonPath("$.sessions.length()").value(0))
                .andExpect(jsonPath("$.serverNow").value("2026-12-25T03:00:00Z"))
                .andReturn();
        long rev0 = om.readTree(initialBoard.getResponse().getContentAsString()).path("revision").asLong();

        // Delta poll with current revision returns unchanged=true + serverNow
        mvc.perform(get("/api/board").param("since", String.valueOf(rev0)).cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(true))
                .andExpect(jsonPath("$.revision").value(rev0))
                .andExpect(jsonPath("$.serverNow").value("2026-12-25T03:00:00Z"));

        // 1) Single-room multi-round booking: 2 consecutive 15-min sessions in Room 1 under ONE Booking (#1)
        var book1Res = mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Lan",
                          "staffNote": "Birthday props",
                          "segments": [
                            {"roomId": %d, "scheduledStart": "10:00", "durationMinutes": 15},
                            {"roomId": %d, "scheduledStart": "10:15", "durationMinutes": 15}
                          ]
                        }""".formatted(room1, room1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.booking.ticketNumber").value(1))
                .andExpect(jsonPath("$.booking.guestName").value("Lan"))
                .andExpect(jsonPath("$.booking.staffNote").value("Birthday props"))
                .andExpect(jsonPath("$.sessions.length()").value(2))
                .andExpect(jsonPath("$.sessions[0].sequenceOrder").value(1))
                .andExpect(jsonPath("$.sessions[0].scheduledStart").value("10:00"))
                .andExpect(jsonPath("$.sessions[0].scheduledEnd").value("10:15"))
                .andExpect(jsonPath("$.sessions[0].status").value("WAITING"))
                .andExpect(jsonPath("$.sessions[1].sequenceOrder").value(2))
                .andExpect(jsonPath("$.sessions[1].scheduledStart").value("10:15"))
                .andExpect(jsonPath("$.sessions[1].scheduledEnd").value("10:30"))
                .andExpect(jsonPath("$.board.operatingDay.nextTicketNumber").value(2))
                .andExpect(jsonPath("$.board.bookings.length()").value(1))
                .andExpect(jsonPath("$.board.sessions.length()").value(2))
                .andExpect(jsonPath("$.serverNow").value("2026-12-25T03:00:00Z"))
                .andReturn();
        long rev1 = om.readTree(book1Res.getResponse().getContentAsString()).path("revision").asLong();

        // Delta poll with stale rev0 now returns full board; with rev1 returns unchanged
        mvc.perform(get("/api/board").param("since", String.valueOf(rev0)).cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(false))
                .andExpect(jsonPath("$.bookings.length()").value(1))
                .andExpect(jsonPath("$.sessions.length()").value(2));
        mvc.perform(get("/api/board").param("since", String.valueOf(rev1)).cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(true));

        // 2) Cross-room chained booking: Room 1 (10:30-10:40) -> Room 2 (10:40-10:55) under ONE Booking (#2)
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Huy",
                          "segments": [
                            {"roomId": %d, "scheduledStart": "10:30", "durationMinutes": 10},
                            {"roomId": %d, "scheduledStart": "10:40", "durationMinutes": 15}
                          ]
                        }""".formatted(room1, room2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.booking.ticketNumber").value(2))
                .andExpect(jsonPath("$.sessions.length()").value(2))
                .andExpect(jsonPath("$.sessions[0].roomId").value(room1))
                .andExpect(jsonPath("$.sessions[0].sequenceOrder").value(1))
                .andExpect(jsonPath("$.sessions[0].scheduledStart").value("10:30"))
                .andExpect(jsonPath("$.sessions[1].roomId").value(room2))
                .andExpect(jsonPath("$.sessions[1].sequenceOrder").value(2))
                .andExpect(jsonPath("$.sessions[1].scheduledStart").value("10:40"))
                .andExpect(jsonPath("$.sessions[1].scheduledEnd").value("10:55"))
                .andExpect(jsonPath("$.board.operatingDay.nextTicketNumber").value(3));

        // 3) Room overlap rejection (409 SLOT_CONFLICT) — including atomic rollback on 2nd segment conflict
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Overlap Room",
                          "segments": [
                            {"roomId": %d, "scheduledStart": "10:10", "durationMinutes": 10}
                          ]
                        }""".formatted(room1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_CONFLICT"));

        // Segment 1 free in Room 1 (11:00-11:10), Segment 2 conflicts in Room 2 (10:50-11:00 overlaps 10:40-10:55)
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Partial Conflict",
                          "segments": [
                            {"roomId": %d, "scheduledStart": "11:00", "durationMinutes": 10},
                            {"roomId": %d, "scheduledStart": "10:50", "durationMinutes": 10}
                          ]
                        }""".formatted(room1, room2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_CONFLICT"));

        // Verify atomic rollback: still only 2 bookings and nextTicketNumber still 3
        mvc.perform(get("/api/board").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookings.length()").value(2))
                .andExpect(jsonPath("$.operatingDay.nextTicketNumber").value(3));

        // 4) Same-Booking overlap rejection (409 BOOKING_OVERLAP)
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Self Overlap",
                          "segments": [
                            {"roomId": %d, "scheduledStart": "12:00", "durationMinutes": 15},
                            {"roomId": %d, "scheduledStart": "12:10", "durationMinutes": 10}
                          ]
                        }""".formatted(room1, room2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_OVERLAP"));

        // 5) Out-of-hours rejection (400 OUTSIDE_OPERATING_HOURS)
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Too Early",
                          "segments": [{"roomId": %d, "scheduledStart": "08:55", "durationMinutes": 10}]
                        }""".formatted(room1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OUTSIDE_OPERATING_HOURS"));

        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Past Close",
                          "segments": [{"roomId": %d, "scheduledStart": "20:55", "durationMinutes": 10}]
                        }""".formatted(room1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OUTSIDE_OPERATING_HOURS"));

        // Malformed start rejected (any whole minute is allowed, see GuestBookingTest)
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Bad Step",
                          "segments": [{"roomId": %d, "scheduledStart": "12:60", "durationMinutes": 10}]
                        }""".formatted(room1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIME_FORMAT"));

        // Archived room booking rejected (409 ROOM_ARCHIVED)
        mvc.perform(json(post("/api/board/bookings").cookie(staffA),
                        """
                        {
                          "guestName": "Archived Target",
                          "segments": [{"roomId": %d, "scheduledStart": "12:00", "durationMinutes": 10}]
                        }""".formatted(room3)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_ARCHIVED"));

        // 6) Real RoomSessionGuard enforcement on Room archive & delete
        mvc.perform(post("/api/rooms/" + room1 + "/archive").cookie(ownerA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_HAS_ACTIVE_SESSIONS"));

        mvc.perform(delete("/api/rooms/" + room1).cookie(ownerA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_HAS_HISTORICAL_SESSIONS"));

        // 7) Cross-studio isolation: Studio B sees 0 rooms/bookings/sessions and cannot book Studio A's Room
        mvc.perform(get("/api/board").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(0))
                .andExpect(jsonPath("$.bookings.length()").value(0))
                .andExpect(jsonPath("$.sessions.length()").value(0));

        mvc.perform(json(post("/api/board/bookings").cookie(ownerB),
                        """
                        {
                          "guestName": "Cross Studio Attack",
                          "segments": [{"roomId": %d, "scheduledStart": "14:00", "durationMinutes": 10}]
                        }""".formatted(room1)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));

        // 8) Midnight GMT+7 rollover: next day starts at ticket #1, Room 1 has no active sessions today so archive succeeds,
        //    but delete is STILL blocked because historical sessions exist!
        clock.advance(Duration.ofHours(15)); // 2026-12-26 01:00:00 GMT+7 (past 12h session TTL -> fresh login next day)
        Cookie ownerANextDay = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"an@board-a.vn","password":"password123"}"""))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");

        mvc.perform(get("/api/board").cookie(ownerANextDay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operatingDay.dayDate").value("2026-12-26"))
                .andExpect(jsonPath("$.operatingDay.nextTicketNumber").value(1))
                .andExpect(jsonPath("$.bookings.length()").value(0))
                .andExpect(jsonPath("$.sessions.length()").value(0));

        mvc.perform(post("/api/rooms/" + room1 + "/archive").cookie(ownerANextDay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(delete("/api/rooms/" + room1).cookie(ownerANextDay))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_HAS_HISTORICAL_SESSIONS"));
    }
}
