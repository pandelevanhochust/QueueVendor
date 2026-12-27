package com.favorifoto.queue;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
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
@Import(GuestsReportsTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_guests_reports_test;DB_CLOSE_DELAY=-1"
})
class GuestsReportsTest {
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

    private long createTeamAccount(Cookie adminCookie, String loginId, String displayName, String role, String password)
            throws Exception {
        var res = mvc.perform(json(post("/api/team/accounts").cookie(adminCookie),
                        """
                        {"loginId":"%s","displayName":"%s","role":"%s","password":"%s"}"""
                                .formatted(loginId, displayName, role, password)))
                .andExpect(status().isCreated())
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString()).path("id").asLong();
    }

    private Cookie login(String loginId, String password) throws Exception {
        return mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"%s","password":"%s"}""".formatted(loginId, password)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie("favori_session");
    }

    private long createRoom(Cookie adminCookie, String name, String backdrop, int durationMinutes) throws Exception {
        var res = mvc.perform(json(post("/api/rooms").cookie(adminCookie),
                        """
                        {"name":"%s","description":"Desc %s","backdropTheme":"%s","defaultDurationMinutes":%d}"""
                                .formatted(name, name, backdrop, durationMinutes)))
                .andExpect(status().isCreated())
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString()).path("id").asLong();
    }

    private JsonNode createBooking(Cookie cookie, String guestName, String staffNote, String segmentsJson)
            throws Exception {
        var res = mvc.perform(json(post("/api/board/bookings").cookie(cookie),
                        """
                        {"guestName":%s,"staffNote":%s,"segments":%s}"""
                                .formatted(
                                        om.writeValueAsString(guestName),
                                        om.writeValueAsString(staffNote),
                                        segmentsJson)))
                .andExpect(status().isCreated())
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString());
    }

    private String issueQrToken(Cookie cookie, long bookingId) throws Exception {
        var res = mvc.perform(post("/api/board/bookings/" + bookingId + "/qr").cookie(cookie))
                .andReturn();
        return om.readTree(res.getResponse().getContentAsString()).path("token").asText();
    }

    @Test
    void guestsDirectory_enforcesRoleDateScope_unifiedPerBooking_searchRating_andStudioIsolation() throws Exception {
        // Day 1: 2026-12-25 10:00 GMT+7
        clock.set(Instant.parse("2026-12-25T03:00:00Z"));

        Cookie ownerA = signUpStudio("Favori Garden", "Minh Anh", "owner-dir-a@favori.vn");
        createTeamAccount(ownerA, "coadmin.dir.a", "Linh CoAdmin", "CO_ADMIN", "password123");
        createTeamAccount(ownerA, "staff.dir.a", "Mia Staff", "STAFF", "staff123");
        Cookie coAdminA = login("coadmin.dir.a", "password123");
        Cookie staffA = login("staff.dir.a", "staff123");

        long room1 = createRoom(ownerA, "Phòng Vườn", "Xanh lá", 10);
        long room2 = createRoom(ownerA, "Phòng Retro", "Film 90s", 15);

        // Day 1 chained 2-room booking for Lan (should produce ONE unified record, never 2 duplicates!)
        JsonNode b1 = createBooking(
                staffA,
                "Lan Nguyễn",
                "Sinh nhật bạn thân",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:00\",\"durationMinutes\":10},{\"roomId\":%d,\"scheduledStart\":\"10:10\",\"durationMinutes\":15}]"
                        .formatted(room1, room2));
        long b1Id = b1.path("booking").path("id").asLong();
        long s1Id = b1.path("sessions").get(0).path("id").asLong();
        long s2Id = b1.path("sessions").get(1).path("id").asLong();

        // Issue QR, submit survey, finish both sessions, then rate happy + feedback
        String token1 = issueQrToken(staffA, b1Id);
        mvc.perform(json(post("/api/guest/" + token1 + "/profile"),
                        """
                        {"firstVisit":true,"source":"social_media","social":"Instagram"}"""))
                .andExpect(status().isOk());

        mvc.perform(post("/api/board/sessions/" + s1Id + "/start").cookie(staffA)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + s1Id + "/finish").cookie(staffA)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + s2Id + "/start").cookie(staffA)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + s2Id + "/finish").cookie(staffA)).andExpect(status().isOk());

        mvc.perform(json(post("/api/guest/" + token1 + "/rating"), """
                        {"rating":"happy"}"""))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + token1 + "/feedback"), """
                        {"feedback":"Ánh sáng siêu đẹp, nhân viên nhiệt tình!"}"""))
                .andExpect(status().isOk());

        // Archive room2 after Day 1 sessions are finished — historical record must still preserve room2 with archived=true
        mvc.perform(post("/api/rooms/" + room2 + "/archive").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        // Create Studio B on Day 1 to prove strict tenant isolation
        Cookie ownerB = signUpStudio("Other Studio B", "Bao", "owner-dir-b@other.vn");
        long roomB = createRoom(ownerB, "Room B", "White", 10);
        createBooking(
                ownerB,
                "Secret Studio B Guest",
                "Private B note",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:00\",\"durationMinutes\":10}]".formatted(roomB));

        // Rollover to Day 2: 2026-12-26 11:00 GMT+7 (re-login after 12h session expiry)
        clock.set(Instant.parse("2026-12-26T04:00:00Z"));
        ownerA = login("owner-dir-a@favori.vn", "password123");
        coAdminA = login("coadmin.dir.a", "password123");
        staffA = login("staff.dir.a", "staff123");

        JsonNode b2 = createBooking(
                staffA,
                "Huy Trần",
                "Mang theo mèo",
                "[{\"roomId\":%d,\"scheduledStart\":\"11:00\",\"durationMinutes\":10}]".formatted(room1));
        long b2Id = b2.path("booking").path("id").asLong();

        // 1. Unauthenticated rejected with 401
        mvc.perform(get("/api/guests"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        // 2. STAFF defaults to today (2026-12-26) and sees ONLY today's Booking (Huy Trần), never Day 1 or Studio B
        mvc.perform(get("/api/guests").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-12-26"))
                .andExpect(jsonPath("$.to").value("2026-12-26"))
                .andExpect(jsonPath("$.guests", hasSize(1)))
                .andExpect(jsonPath("$.guests[0].bookingId").value(b2Id))
                .andExpect(jsonPath("$.guests[0].guestName").value("Huy Trần"))
                .andExpect(jsonPath("$.guests[0].hasQrLink").value(false));

        // 3. STAFF explicitly requesting non-today date is forbidden (403)
        mvc.perform(get("/api/guests?from=2026-12-25&to=2026-12-26").cookie(staffA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // 4. CO_ADMIN & OWNER_ADMIN can query multi-day [2026-12-25, 2026-12-26]:
        //    2 unified records (Huy on Day 2, Lan on Day 1), zero duplicates, archived room flagged, Studio B excluded
        mvc.perform(get("/api/guests?from=2026-12-25&to=2026-12-26").cookie(coAdminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.guests", hasSize(2)))
                .andExpect(jsonPath("$.guests[0].bookingId").value(b2Id))
                .andExpect(jsonPath("$.guests[0].dayDate").value("2026-12-26"))
                .andExpect(jsonPath("$.guests[1].bookingId").value(b1Id))
                .andExpect(jsonPath("$.guests[1].dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.guests[1].ticketNumber").value(1))
                .andExpect(jsonPath("$.guests[1].guestName").value("Lan Nguyễn"))
                .andExpect(jsonPath("$.guests[1].staffNote").value("Sinh nhật bạn thân"))
                .andExpect(jsonPath("$.guests[1].hasQrLink").value(true))
                .andExpect(jsonPath("$.guests[1].firstVisit").value(true))
                .andExpect(jsonPath("$.guests[1].source").value("social_media"))
                .andExpect(jsonPath("$.guests[1].social").value("Instagram"))
                .andExpect(jsonPath("$.guests[1].rating").value("happy"))
                .andExpect(jsonPath("$.guests[1].feedback").value("Ánh sáng siêu đẹp, nhân viên nhiệt tình!"))
                .andExpect(jsonPath("$.guests[1].roomsVisited", hasSize(2)))
                .andExpect(jsonPath("$.guests[1].roomsVisited[0].name").value("Phòng Vườn"))
                .andExpect(jsonPath("$.guests[1].roomsVisited[0].archived").value(false))
                .andExpect(jsonPath("$.guests[1].roomsVisited[1].name").value("Phòng Retro"))
                .andExpect(jsonPath("$.guests[1].roomsVisited[1].archived").value(true))
                .andExpect(jsonPath("$.guests[1].sessionStatuses", hasSize(2)))
                .andExpect(jsonPath("$.guests[1].sessionStatuses[0]").value("DONE"))
                .andExpect(jsonPath("$.guests[1].sessionStatuses[1]").value("DONE"))
                .andExpect(content().string(not(containsString("Secret Studio B Guest"))));

        // 5. Search q= & rating= filters
        mvc.perform(get("/api/guests?from=2026-12-25&to=2026-12-26&rating=happy").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guests", hasSize(1)))
                .andExpect(jsonPath("$.guests[0].bookingId").value(b1Id));

        mvc.perform(get("/api/guests?from=2026-12-25&to=2026-12-26&rating=unrated").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guests", hasSize(1)))
                .andExpect(jsonPath("$.guests[0].bookingId").value(b2Id));

        mvc.perform(get("/api/guests?from=2026-12-25&to=2026-12-26&q=nhiệt tình").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guests", hasSize(1)))
                .andExpect(jsonPath("$.guests[0].bookingId").value(b1Id));

        // 6. Invalid date range returns 400 INVALID_DATE_RANGE
        mvc.perform(get("/api/guests?from=2026-12-27&to=2026-12-25").cookie(ownerA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
    }

    @Test
    void dailyReports_aggregatesBookingsSessionsArchivedRoomsRatingsSourcesShifts_andEnforcesAdminRbacAndIsolation()
            throws Exception {
        // Day 1: 2026-12-20 09:00 GMT+7
        clock.set(Instant.parse("2026-12-20T02:00:00Z"));

        Cookie owner = signUpStudio("Favori Reports Studio", "An Owner", "owner-rep@favori.vn");
        createTeamAccount(owner, "coadmin.rep", "Binh CoAdmin", "CO_ADMIN", "password123");
        long staffId = createTeamAccount(owner, "staff.rep", "Chi Staff", "STAFF", "staff123");
        Cookie coAdmin = login("coadmin.rep", "password123");
        Cookie staff = login("staff.rep", "staff123");

        long activeRoom = createRoom(owner, "Garden Main", "Botanical", 10);
        long retiredRoom = createRoom(owner, "Vintage Corner", "Sepia", 15);

        // Staff clocks IN at 09:00 GMT+7 on Day 1
        mvc.perform(json(post("/api/shifts").cookie(staff), """
                        {"action":"IN"}"""))
                .andExpect(status().isOk());

        // Booking 1 (chained across activeRoom + retiredRoom -> both DONE, rated happy, source social_media / TikTok)
        JsonNode b1 = createBooking(
                staff,
                "Khách Một",
                "",
                "[{\"roomId\":%d,\"scheduledStart\":\"09:00\",\"durationMinutes\":10},{\"roomId\":%d,\"scheduledStart\":\"09:10\",\"durationMinutes\":15}]"
                        .formatted(activeRoom, retiredRoom));
        long b1Id = b1.path("booking").path("id").asLong();
        long b1s1 = b1.path("sessions").get(0).path("id").asLong();
        long b1s2 = b1.path("sessions").get(1).path("id").asLong();
        String t1 = issueQrToken(staff, b1Id);
        mvc.perform(json(post("/api/guest/" + t1 + "/profile"),
                        """
                        {"firstVisit":true,"source":"social_media","social":"TikTok"}"""))
                .andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + b1s1 + "/start").cookie(staff)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + b1s1 + "/finish").cookie(staff)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + b1s2 + "/start").cookie(staff)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + b1s2 + "/finish").cookie(staff)).andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + t1 + "/rating"), """
                        {"rating":"happy"}"""))
                .andExpect(status().isOk());

        // Booking 2 (canceled) & Booking 3 (no-show) on Day 1
        JsonNode b2 = createBooking(
                staff,
                "Khách Hủy",
                "",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:00\",\"durationMinutes\":10}]".formatted(activeRoom));
        long b2s1 = b2.path("sessions").get(0).path("id").asLong();
        mvc.perform(post("/api/board/sessions/" + b2s1 + "/cancel").cookie(staff)).andExpect(status().isOk());

        JsonNode b3 = createBooking(
                staff,
                "Khách Không Đến",
                "",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:30\",\"durationMinutes\":10}]".formatted(activeRoom));
        long b3s1 = b3.path("sessions").get(0).path("id").asLong();
        mvc.perform(post("/api/board/sessions/" + b3s1 + "/no-show").cookie(staff)).andExpect(status().isOk());

        // Archive retiredRoom now that Day 1 sessions are finished — report MUST still preserve its utilization!
        mvc.perform(post("/api/rooms/" + retiredRoom + "/archive").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        // Staff clocks OUT at 12:30 GMT+7 on Day 1 -> 210 minutes (3.5 hours)
        clock.advance(Duration.ofMinutes(210));
        mvc.perform(json(post("/api/shifts").cookie(staff), """
                        {"action":"OUT"}"""))
                .andExpect(status().isOk());

        // Studio B isolation check
        Cookie otherOwner = signUpStudio("Studio Z", "Zed", "zed-rep@other.vn");
        long roomZ = createRoom(otherOwner, "Z Room", "Black", 10);
        createBooking(
                otherOwner,
                "Studio Z Guest",
                "",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:00\",\"durationMinutes\":10}]".formatted(roomZ));

        // Rollover to Day 2: 2026-12-21 10:00 GMT+7
        clock.set(Instant.parse("2026-12-21T03:00:00Z"));
        owner = login("owner-rep@favori.vn", "password123");
        coAdmin = login("coadmin.rep", "password123");
        staff = login("staff.rep", "staff123");

        // Staff clocks IN at 10:00 GMT+7 on Day 2 (still on duty at 10:30 -> +30 min = 240 min total / 4.0h)
        mvc.perform(json(post("/api/shifts").cookie(staff), """
                        {"action":"IN"}"""))
                .andExpect(status().isOk());

        // Day 2: 1 session ON_AIR (started at 10:00 for 10m -> at 10:30 server derives REMIND!) and 1 WAITING
        JsonNode b4 = createBooking(
                staff,
                "Khách Quá Giờ",
                "",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:00\",\"durationMinutes\":10}]".formatted(activeRoom));
        long b4s1 = b4.path("sessions").get(0).path("id").asLong();
        mvc.perform(post("/api/board/sessions/" + b4s1 + "/start").cookie(staff)).andExpect(status().isOk());

        createBooking(
                staff,
                "Khách Chờ",
                "",
                "[{\"roomId\":%d,\"scheduledStart\":\"11:00\",\"durationMinutes\":10}]".formatted(activeRoom));

        // Advance 30 minutes to 10:30 GMT+7 on Day 2
        clock.advance(Duration.ofMinutes(30));

        // RBAC: STAFF is forbidden (403); unauthenticated is 401
        mvc.perform(get("/api/admin/reports"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        mvc.perform(get("/api/admin/reports?from=2026-12-20&to=2026-12-21").cookie(staff))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/admin/reports/export.csv?from=2026-12-20&to=2026-12-21").cookie(staff))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Invalid range -> 400 INVALID_DATE_RANGE
        mvc.perform(get("/api/admin/reports?from=2026-12-22&to=2026-12-20").cookie(owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));

        // CO_ADMIN & OWNER_ADMIN receive full accurate multi-day aggregation
        var repRes = mvc.perform(get("/api/admin/reports?from=2026-12-20&to=2026-12-21").cookie(coAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookings.total").value(5))
                .andExpect(jsonPath("$.bookings.withQrLink").value(1))
                .andExpect(jsonPath("$.bookings.multiSession").value(1))
                .andExpect(jsonPath("$.sessions.total").value(6))
                .andExpect(jsonPath("$.sessions.done").value(2))
                .andExpect(jsonPath("$.sessions.canceled").value(1))
                .andExpect(jsonPath("$.sessions.noShow").value(1))
                .andExpect(jsonPath("$.sessions.waiting").value(1))
                .andExpect(jsonPath("$.sessions.onAir").value(0))
                .andExpect(jsonPath("$.sessions.remind").value(1))
                .andExpect(jsonPath("$.ratings.happy").value(1))
                .andExpect(jsonPath("$.ratings.neutral").value(0))
                .andExpect(jsonPath("$.ratings.sad").value(0))
                .andExpect(jsonPath("$.ratings.unrated").value(4))
                .andExpect(jsonPath("$.sources[0].key").value("social_media"))
                .andExpect(jsonPath("$.sources[0].count").value(1))
                .andExpect(jsonPath("$.rooms", hasSize(2)))
                .andExpect(jsonPath("$.rooms[0].name").value("Garden Main"))
                .andExpect(jsonPath("$.rooms[0].archived").value(false))
                .andExpect(jsonPath("$.rooms[0].totalSessions").value(5))
                .andExpect(jsonPath("$.rooms[1].name").value("Vintage Corner"))
                .andExpect(jsonPath("$.rooms[1].archived").value(true))
                .andExpect(jsonPath("$.rooms[1].totalSessions").value(1))
                .andExpect(jsonPath("$.rooms[1].done").value(1))
                .andExpect(jsonPath("$.rooms[1].completedMinutes").value(15))
                .andExpect(jsonPath("$.staffShifts", hasSize(1)))
                .andExpect(jsonPath("$.staffShifts[0].accountId").value(staffId))
                .andExpect(jsonPath("$.staffShifts[0].displayName").value("Chi Staff"))
                .andExpect(jsonPath("$.staffShifts[0].daysWorked").value(2))
                .andExpect(jsonPath("$.staffShifts[0].workedMinutes").value(240))
                .andExpect(jsonPath("$.staffShifts[0].workedHours").value(4.0))
                .andExpect(jsonPath("$.staffShifts[0].currentlyOnDuty").value(true))
                .andExpect(content().string(not(containsString("Studio Z"))))
                .andReturn();
        assertFalse(repRes.getResponse().getContentAsString().contains("Z Room"));
    }

    @Test
    void dailyReportsCsvExport_streamsUtf8Csv_withRfc4180Escaping_andFormulaInjectionProtection() throws Exception {
        clock.set(Instant.parse("2026-12-22T03:00:00Z")); // 2026-12-22 10:00 GMT+7

        Cookie owner = signUpStudio("Favori CSV Studio", "Quỳnh", "owner-csv@favori.vn");
        long room = createRoom(owner, "Phòng Ánh Sáng", "Trắng", 10);

        // Adversarial inputs: formula injection (=, +), commas, quotes, newlines, and Vietnamese UTF-8
        JsonNode b = createBooking(
                owner,
                "=HYPERLINK(\"http://evil\",\"Click\")",
                "Ghi chú, có \"dấu ngoặc\"\nvà xuống dòng",
                "[{\"roomId\":%d,\"scheduledStart\":\"10:00\",\"durationMinutes\":10}]".formatted(room));
        long bId = b.path("booking").path("id").asLong();
        long sId = b.path("sessions").get(0).path("id").asLong();
        String token = issueQrToken(owner, bId);

        mvc.perform(post("/api/board/sessions/" + sId + "/start").cookie(owner)).andExpect(status().isOk());
        mvc.perform(post("/api/board/sessions/" + sId + "/finish").cookie(owner)).andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + token + "/rating"), """
                        {"rating":"neutral"}"""))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + token + "/feedback"), """
                        {"feedback":"+1+1, phòng rất đẹp!"}"""))
                .andExpect(status().isOk());

        var res = mvc.perform(get("/api/admin/reports/export.csv?from=2026-12-22&to=2026-12-22").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andExpect(header().string("Content-Type", containsStringIgnoringCase("utf-8")))
                .andExpect(header().string("Content-Disposition",
                        containsString("attachment; filename=\"favori-report-2026-12-22.csv\"")))
                .andReturn();

        byte[] bytes = res.getResponse().getContentAsByteArray();
        String csv = new String(bytes, StandardCharsets.UTF_8);

        // UTF-8 BOM present for Excel Vietnamese support
        assertTrue(csv.startsWith("\uFEFF"), "CSV should start with UTF-8 BOM");
        // Vietnamese diacritics preserved
        assertTrue(csv.contains("Phòng Ánh Sáng"));
        // Formula injection neutralized with leading apostrophe and quotes properly doubled
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil\"\",\"\"Click\"\")\""),
                "Formula starting with = must be neutralized and RFC-4180 escaped. Actual CSV:\n" + csv);
        assertTrue(csv.contains("\"'+1+1, phòng rất đẹp!\""),
                "Formula starting with + must be neutralized and quoted. Actual CSV:\n" + csv);
        // Embedded comma, quote, and newline properly RFC-4180 quoted
        assertTrue(csv.contains("\"Ghi chú, có \"\"dấu ngoặc\"\"\nvà xuống dòng\""),
                "Embedded comma/quote/newline must be RFC-4180 quoted. Actual CSV:\n" + csv);
    }

    @Test
    void dailyReportsAndShiftLog_preserveShiftHistoryAfterStaffAccountsAreDeleted() throws Exception {
        // 2026-12-23 09:00 GMT+7
        clock.set(Instant.parse("2026-12-23T02:00:00Z"));

        Cookie owner = signUpStudio("Favori History Studio", "Chủ Studio", "owner-hist@favori.vn");
        long linhId = createTeamAccount(owner, "linh.former", "Linh Former", "STAFF", "staff123");
        long minhId = createTeamAccount(owner, "minh.former", "Minh Former", "STAFF", "staff123");

        // Linh clocks IN 09:00 -> OUT 11:30 (150m = 2.5h); Minh clocks IN 10:00 -> OUT 11:00 (60m = 1.0h)
        mvc.perform(json(post("/api/shifts").cookie(owner),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(linhId)))
                .andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(60)); // 10:00
        mvc.perform(json(post("/api/shifts").cookie(owner),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(minhId)))
                .andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(60)); // 11:00
        mvc.perform(json(post("/api/shifts").cookie(owner),
                        """
                        {"accountId":%d,"action":"OUT"}""".formatted(minhId)))
                .andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(30)); // 11:30
        mvc.perform(json(post("/api/shifts").cookie(owner),
                        """
                        {"accountId":%d,"action":"OUT"}""".formatted(linhId)))
                .andExpect(status().isOk());

        // Permanently delete BOTH Staff accounts
        mvc.perform(delete("/api/team/accounts/" + linhId).cookie(owner)).andExpect(status().isOk());
        mvc.perform(delete("/api/team/accounts/" + minhId).cookie(owner)).andExpect(status().isOk());

        // Today's shift log preserves all 4 events with snapshotted display names
        mvc.perform(get("/api/shifts/today").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onDutyCount").value(0))
                .andExpect(jsonPath("$.events", hasSize(4)))
                .andExpect(jsonPath("$.events[0].accountName").value("Linh Former"))
                .andExpect(jsonPath("$.events[1].accountName").value("Minh Former"));

        // Daily Reports preserve BOTH former staff members' hours separately without erasure or collision
        mvc.perform(get("/api/admin/reports?from=2026-12-23&to=2026-12-23").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staffShifts", hasSize(2)))
                .andExpect(jsonPath("$.staffShifts[0].displayName").value("Linh Former"))
                .andExpect(jsonPath("$.staffShifts[0].active").value(false))
                .andExpect(jsonPath("$.staffShifts[0].workedMinutes").value(150))
                .andExpect(jsonPath("$.staffShifts[0].workedHours").value(2.5))
                .andExpect(jsonPath("$.staffShifts[1].displayName").value("Minh Former"))
                .andExpect(jsonPath("$.staffShifts[1].active").value(false))
                .andExpect(jsonPath("$.staffShifts[1].workedMinutes").value(60))
                .andExpect(jsonPath("$.staffShifts[1].workedHours").value(1.0));

        // CSV export also preserves both former staff members
        String csv = new String(
                mvc.perform(get("/api/admin/reports/export.csv?from=2026-12-23&to=2026-12-23").cookie(owner))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsByteArray(),
                StandardCharsets.UTF_8);
        assertTrue(csv.contains("Linh Former"), "CSV must preserve deleted staff Linh Former");
        assertTrue(csv.contains("Minh Former"), "CSV must preserve deleted staff Minh Former");
    }
}
