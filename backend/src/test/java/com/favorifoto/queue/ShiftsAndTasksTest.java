package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
@Import(ShiftsAndTasksTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_shifts_tasks_test;DB_CLOSE_DELAY=-1"
})
class ShiftsAndTasksTest {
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

        mvc.perform(get("/api/shifts/today").cookie(staff1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dayDate").value("2026-12-25"))
                .andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.onDutyCount").value(0))
                .andExpect(jsonPath("$.myStatus.accountId").value(staff1Id))
                .andExpect(jsonPath("$.myStatus.onDuty").value(false));

        mvc.perform(json(post("/api/shifts").cookie(staff1), """
                {"action":"BREAK"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SHIFT_ACTION"));

        var clockInRes = mvc.perform(json(post("/api/shifts").cookie(staff1), """
                {"action":"IN"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.onDutyCount").value(1))
                .andExpect(jsonPath("$.onDuty[0].checkedInTime").value("09:15"))
                .andReturn();
        long revAfterStaff1In = om.readTree(clockInRes.getResponse().getContentAsString()).path("revision").asLong();

        // Staff cannot clock IN someone else -> forced to self -> idempotent no-op
        var spoofRes = mvc.perform(json(post("/api/shifts").cookie(staff1),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(staff2Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andReturn();
        assertEquals(revAfterStaff1In, om.readTree(spoofRes.getResponse().getContentAsString()).path("revision").asLong());

        // Owner Admin clocks in Staff 2 at 09:40 GMT+7; Co-Admin clocks out Staff 1 at 10:05 GMT+7
        clock.advance(Duration.ofMinutes(25));
        mvc.perform(json(post("/api/shifts").cookie(ownerA),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(staff2Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onDutyCount").value(2));

        clock.advance(Duration.ofMinutes(25));
        var outRes = mvc.perform(json(post("/api/shifts").cookie(coAdminA),
                        """
                        {"accountId":%d,"action":"OUT"}""".formatted(staff1Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onDutyCount").value(1))
                .andExpect(jsonPath("$.events[0].recordedById").value(coAdminAId))
                .andReturn();
        int staff1Worked = -1;
        for (JsonNode m : om.readTree(outRes.getResponse().getContentAsString()).path("members")) {
            if (m.path("accountId").asLong() == staff1Id) {
                staff1Worked = m.path("workedMinutesToday").asInt();
            }
        }
        assertEquals(50, staff1Worked);

        // Tenant isolation
        mvc.perform(get("/api/shifts/today").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onDutyCount").value(0));
        mvc.perform(json(post("/api/shifts").cookie(ownerB),
                        """
                        {"accountId":%d,"action":"IN"}""".formatted(staff1Id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void taskTagsDefaultCleaningRemovableCustomCrudAndRbac() throws Exception {
        clock.set(Instant.parse("2026-12-27T02:30:00Z")); // 09:30 GMT+7

        mvc.perform(get("/api/task/tags")).andExpect(status().isUnauthorized());

        Cookie ownerA = signUpStudio("Studio Tags A", "Admin Linh", "linh@tags-a.vn");
        Cookie ownerB = signUpStudio("Studio Tags B", "Admin Tuan", "tuan@tags-b.vn");
        createTeamAccount(ownerA, "co.tags", "Co Vy", "CO_ADMIN", "password123");
        createTeamAccount(ownerA, "staff.tags", "Mia Staff", "STAFF", "secret1");
        Cookie coAdminA = login("co.tags", "password123");
        Cookie staffA = login("staff.tags", "secret1");

        // Default colored "Cleaning" tag seeded automatically on studio signup
        var initialTags = mvc.perform(get("/api/task/tags").cookie(staffA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(1))
                .andExpect(jsonPath("$.tags[0].name").value("Cleaning"))
                .andExpect(jsonPath("$.tags[0].color").value("#2f6b47"))
                .andReturn();
        long defaultCleaningTagId = om.readTree(initialTags.getResponse().getContentAsString())
                .path("tags").get(0).path("id").asLong();

        // Staff cannot create, edit, or delete Task Tags
        mvc.perform(json(post("/api/task/tags").cookie(staffA), """
                {"name":"Props","color":"#8b5e34"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/task/tags/" + defaultCleaningTagId).cookie(staffA)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"color":"#112233"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/task/tags/" + defaultCleaningTagId).cookie(staffA))
                .andExpect(status().isForbidden());

        // Co-Admin creates custom colored tag; duplicate name (case-insensitive) -> 409; invalid hex -> 400
        var propsTagRes = mvc.perform(json(post("/api/task/tags").cookie(coAdminA), """
                {"name":"Props & Lighting","color":"#7A4B2A"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Props & Lighting"))
                .andExpect(jsonPath("$.color").value("#7a4b2a"))
                .andReturn();
        long propsTagId = om.readTree(propsTagRes.getResponse().getContentAsString()).path("id").asLong();

        mvc.perform(json(post("/api/task/tags").cookie(ownerA), """
                {"name":"props & lighting","color":"#123456"}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TAG_NAME_TAKEN"));

        mvc.perform(json(post("/api/task/tags").cookie(ownerA), """
                {"name":"Front Desk","color":"not-a-hex"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TAG_COLOR"));

        // Update tag color & name
        mvc.perform(json(patch("/api/task/tags/" + propsTagId).cookie(ownerA), """
                {"name":"Props","color":"#9c4221"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Props"))
                .andExpect(jsonPath("$.color").value("#9c4221"));

        // Tenant isolation: Studio B only sees its own default Cleaning tag and cannot delete Studio A's tag
        mvc.perform(get("/api/task/tags").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(1))
                .andExpect(jsonPath("$.tags[0].name").value("Cleaning"));
        mvc.perform(delete("/api/task/tags/" + propsTagId).cookie(ownerB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TAG_NOT_FOUND"));

        // Admin CAN delete the default "Cleaning" tag, and it is NEVER silently recreated on subsequent reads
        mvc.perform(delete("/api/task/tags/" + defaultCleaningTagId).cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        mvc.perform(get("/api/task/tags").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(1))
                .andExpect(jsonPath("$.tags[0].name").value("Props"));
        mvc.perform(get("/api/task").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(1))
                .andExpect(jsonPath("$.tags[0].name").value("Props"));
    }

    @Test
    void studioTasksAssignmentChecklistTodoTargetedRemindersSnoozeAndComplete() throws Exception {
        // 2026-12-27 09:00:00 GMT+7 (start of operating hours 09:00 - 21:00)
        clock.set(Instant.parse("2026-12-27T02:00:00Z"));

        Cookie ownerA = signUpStudio("Studio Ops A", "Admin Linh", "linh@ops-a.vn");
        Cookie ownerB = signUpStudio("Studio Ops B", "Admin Tuan", "tuan@ops-b.vn");

        createTeamAccount(ownerA, "co.ops", "Co Vy", "CO_ADMIN", "password123");
        long staff1Id = createTeamAccount(ownerA, "mia.ops", "Mia Staff", "STAFF", "secret1");
        long staff2Id = createTeamAccount(ownerA, "nam.ops", "Nam Staff", "STAFF", "secret1");

        Cookie coAdminA = login("co.ops", "password123");
        Cookie staff1 = login("mia.ops", "secret1");
        Cookie staff2 = login("nam.ops", "secret1");

        // Fetch Studio A's default Cleaning tag
        var boardInit = mvc.perform(get("/api/task").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[0].name").value("Cleaning"))
                .andExpect(jsonPath("$.assignableStaff.length()").value(2))
                .andExpect(jsonPath("$.tasks.length()").value(0))
                .andExpect(jsonPath("$.hasMyDue").value(false))
                .andReturn();
        long cleaningTagId = om.readTree(boardInit.getResponse().getContentAsString())
                .path("tags").get(0).path("id").asLong();

        // Staff CANNOT create a Task
        mvc.perform(json(post("/api/task").cookie(staff1),
                        """
                        {"title":"Rogue Task"}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // 1) Co-Admin creates a repeating Task (Reminder ON, 60m) assigned specifically to Staff 1 (Mia)
        var recurringRes = mvc.perform(json(post("/api/task").cookie(coAdminA),
                        """
                        {
                          "title": "Sweep & wipe mirrors",
                          "tagId": %d,
                          "assignedAccountId": %d,
                          "dueTime": "18:00",
                          "reminderEnabled": true,
                          "reminderIntervalMinutes": 60,
                          "checklist": ["Sweep studio floor", "Wipe mirrors"]
                        }""".formatted(cleaningTagId, staff1Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.title").value("Sweep & wipe mirrors"))
                .andExpect(jsonPath("$.task.tagName").value("Cleaning"))
                .andExpect(jsonPath("$.task.tagColor").value("#2f6b47"))
                .andExpect(jsonPath("$.task.assignedAccountId").value(staff1Id))
                .andExpect(jsonPath("$.task.assignedDisplayName").value("Mia Staff"))
                .andExpect(jsonPath("$.task.dueTime").value("18:00"))
                .andExpect(jsonPath("$.task.reminderEnabled").value(true))
                .andExpect(jsonPath("$.task.reminderIntervalMinutes").value(60))
                .andExpect(jsonPath("$.task.reminderState").value("UPCOMING"))
                .andExpect(jsonPath("$.task.nextRemindTime").value("10:00"))
                .andExpect(jsonPath("$.task.checklist.length()").value(2))
                .andReturn();
        JsonNode recurringTask = om.readTree(recurringRes.getResponse().getContentAsString()).path("task");
        long recurringTaskId = recurringTask.path("id").asLong();
        String firstItemId = recurringTask.path("checklist").get(0).path("id").asText();
        assertNotNull(firstItemId);

        // 2) Owner Admin creates a non-repeating End-of-Day todo Task (Reminder OFF) assigned to Staff 2 (Nam)
        var dailyRes = mvc.perform(json(post("/api/task").cookie(ownerA),
                        """
                        {
                          "title": "Closing checklist",
                          "tagId": %d,
                          "assignedAccountId": %d,
                          "reminderEnabled": false,
                          "checklist": ["Lock backdrop rack", "Power off strobes"]
                        }""".formatted(cleaningTagId, staff2Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.reminderEnabled").value(false))
                .andExpect(jsonPath("$.task.reminderState").value("OFF"))
                .andExpect(jsonPath("$.task.effectiveDueTime").value("21:00"))
                .andReturn();
        JsonNode dailyTask = om.readTree(dailyRes.getResponse().getContentAsString()).path("task");
        long dailyTaskId = dailyTask.path("id").asLong();
        String dailyItem1Id = dailyTask.path("checklist").get(0).path("id").asText();

        // Admin adds and removes a checklist item; Staff cannot add/remove items
        mvc.perform(json(post("/api/task/" + dailyTaskId + "/items").cookie(staff2), """
                {"label":"Not allowed"}"""))
                .andExpect(status().isForbidden());
        var addedItemRes = mvc.perform(json(post("/api/task/" + dailyTaskId + "/items").cookie(ownerA), """
                {"label":"Empty trash bins"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.checklist.length()").value(3))
                .andReturn();
        String addedItemId = om.readTree(addedItemRes.getResponse().getContentAsString())
                .path("task").path("checklist").get(2).path("id").asText();
        mvc.perform(delete("/api/task/" + dailyTaskId + "/items/" + addedItemId).cookie(coAdminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.checklist.length()").value(2));

        // Single todo checkbox tick persists for assigned Staff 2, but Staff 1 gets 403 on Staff 2's task!
        mvc.perform(json(patch("/api/task/" + dailyTaskId + "/items/" + dailyItem1Id).cookie(staff1), """
                {"checked":true}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TASK_ASSIGNED_TO_OTHER"));

        mvc.perform(json(patch("/api/task/" + dailyTaskId + "/items/" + dailyItem1Id).cookie(staff2), """
                {"checked":true}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.checklist[0].checked").value(true))
                .andExpect(jsonPath("$.task.completedItemsCount").value(1));

        // Staff 2 marks non-repeating Task Done -> status=DONE for the day, logged in Today's History
        mvc.perform(post("/api/task/" + dailyTaskId + "/complete").cookie(staff2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.task.status").value("DONE"))
                .andExpect(jsonPath("$.task.reminderState").value("DONE"))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andExpect(jsonPath("$.history[0].taskTitle").value("Closing checklist"))
                .andExpect(jsonPath("$.history[0].tagName").value("Cleaning"))
                .andExpect(jsonPath("$.history[0].completedByName").value("Nam Staff"))
                .andExpect(jsonPath("$.history[0].completedTime").value("09:00"));

        // Duplicate complete on already-DONE task is idempotent (changed=false, no duplicate history)
        mvc.perform(post("/api/task/" + dailyTaskId + "/complete").cookie(staff2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.history.length()").value(1));

        // Advance clock to 10:00 GMT+7 (60m elapsed) -> recurring Task assigned to Staff 1 becomes DUE!
        clock.set(Instant.parse("2026-12-27T03:00:00Z"));

        // ONLY assigned Staff 1 sees hasMyDue = true & myDueTasks[0]
        mvc.perform(get("/api/task").cookie(staff1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMyDue").value(true))
                .andExpect(jsonPath("$.myDueTasks.length()").value(1))
                .andExpect(jsonPath("$.myDueTasks[0].id").value(recurringTaskId))
                .andExpect(jsonPath("$.myDueTasks[0].isDue").value(true))
                .andExpect(jsonPath("$.myDueTasks[0].isDueForMe").value(true));

        // Staff 2 (different staff) sees hasMyDue = false!
        mvc.perform(get("/api/task").cookie(staff2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMyDue").value(false))
                .andExpect(jsonPath("$.myDueTasks.length()").value(0));

        // Owner Admin monitors the task (isDue=true) but hasMyDue=false because it is assigned to Staff 1
        mvc.perform(get("/api/task").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMyDue").value(false))
                .andExpect(jsonPath("$.tasks[0].isDue").value(true))
                .andExpect(jsonPath("$.tasks[0].isDueForMe").value(false));

        // Studio B is completely isolated
        mvc.perform(get("/api/task").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks.length()").value(0))
                .andExpect(jsonPath("$.history.length()").value(0));

        // Staff 1 snoozes 20 min at 10:05 -> SNOOZED until 10:25; double-snooze returns 409 TASK_NOT_DUE
        clock.set(Instant.parse("2026-12-27T03:05:00Z"));
        mvc.perform(post("/api/task/" + recurringTaskId + "/snooze").cookie(staff1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMyDue").value(false))
                .andExpect(jsonPath("$.task.reminderState").value("SNOOZED"))
                .andExpect(jsonPath("$.task.snoozedUntilTime").value("10:25"));
        mvc.perform(post("/api/task/" + recurringTaskId + "/snooze").cookie(staff1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TASK_NOT_DUE"));

        // At 10:25 GMT+7 snooze elapses -> DUE again for Staff 1
        clock.set(Instant.parse("2026-12-27T03:25:00Z"));
        mvc.perform(get("/api/task").cookie(staff1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMyDue").value(true))
                .andExpect(jsonPath("$.tasks[0].reminderState").value("DUE"));

        // Staff 1 ticks item 1, then clicks Mark Done at 10:30 GMT+7 -> logs history, resets ticks, schedules 11:30
        clock.set(Instant.parse("2026-12-27T03:30:00Z"));
        mvc.perform(json(patch("/api/task/" + recurringTaskId + "/items/" + firstItemId).cookie(staff1), """
                {"checked":true}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.checklist[0].checked").value(true));

        mvc.perform(post("/api/task/" + recurringTaskId + "/complete").cookie(staff1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMyDue").value(false))
                .andExpect(jsonPath("$.task.status").value("OPEN"))
                .andExpect(jsonPath("$.task.reminderState").value("UPCOMING"))
                .andExpect(jsonPath("$.task.nextRemindTime").value("11:30"))
                .andExpect(jsonPath("$.task.checklist[0].checked").value(false))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].taskTitle").value("Sweep & wipe mirrors"))
                .andExpect(jsonPath("$.history[0].completedByName").value("Mia Staff"))
                .andExpect(jsonPath("$.history[0].completedTime").value("10:30"))
                .andExpect(jsonPath("$.history[0].checklist[0]").value("Sweep studio floor"));

        // Admin turns reminder ON with interval = null ("None" — no auto-remind) -> reminderState=OFF
        mvc.perform(json(patch("/api/task/" + recurringTaskId).cookie(ownerA), """
                {"reminderEnabled":true,"reminderIntervalMinutes":null}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.reminderEnabled").value(true))
                .andExpect(jsonPath("$.task.reminderIntervalMinutes").isEmpty())
                .andExpect(jsonPath("$.task.reminderState").value("OFF"));

        // Admin sets interval to 2h (120m) and 4h (240m) smoothly
        mvc.perform(json(patch("/api/task/" + recurringTaskId).cookie(ownerA), """
                {"reminderEnabled":true,"reminderIntervalMinutes":120}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.reminderIntervalMinutes").value(120))
                .andExpect(jsonPath("$.task.nextRemindTime").value("12:30"));

        mvc.perform(json(patch("/api/task/" + recurringTaskId).cookie(ownerA), """
                {"reminderEnabled":true,"reminderIntervalMinutes":240}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.reminderIntervalMinutes").value(240))
                .andExpect(jsonPath("$.task.nextRemindTime").value("14:30"));

        // Deleting a Task preserves its Today's History entries
        mvc.perform(delete("/api/task/" + recurringTaskId).cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks.length()").value(1))
                .andExpect(jsonPath("$.history.length()").value(2));
    }
}
