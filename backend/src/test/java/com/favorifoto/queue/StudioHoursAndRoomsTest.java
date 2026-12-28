package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.service.RoomSessionGuard;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
@Import(StudioHoursAndRoomsTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_hours_rooms_test;DB_CLOSE_DELAY=-1"
})
class StudioHoursAndRoomsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired MutableClock clock;
    @Autowired StubRoomSessionGuard sessionGuard;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            // 2026-12-25T23:59:50+07:00 (10 seconds before GMT+7 midnight rollover)
            return new MutableClock(Instant.parse("2026-12-25T16:59:50Z"), ClockConfig.STUDIO_ZONE);
        }

        @Bean
        @Primary
        StubRoomSessionGuard stubRoomSessionGuard() {
            return new StubRoomSessionGuard();
        }
    }

    static class StubRoomSessionGuard implements RoomSessionGuard {
        final Set<Long> activeTodayRoomIds = ConcurrentHashMap.newKeySet();
        final Set<Long> historicalRoomIds = ConcurrentHashMap.newKeySet();

        @Override
        public boolean hasActiveSessionsToday(long studioId, long roomId, LocalDate today) {
            return activeTodayRoomIds.contains(roomId);
        }

        @Override
        public boolean hasHistoricalSessions(long studioId, long roomId) {
            return historicalRoomIds.contains(roomId);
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

    @Test
    void studioSettingsAndLazyGmt7MidnightOperatingDayRollover() throws Exception {
        clock.set(Instant.parse("2026-12-25T16:59:50Z")); // 2026-12-25 23:59:50 GMT+7

        // Unauthenticated blocked
        mvc.perform(get("/api/studio/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/operating-day/today")).andExpect(status().isUnauthorized());

        Cookie ownerA = signUpStudio("Studio Sunshine", "An Owner", "an@sunshine.vn");
        Cookie ownerB = signUpStudio("Studio Moon", "Binh Owner", "binh@moon.vn");

        // Create a Staff account in Studio A to verify RBAC
        mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"staff.sunshine","displayName":"Staff Sun","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated());
        Cookie staffA = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"staff.sunshine","password":"secret1"}"""))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");

        // Fresh studio defaults: 09:00-21:00 and clean OperatingDay on 2026-12-25 GMT+7 starting at ticket #1
        mvc.perform(get("/api/studio/settings").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Studio Sunshine"))
                .andExpect(jsonPath("$.defaultOpenTime").value("09:00"))
                .andExpect(jsonPath("$.defaultCloseTime").value("21:00"));

        var day1Res = mvc.perform(get("/api/operating-day/today").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.openTime").value("09:00"))
                .andExpect(jsonPath("$.closeTime").value("21:00"))
                .andExpect(jsonPath("$.nextTicketNumber").value(1))
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.serverNow").isNotEmpty())
                .andReturn();
        long day1Id = om.readTree(day1Res.getResponse().getContentAsString()).path("id").asLong();

        // Staff cannot PATCH studio settings (403)
        mvc.perform(json(patch("/api/studio/settings").cookie(staffA),
                        """
                        {"defaultOpenTime":"08:30","defaultCloseTime":"22:00"}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Validation errors: open >= close, non-5-minute alignment, bad format
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA),
                        """
                        {"defaultOpenTime":"21:00","defaultCloseTime":"09:00"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATING_HOURS"));

        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA),
                        """
                        {"defaultOpenTime":"08:03","defaultCloseTime":"20:00"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATING_HOURS"));

        // Owner Admin updates operating hours -> updates studio defaults AND today's OperatingDay
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA),
                        """
                        {"name":"Studio Sunshine Q1","defaultOpenTime":"08:30","defaultCloseTime":"22:00"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Studio Sunshine Q1"))
                .andExpect(jsonPath("$.defaultOpenTime").value("08:30"))
                .andExpect(jsonPath("$.defaultCloseTime").value("22:00"));

        mvc.perform(get("/api/operating-day/today").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(day1Id))
                .andExpect(jsonPath("$.dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.openTime").value("08:30"))
                .andExpect(jsonPath("$.closeTime").value("22:00"));

        // Studio B remains unaffected (strict tenant isolation)
        mvc.perform(get("/api/operating-day/today").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.openTime").value("09:00"))
                .andExpect(jsonPath("$.closeTime").value("21:00"));

        // Advance Clock by 15 seconds across 00:00 GMT+7 -> 2026-12-26 00:00:05 GMT+7
        clock.advance(Duration.ofSeconds(15));

        var day2Res = mvc.perform(get("/api/operating-day/today").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-26"))
                .andExpect(jsonPath("$.openTime").value("08:30"))
                .andExpect(jsonPath("$.closeTime").value("22:00"))
                .andExpect(jsonPath("$.nextTicketNumber").value(1))
                .andExpect(jsonPath("$.revision").value(0))
                .andReturn();
        long day2Id = om.readTree(day2Res.getResponse().getContentAsString()).path("id").asLong();
        assertNotEquals(day1Id, day2Id, "Midnight GMT+7 rollover must create a distinct OperatingDay row");
    }

    @Test
    void flatRoomsCrudArchiveRestoreDeleteAndTenantIsolation() throws Exception {
        sessionGuard.activeTodayRoomIds.clear();
        sessionGuard.historicalRoomIds.clear();

        mvc.perform(get("/api/rooms")).andExpect(status().isUnauthorized());

        Cookie ownerA = signUpStudio("Alpha Photo", "Alice", "alice@alpha-rooms.vn");
        Cookie ownerB = signUpStudio("Beta Photo", "Bob", "bob@beta-rooms.vn");

        // Create Co-Admin and Staff in Studio A
        mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"co.alpha.rooms","displayName":"Co Alpha","role":"CO_ADMIN","password":"password123"}"""))
                .andExpect(status().isCreated());
        mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"staff.alpha.rooms","displayName":"Staff Alpha","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated());

        Cookie coAdminA = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"co.alpha.rooms","password":"password123"}"""))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("favori_session");
        Cookie staffA = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"staff.alpha.rooms","password":"secret1"}"""))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("favori_session");

        // Fresh studio starts clean with ZERO rooms (no demo data!)
        mvc.perform(get("/api/rooms").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(0));

        // Staff cannot create rooms
        mvc.perform(json(post("/api/rooms").cookie(staffA),
                        """
                        {"name":"Rogue Room","defaultDurationMinutes":10}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Validation errors on room creation
        mvc.perform(json(post("/api/rooms").cookie(ownerA),
                        """
                        {"name":"   ","defaultDurationMinutes":10}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROOM_NAME_REQUIRED"));

        mvc.perform(json(post("/api/rooms").cookie(ownerA),
                        """
                        {"name":"Garden Room","defaultDurationMinutes":4}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DURATION"));

        // Owner Admin creates Room 1; Co-Admin creates Room 2
        var room1Res = mvc.perform(json(post("/api/rooms").cookie(ownerA),
                        """
                        {"name":"Garden Room","description":"Natural light corner","backdropTheme":"Botanical Green","defaultDurationMinutes":15}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Garden Room"))
                .andExpect(jsonPath("$.description").value("Natural light corner"))
                .andExpect(jsonPath("$.backdropTheme").value("Botanical Green"))
                .andExpect(jsonPath("$.defaultDurationMinutes").value(15))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.displayOrder").value(0))
                .andReturn();
        long room1Id = om.readTree(room1Res.getResponse().getContentAsString()).path("id").asLong();

        var room2Res = mvc.perform(json(post("/api/rooms").cookie(coAdminA),
                        """
                        {"name":"Retro Studio","backdropTheme":"Warm Beige"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.defaultDurationMinutes").value(10))
                .andExpect(jsonPath("$.displayOrder").value(1))
                .andReturn();
        long room2Id = om.readTree(room2Res.getResponse().getContentAsString()).path("id").asLong();

        // Staff can read rooms
        mvc.perform(get("/api/rooms").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(2))
                .andExpect(jsonPath("$.rooms[0].id").value(room1Id))
                .andExpect(jsonPath("$.rooms[1].id").value(room2Id));

        // Edit room metadata
        mvc.perform(json(patch("/api/rooms/" + room1Id).cookie(coAdminA),
                        """
                        {"name":"Sunlit Garden","defaultDurationMinutes":20,"backdropTheme":"Olive & Linen"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Sunlit Garden"))
                .andExpect(jsonPath("$.defaultDurationMinutes").value(20))
                .andExpect(jsonPath("$.backdropTheme").value("Olive & Linen"));

        // Reorder rooms: [room2Id, room1Id]
        mvc.perform(json(post("/api/rooms/reorder").cookie(ownerA),
                        """
                        {"roomIds":[%d,%d]}""".formatted(room2Id, room1Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].id").value(room2Id))
                .andExpect(jsonPath("$.rooms[0].displayOrder").value(0))
                .andExpect(jsonPath("$.rooms[1].id").value(room1Id))
                .andExpect(jsonPath("$.rooms[1].displayOrder").value(1));

        // Strict cross-tenant isolation: Studio B cannot see or touch Studio A's rooms
        mvc.perform(get("/api/rooms").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(0));
        mvc.perform(json(patch("/api/rooms/" + room1Id).cookie(ownerB),
                        """
                        {"name":"Hijacked"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
        mvc.perform(post("/api/rooms/" + room1Id + "/archive").cookie(ownerB))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/rooms/" + room1Id + "/restore").cookie(ownerB))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/rooms/" + room1Id).cookie(ownerB))
                .andExpect(status().isNotFound());

        // Archive blocked when active sessions exist today (409 ROOM_HAS_ACTIVE_SESSIONS)
        sessionGuard.activeTodayRoomIds.add(room1Id);
        mvc.perform(post("/api/rooms/" + room1Id + "/archive").cookie(ownerA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_HAS_ACTIVE_SESSIONS"));

        // Once active sessions clear, archive succeeds; activeOnly=true hides it
        sessionGuard.activeTodayRoomIds.remove(room1Id);
        mvc.perform(post("/api/rooms/" + room1Id + "/archive").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/rooms?activeOnly=true").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(1))
                .andExpect(jsonPath("$.rooms[0].id").value(room2Id));

        // Restore reactivates the room
        mvc.perform(post("/api/rooms/" + room1Id + "/restore").cookie(coAdminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        // Delete blocked when historical sessions exist (409 ROOM_HAS_HISTORICAL_SESSIONS)
        sessionGuard.historicalRoomIds.add(room1Id);
        mvc.perform(delete("/api/rooms/" + room1Id).cookie(ownerA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_HAS_HISTORICAL_SESSIONS"));

        // Delete succeeds when zero historical sessions exist
        mvc.perform(delete("/api/rooms/" + room2Id).cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        mvc.perform(get("/api/rooms").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(1))
                .andExpect(jsonPath("$.rooms[0].id").value(room1Id));
    }
}
