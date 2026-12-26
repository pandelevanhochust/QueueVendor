package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
@Import(ShiftsAndCleaningTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_shifts_cleaning_test;DB_CLOSE_DELAY=-1"
})
class ShiftsAndCleaningTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired MutableClock clock;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            // 2026-12-25 09:15:00 GMT+7
            return new MutableClock(Instant.parse("2026-12-25T02:15:00Z"), ClockConfig.STUDIO_ZONE);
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

    @Test
    void staffSelfShiftAdminAssistedShiftDerivedOnDutyAndTenantIsolation() throws Exception {
        // 2026-12-25 09:15:00 GMT+7
        clock.set(Instant.parse("2026-12-25T02:15:00Z"));

        // Unauthenticated requests rejected
        mvc.perform(get("/api/shifts/today")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/shifts"), """
                {"action":"IN"}""")).andExpect(status().isUnauthorized());

        Cookie ownerA = signUpStudio("Studio Lotus", "Owner Minh", "owner@lotus.vn");
        Cookie ownerB = signUpStudio("Studio Daisy", "Owner Hoa", "owner@daisy.vn");

        long coAdminAId = createTeamAccount(ownerA, "co.lotus", "Co Lan", "CO_ADMIN", "password123");
        long staff1Id = createTeamAccount(ownerA, "mia.lotus", "Mia Staff", "STAFF", "secret1");
        long staff2Id = createTeamAccount(ownerA, "nam.lotus", "Nam Staff", "STAFF", "secret1");

        Cookie coAdminA = login("co.lotus", "password123");
        Cookie staff1 = login("mia.lotus", "secret1");

        // Fresh studio starts with 0 staff on duty (no fabricated timestamps)
        mvc.perform(get("/api/shifts/today").cookie(staff1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.onDutyCount").value(0))
                .andExpect(jsonPath("$.onDuty.length()").value(0))
                .andExpect(jsonPath("$.events.length()").value(0))
                .andExpect(jsonPath("$.myStatus.accountId").value(staff1Id))
                .andExpect(jsonPath("$.myStatus.onDuty").value(false));

        // Invalid action rejected with structured error code
        mvc.perform(json(post("/api/shifts").cookie(staff1), """
                {"action":"BREAK"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SHIFT_ACTION"));

        // Staff 1 clocks self IN at 09:15 GMT+7
        var clockInRes = mvc.perform(json(post("/api/shifts").cookie(staff1), """
                {"action":"IN"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.onDutyCount").value(1))
                .andExpect(jsonPath("$.onDuty[0].accountId").value(staff1Id))
                .andExpect(jsonPath("$.onDuty[0].displayName").value("Mia Staff"))
                .andExpect(jsonPath("$.onDuty[0].checkedInTime").value("09:15"))
                .andExpect(jsonPath("$.myStatus.onDuty").value(true))
                .andExpect(jsonPath("$.myStatus.checkedInTime").value("09:15"))
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].recordedById").value(staff1Id))
                .andReturn();
        long revAfterStaff1In = om.readTree(clockInRes.getResponse().getContentAsString()).path("revision").asLong();

        // Staff 1 attempting to clock IN Staff 2 is forced to Staff 1's own account -> idempotent no-op, no revision churn
        var spoofRes = mvc.perform(json(post("/api/shifts").cookie(staff1),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(staff2Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.onDutyCount").value(1))
                .andExpect(jsonPath("$.events.length()").value(1))
                .andReturn();
        long revAfterNoOp = om.readTree(spoofRes.getResponse().getContentAsString()).path("revision").asLong();
        assertEquals(revAfterStaff1In, revAfterNoOp, "Idempotent no-op shift must not churn OperatingDay revision");

        // Owner Admin clocks in Staff 2 at 09:40 GMT+7
        clock.advance(Duration.ofMinutes(25));
        mvc.perform(json(post("/api/shifts").cookie(ownerA),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(staff2Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.onDutyCount").value(2))
                .andExpect(jsonPath("$.events[0].accountId").value(staff2Id))
                .andExpect(jsonPath("$.events[0].accountName").value("Nam Staff"))
                .andExpect(jsonPath("$.events[0].recordedByName").value("Owner Minh"))
                .andExpect(jsonPath("$.events[0].recordedTime").value("09:40"));

        // Co-Admin clocks out Staff 1 at 10:05 GMT+7 (50 worked minutes)
        clock.advance(Duration.ofMinutes(25));
        var outRes = mvc.perform(json(post("/api/shifts").cookie(coAdminA),
                        """
                        {"accountId":%d,"action":"OUT"}""".formatted(staff1Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.onDutyCount").value(1))
                .andExpect(jsonPath("$.onDuty[0].accountId").value(staff2Id))
                .andExpect(jsonPath("$.events[0].action").value("OUT"))
                .andExpect(jsonPath("$.events[0].recordedById").value(coAdminAId))
                .andExpect(jsonPath("$.events[0].recordedTime").value("10:05"))
                .andReturn();
        var membersNode = om.readTree(outRes.getResponse().getContentAsString()).path("members");
        int staff1Worked = -1;
        for (var m : membersNode) {
            if (m.path("accountId").asLong() == staff1Id) {
                staff1Worked = m.path("workedMinutesToday").asInt();
            }
        }
        assertEquals(50, staff1Worked, "Staff 1 worked 09:15 -> 10:05 (50 minutes)");

        // Duplicate OUT for Staff 1 is an idempotent no-op
        mvc.perform(json(post("/api/shifts").cookie(staff1), """
                {"action":"OUT"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.events.length()").value(3));

        // Strict tenant isolation: Studio B sees 0 on duty and cannot record shifts for Studio A's staff
        mvc.perform(get("/api/shifts/today").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onDutyCount").value(0))
                .andExpect(jsonPath("$.events.length()").value(0));
        mvc.perform(json(post("/api/shifts").cookie(ownerB),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(staff1Id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));

        // Midnight GMT+7 rollover (2026-12-26 00:05 GMT+7) starts fresh with 0 on duty (re-login after 12h session TTL)
        clock.set(Instant.parse("2026-12-25T17:05:00Z"));
        Cookie ownerANextDay = login("owner@lotus.vn", "password123");
        mvc.perform(get("/api/shifts/today").cookie(ownerANextDay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-26"))
                .andExpect(jsonPath("$.onDutyCount").value(0))
                .andExpect(jsonPath("$.events.length()").value(0));
    }

    @Test
    void cleaningTaskLifecycleSnoozeCompleteConfigAndTenantIsolation() throws Exception {
        // 2026-12-27 08:30:00 GMT+7 (before default 09:00 open)
        clock.set(Instant.parse("2026-12-27T01:30:00Z"));

        // Unauthenticated requests rejected
        mvc.perform(get("/api/cleaning/status")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/cleaning/complete"), "{}")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/cleaning/snooze"), "{}")).andExpect(status().isUnauthorized());

        Cookie ownerA = signUpStudio("Studio Clean A", "Admin Linh", "linh@clean-a.vn");
        Cookie ownerB = signUpStudio("Studio Clean B", "Admin Tuan", "tuan@clean-b.vn");

        createTeamAccount(ownerA, "co.clean", "Co Vy", "CO_ADMIN", "password123");
        createTeamAccount(ownerA, "staff.clean", "Mia Cleaner", "STAFF", "secret1");
        Cookie coAdminA = login("co.clean", "password123");
        Cookie staffA = login("staff.clean", "secret1");

        // Newly created Studios default to cleaningEnabled = false (Off) — no automatic reminders
        mvc.perform(get("/api/studio/settings").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleaningEnabled").value(false));

        mvc.perform(get("/api/cleaning/status").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-27"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.nextDueTime").doesNotExist())
                .andExpect(jsonPath("$.intervalMinutes").value(120))
                .andExpect(jsonPath("$.checklist.length()").value(3));

        // Cannot snooze when cleaning reminders are disabled
        mvc.perform(json(post("/api/cleaning/snooze").cookie(staffA), "{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLEANING_NOT_DUE"));

        // Owner Admin turns Cleaning reminders ON for Studio A; Studio B remains OFF
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA), """
                {"cleaningEnabled":true}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleaningEnabled").value(true));

        // Before Operating Hours (08:30 GMT+7): OUTSIDE_HOURS, not due, nextDueTime = 11:00 (09:00 + 120m)
        mvc.perform(get("/api/cleaning/status").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-27"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.withinOperatingHours").value(false))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("OUTSIDE_HOURS"))
                .andExpect(jsonPath("$.intervalMinutes").value(120))
                .andExpect(jsonPath("$.nextDueTime").value("11:00"))
                .andExpect(jsonPath("$.checklist.length()").value(3));

        // Cannot snooze when no task is due
        mvc.perform(json(post("/api/cleaning/snooze").cookie(staffA), "{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLEANING_NOT_DUE"));

        // Staff cannot change cleaning settings
        mvc.perform(json(patch("/api/studio/settings").cookie(staffA),
                        """
                        {"cleaningIntervalMinutes":60,"cleaningChecklist":["Wipe mirrors"]}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Invalid interval & empty checklist rejected
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA),
                        """
                        {"cleaningIntervalMinutes":5}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CLEANING_INTERVAL"));
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA),
                        """
                        {"cleaningChecklist":["   "]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CLEANING_CHECKLIST_REQUIRED"));

        // Co-Admin updates cleaning interval to 60 min & custom checklist
        mvc.perform(json(patch("/api/studio/settings").cookie(coAdminA),
                        """
                        {"cleaningIntervalMinutes":60,"cleaningChecklist":["Wipe mirrors","Tidy props"]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleaningIntervalMinutes").value(60))
                .andExpect(jsonPath("$.cleaningChecklist[0]").value("Wipe mirrors"))
                .andExpect(jsonPath("$.cleaningChecklist[1]").value("Tidy props"));

        // Studio B remains isolated with cleaning disabled (default Off) and default 120 min interval
        mvc.perform(get("/api/cleaning/status").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.intervalMinutes").value(120));

        // 09:30 GMT+7 (within operating hours, before 10:00 due) -> UPCOMING
        clock.set(Instant.parse("2026-12-27T02:30:00Z"));
        mvc.perform(get("/api/cleaning/status").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.withinOperatingHours").value(true))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("UPCOMING"))
                .andExpect(jsonPath("$.nextDueTime").value("10:00"));

        // 10:00 GMT+7 (interval elapsed!) -> DUE across all devices in Studio A, while Studio B is still UPCOMING
        clock.set(Instant.parse("2026-12-27T03:00:00Z"));
        var dueRes = mvc.perform(get("/api/cleaning/status").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDue").value(true))
                .andExpect(jsonPath("$.status").value("DUE"))
                .andExpect(jsonPath("$.activeTask.dueTime").value("10:00"))
                .andExpect(jsonPath("$.activeTask.checklist[0]").value("Wipe mirrors"))
                .andExpect(jsonPath("$.activeTask.checklist[1]").value("Tidy props"))
                .andReturn();
        long activeTaskId = om.readTree(dueRes.getResponse().getContentAsString()).path("activeTask").path("id").asLong();

        // Owner Admin sees the exact same active DUE task (shared cross-device state)
        mvc.perform(get("/api/cleaning/status").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDue").value(true))
                .andExpect(jsonPath("$.activeTask.id").value(activeTaskId));

        // Studio B remains disabled (never auto-reminds even during Operating Hours)
        mvc.perform(get("/api/cleaning/status").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("DISABLED"));

        // Staff snoozes 20 min at 10:05 GMT+7 -> SNOOZED until 10:25 GMT+7 across devices
        clock.set(Instant.parse("2026-12-27T03:05:00Z"));
        mvc.perform(json(post("/api/cleaning/snooze").cookie(staffA), "{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.status").value("SNOOZED"))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.snoozedUntilTime").value("10:25"))
                .andExpect(jsonPath("$.nextDueTime").value("10:25"));

        // At 10:15 GMT+7, Owner Admin also sees SNOOZED (not due) and double-snooze is rejected with 409 CLEANING_NOT_DUE
        clock.set(Instant.parse("2026-12-27T03:15:00Z"));
        mvc.perform(get("/api/cleaning/status").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SNOOZED"))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.snoozedUntilTime").value("10:25"));
        mvc.perform(json(post("/api/cleaning/snooze").cookie(ownerA), "{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLEANING_NOT_DUE"));

        // At 10:25 GMT+7 (20 min snooze elapsed), task becomes DUE again
        clock.set(Instant.parse("2026-12-27T03:25:00Z"));
        mvc.perform(get("/api/cleaning/status").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUE"))
                .andExpect(jsonPath("$.isDue").value(true))
                .andExpect(jsonPath("$.activeTask.id").value(activeTaskId));

        // Staff marks Done at 10:30 GMT+7 -> persisted with staff name + timestamp, next due at 11:30 GMT+7
        clock.set(Instant.parse("2026-12-27T03:30:00Z"));
        var doneRes = mvc.perform(json(post("/api/cleaning/complete").cookie(staffA),
                        """
                        {"taskId":%d,"completedItems":["Wipe mirrors","Tidy props"]}""".formatted(activeTaskId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("UPCOMING"))
                .andExpect(jsonPath("$.nextDueTime").value("11:30"))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andExpect(jsonPath("$.history[0].completedByName").value("Mia Cleaner"))
                .andExpect(jsonPath("$.history[0].completedTime").value("10:30"))
                .andExpect(jsonPath("$.history[0].checklist[0]").value("Wipe mirrors"))
                .andReturn();
        long revAfterDone = om.readTree(doneRes.getResponse().getContentAsString()).path("revision").asLong();

        // Idempotent duplicate complete for the same taskId does not create duplicate history or churn revision
        var dupDoneRes = mvc.perform(json(post("/api/cleaning/complete").cookie(ownerA),
                        """
                        {"taskId":%d}""".formatted(activeTaskId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andReturn();
        assertEquals(revAfterDone, om.readTree(dupDoneRes.getResponse().getContentAsString()).path("revision").asLong());

        // Advance to 11:30 GMT+7 -> next Cleaning Task becomes DUE
        clock.set(Instant.parse("2026-12-27T04:30:00Z"));
        mvc.perform(get("/api/cleaning/status").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDue").value(true))
                .andExpect(jsonPath("$.status").value("DUE"))
                .andExpect(jsonPath("$.activeTask.dueTime").value("11:30"));

        // Turning cleaningEnabled back OFF suppresses due reminder immediately while preserving today's history
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA), """
                {"cleaningEnabled":false}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleaningEnabled").value(false));
        mvc.perform(get("/api/cleaning/status").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.history.length()").value(1));

        // Re-enable before evening outside-hours check
        mvc.perform(json(patch("/api/studio/settings").cookie(ownerA), """
                {"cleaningEnabled":true}"""))
                .andExpect(status().isOk());

        // After closing (21:05 GMT+7 = 14:05Z, still within 12h session from 08:30? Re-login cleanly) -> OUTSIDE_HOURS, isDue=false
        clock.set(Instant.parse("2026-12-27T14:05:00Z"));
        Cookie ownerAEvening = login("linh@clean-a.vn", "password123");
        mvc.perform(get("/api/cleaning/status").cookie(ownerAEvening))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.withinOperatingHours").value(false))
                .andExpect(jsonPath("$.isDue").value(false))
                .andExpect(jsonPath("$.status").value("OUTSIDE_HOURS"));
    }
}
