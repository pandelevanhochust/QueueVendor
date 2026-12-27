package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.repo.AuthSessionRepository;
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
@Import(MultiStudioAuthTest.MutableClockConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_multi_studio_auth_test;DB_CLOSE_DELAY=-1"
})
class MultiStudioAuthTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired AuthSessionRepository sessionRepo;
    @Autowired MutableClock clock;

    @TestConfiguration
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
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

    @Test
    void studioSignUpUnifiedLoginPasswordChangeAndProxySafeThrottle() throws Exception {
        // Signed-out /api/auth/me returns 200 with authenticated=false
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.account").isEmpty())
                .andExpect(jsonPath("$.studio").isEmpty());

        // Validation errors on sign-up
        mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"","ownerName":"Lan","email":"lan@studio.vn","password":"password123"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STUDIO_NAME_REQUIRED"));

        mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Q1","ownerName":"Lan","email":"not-an-email","password":"password123"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EMAIL"));

        mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Q1","ownerName":"Lan","email":"lan@studio.vn","password":"short"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_TOO_SHORT"))
                .andExpect(jsonPath("$.params.min").value(8));

        // Staff self-registration explicitly forbidden
        mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Q1","ownerName":"Lan","email":"staff@studio.vn","password":"password123","role":"STAFF"}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SELF_REGISTRATION_FORBIDDEN"));

        // Successful Studio Sign-Up creates Studio (09:00-21:00) + OWNER_ADMIN + HttpOnly favori_session cookie
        var signupRes = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Q1","ownerName":"Minh Anh","email":"Owner.A@Studio.VN","password":"password123"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.account.loginId").value("owner.a@studio.vn"))
                .andExpect(jsonPath("$.account.displayName").value("Minh Anh"))
                .andExpect(jsonPath("$.account.role").value("OWNER_ADMIN"))
                .andExpect(jsonPath("$.studio.name").value("Favori Q1"))
                .andExpect(jsonPath("$.studio.defaultOpenTime").value("09:00"))
                .andExpect(jsonPath("$.studio.defaultCloseTime").value("21:00"))
                .andReturn();

        Cookie ownerCookie = signupRes.getResponse().getCookie("favori_session");
        assertNotNull(ownerCookie, "Expected unified favori_session cookie");
        assertTrue(ownerCookie.isHttpOnly());
        assertFalse(sessionRepo.existsById(ownerCookie.getValue()), "Only SHA-256 hash should be persisted");

        // Duplicate email (case-insensitive) rejected with 409 LOGIN_ID_TAKEN
        mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Other Studio","ownerName":"Someone","email":"OWNER.A@studio.vn","password":"password123"}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOGIN_ID_TAKEN"));

        // /api/auth/me recognizes the cookie
        mvc.perform(get("/api/auth/me").cookie(ownerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.account.role").value("OWNER_ADMIN"))
                .andExpect(jsonPath("$.studio.name").value("Favori Q1"));

        // Logout invalidates the session
        mvc.perform(post("/api/auth/logout").cookie(ownerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        mvc.perform(get("/api/auth/me").cookie(ownerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));

        // Unified login works case-insensitively and returns fresh session cookie
        var login1 = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"OWNER.A@STUDIO.VN","password":"password123"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.account.displayName").value("Minh Anh"))
                .andReturn();
        Cookie device1 = login1.getResponse().getCookie("favori_session");
        assertNotNull(device1);

        var login2 = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"owner.a@studio.vn","password":"password123"}"""))
                .andExpect(status().isOk())
                .andReturn();
        Cookie device2 = login2.getResponse().getCookie("favori_session");
        assertNotNull(device2);

        // Self password change: wrong current password returns 400 INVALID_CURRENT_PASSWORD (not 401!)
        mvc.perform(json(post("/api/auth/password").cookie(device1),
                        """
                        {"currentPassword":"wrongpass","newPassword":"newpassword99"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));

        // Successful self password change refreshes caller cookie and revokes other device sessions
        var pwRes = mvc.perform(json(post("/api/auth/password").cookie(device1),
                        """
                        {"currentPassword":"password123","newPassword":"newpassword99"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andReturn();
        Cookie refreshed = pwRes.getResponse().getCookie("favori_session");
        assertNotNull(refreshed);

        mvc.perform(get("/api/auth/me").cookie(refreshed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));
        mvc.perform(get("/api/auth/me").cookie(device2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));

        // Sign up a second studio to test proxy-safe LoginThrottle isolation
        mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Q3","ownerName":"Binh","email":"owner.b@studio.vn","password":"password123"}"""))
                .andExpect(status().isCreated());

        // 5 failed logins for owner.a from forwarded client IP 203.0.113.10 lock ONLY (owner.a, 203.0.113.10)
        for (int i = 0; i < 5; i++) {
            mvc.perform(json(post("/api/auth/login")
                            .header("X-Forwarded-For", "203.0.113.10, 172.18.0.2"),
                            """
                            {"loginId":"owner.a@studio.vn","password":"badpassword"}"""))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        mvc.perform(json(post("/api/auth/login")
                        .header("X-Forwarded-For", "203.0.113.10, 172.18.0.2"),
                        """
                        {"loginId":"owner.a@studio.vn","password":"newpassword99"}"""))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.params.minutes").value(15));

        // Different user behind the SAME proxy / client IP is NOT locked out
        mvc.perform(json(post("/api/auth/login")
                        .header("X-Forwarded-For", "203.0.113.10, 172.18.0.2"),
                        """
                        {"loginId":"owner.b@studio.vn","password":"password123"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));

        // Same user from a DIFFERENT forwarded client IP is NOT locked out
        mvc.perform(json(post("/api/auth/login")
                        .header("X-Forwarded-For", "198.51.100.5, 172.18.0.2"),
                        """
                        {"loginId":"owner.a@studio.vn","password":"newpassword99"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));

        // Advance clock by 16 minutes -> original throttled pair clears cleanly
        clock.advance(Duration.ofMinutes(16));
        mvc.perform(json(post("/api/auth/login")
                        .header("X-Forwarded-For", "203.0.113.10, 172.18.0.2"),
                        """
                        {"loginId":"owner.a@studio.vn","password":"newpassword99"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));

        // Advance clock past 12h session TTL -> session expires cleanly
        clock.advance(Duration.ofHours(13));
        mvc.perform(get("/api/auth/me").cookie(refreshed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(get("/api/board").cookie(refreshed))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        assertEquals(0, sessionRepo.findAll().stream().filter(s -> s.getExpiresAt().isAfter(clock.instant())).count());
    }

    @Test
    void teamHierarchyRbacCrossStudioIsolationAndInstantSessionRevocation() throws Exception {
        // Sign up Studio A and Studio B
        var studioARes = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Studio Alpha","ownerName":"Alice Owner","email":"alice@alpha.vn","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn();
        Cookie ownerA = studioARes.getResponse().getCookie("favori_session");
        long ownerAId = om.readTree(studioARes.getResponse().getContentAsString()).path("account").path("id").asLong();

        var studioBRes = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Studio Beta","ownerName":"Bob Owner","email":"bob@beta.vn","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn();
        Cookie ownerB = studioBRes.getResponse().getCookie("favori_session");

        // Unauthenticated cannot call /api/team/accounts
        mvc.perform(get("/api/team/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        // Owner A creates Co-Admin A1, Co-Admin A2, and Staff A1; cannot create another OWNER_ADMIN
        mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"fake.owner","displayName":"Fake Owner","role":"OWNER_ADMIN","password":"password123"}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        var coAdminA1Res = mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"CoAdmin.A1@alpha.vn","displayName":"Linh Co-Admin","role":"CO_ADMIN","password":"password123"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.loginId").value("coadmin.a1@alpha.vn"))
                .andExpect(jsonPath("$.role").value("CO_ADMIN"))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn();
        long coAdminA1Id = om.readTree(coAdminA1Res.getResponse().getContentAsString()).path("id").asLong();

        var coAdminA2Res = mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"coadmin.a2@alpha.vn","displayName":"Nam Co-Admin","role":"CO_ADMIN","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn();
        long coAdminA2Id = om.readTree(coAdminA2Res.getResponse().getContentAsString()).path("id").asLong();

        var staffA1Res = mvc.perform(json(post("/api/team/accounts").cookie(ownerA),
                        """
                        {"loginId":"mia.alpha","displayName":"Mia Staff","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("STAFF"))
                .andReturn();
        long staffA1Id = om.readTree(staffA1Res.getResponse().getContentAsString()).path("id").asLong();

        // Global uniqueness across studios: Owner B cannot reuse "MIA.ALPHA"
        mvc.perform(json(post("/api/team/accounts").cookie(ownerB),
                        """
                        {"loginId":"MIA.ALPHA","displayName":"Other Mia","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOGIN_ID_TAKEN"));

        // Owner B creates Staff B1
        var staffB1Res = mvc.perform(json(post("/api/team/accounts").cookie(ownerB),
                        """
                        {"loginId":"huy.beta","displayName":"Huy Beta","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated()).andReturn();
        long staffB1Id = om.readTree(staffB1Res.getResponse().getContentAsString()).path("id").asLong();

        // Cross-studio isolation: Studio A lists only its 4 accounts; Studio B lists only its 2 accounts
        mvc.perform(get("/api/team/accounts").cookie(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts.length()").value(4));
        mvc.perform(get("/api/team/accounts").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts.length()").value(2));

        // Studio A cannot reset, patch, or delete Studio B's account (404, no existence leak)
        mvc.perform(json(post("/api/team/accounts/" + staffB1Id + "/password").cookie(ownerA),
                        """
                        {"password":"hacked123"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        mvc.perform(json(patch("/api/team/accounts/" + staffB1Id).cookie(ownerA),
                        """
                        {"active":false}"""))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/team/accounts/" + staffB1Id).cookie(ownerA))
                .andExpect(status().isNotFound());

        // Co-Admin A1 logs in and exercises exact Co-Admin RBAC boundaries
        Cookie coAdminA1 = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"coadmin.a1@alpha.vn","password":"password123"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.account.role").value("CO_ADMIN"))
                .andReturn().getResponse().getCookie("favori_session");

        // Co-Admin CAN create Staff
        var staffA2Res = mvc.perform(json(post("/api/team/accounts").cookie(coAdminA1),
                        """
                        {"loginId":"khanh.alpha","displayName":"Khanh Staff","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated()).andReturn();
        long staffA2Id = om.readTree(staffA2Res.getResponse().getContentAsString()).path("id").asLong();

        // Co-Admin CANNOT create Co-Admin, touch Owner Admin, touch another Co-Admin, or delete Studio
        mvc.perform(json(post("/api/team/accounts").cookie(coAdminA1),
                        """
                        {"loginId":"co3@alpha.vn","displayName":"Co 3","role":"CO_ADMIN","password":"password123"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(json(post("/api/team/accounts/" + ownerAId + "/password").cookie(coAdminA1),
                        """
                        {"password":"newpassword99"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/team/accounts/" + ownerAId).cookie(coAdminA1))
                .andExpect(status().isForbidden());
        mvc.perform(json(post("/api/team/accounts/" + coAdminA2Id + "/password").cookie(coAdminA1),
                        """
                        {"password":"newpassword99"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(json(patch("/api/team/accounts/" + coAdminA2Id).cookie(coAdminA1),
                        """
                        {"active":false}"""))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/team/accounts/" + coAdminA2Id).cookie(coAdminA1))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/studio").cookie(coAdminA1))
                .andExpect(status().isForbidden());

        // Staff A1 logs in and is blocked from all admin / team endpoints with 403
        Cookie staffA1 = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"mia.alpha","password":"secret1"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.account.role").value("STAFF"))
                .andReturn().getResponse().getCookie("favori_session");

        mvc.perform(get("/api/team/accounts").cookie(staffA1)).andExpect(status().isForbidden());
        mvc.perform(json(post("/api/team/accounts").cookie(staffA1),
                        """
                        {"loginId":"rogue","displayName":"Rogue","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports").cookie(staffA1)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/studio").cookie(staffA1)).andExpect(status().isForbidden());

        // Instant session revocation on password reset by Co-Admin
        mvc.perform(json(post("/api/team/accounts/" + staffA1Id + "/password").cookie(coAdminA1),
                        """
                        {"password":"resetpass1"}"""))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(staffA1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(get("/api/board").cookie(staffA1)).andExpect(status().isUnauthorized());

        // Staff logs in with new password, then Co-Admin deactivates -> session immediately revoked & login blocked
        Cookie staffA1New = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"mia.alpha","password":"resetpass1"}"""))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("favori_session");

        mvc.perform(json(patch("/api/team/accounts/" + staffA1Id).cookie(coAdminA1),
                        """
                        {"active":false}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/auth/me").cookie(staffA1New))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"mia.alpha","password":"resetpass1"}"""))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // Co-Admin deletes Staff A2; Owner Admin resets Co-Admin A2 & deletes Co-Admin A1 (revoking Co-Admin A1 session)
        mvc.perform(delete("/api/team/accounts/" + staffA2Id).cookie(coAdminA1)).andExpect(status().isOk());
        mvc.perform(json(post("/api/team/accounts/" + coAdminA2Id + "/password").cookie(ownerA),
                        """
                        {"password":"newcoadmin99"}"""))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/team/accounts/" + coAdminA1Id).cookie(ownerA)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(coAdminA1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));

        // Owner B deletes Studio B -> Studio B's accounts & sessions are removed
        mvc.perform(delete("/api/studio").cookie(ownerB)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"bob@beta.vn","password":"password123"}"""))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void deleteStudioSucceedsWhenStudioHasRoomsBookingsSessionsQrLinksShiftsTasksAndTags() throws Exception {
        // Sign up Studio C with full operational records + Studio D to verify tenant isolation on delete
        Cookie ownerC = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Studio Gamma","ownerName":"Gamma Owner","email":"owner@gamma.vn","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getCookie("favori_session");
        Cookie ownerD = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Studio Delta","ownerName":"Delta Owner","email":"owner@delta.vn","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getCookie("favori_session");

        // Create Staff, Room, Booking+Session, QR Link, Shift, and Cleaning Task in Studio C
        mvc.perform(json(post("/api/team/accounts").cookie(ownerC),
                        """
                        {"loginId":"staff.gamma","displayName":"Gamma Staff","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated());
        Cookie staffC = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"staff.gamma","password":"secret1"}"""))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("favori_session");

        long roomC = om.readTree(mvc.perform(json(post("/api/rooms").cookie(ownerC),
                        """
                        {"name":"Gamma Room","description":"Main","backdropTheme":"White","defaultDurationMinutes":10}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();

        long bookingC = om.readTree(mvc.perform(json(post("/api/board/bookings").cookie(staffC),
                        """
                        {"guestName":"Gamma Guest","staffNote":"Test","segments":[{"roomId":%d,"scheduledStart":"10:00","durationMinutes":10}]}"""
                                .formatted(roomC)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("booking").path("id").asLong();

        String qrTokenC = om.readTree(mvc.perform(post("/api/board/bookings/" + bookingC + "/qr").cookie(staffC))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("token").asText();

        mvc.perform(json(post("/api/shifts").cookie(staffC), "{\"action\":\"IN\"}")).andExpect(status().isOk());
        long customTagC = om.readTree(mvc.perform(json(post("/api/task/tags").cookie(ownerC),
                        """
                        {"name":"Props","color":"#8b5e34"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("id").asLong();
        long taskC = om.readTree(mvc.perform(json(post("/api/task").cookie(ownerC),
                        """
                        {"title":"Evening Reset","tagId":%d,"reminderEnabled":false,"checklist":["Sweep floor"]}"""
                                .formatted(customTagC)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("task").path("id").asLong();
        mvc.perform(post("/api/task/" + taskC + "/complete").cookie(staffC)).andExpect(status().isOk());

        // Create a Room in Studio D to prove Studio D is unaffected
        mvc.perform(json(post("/api/rooms").cookie(ownerD),
                        """
                        {"name":"Delta Room","description":"","backdropTheme":"","defaultDurationMinutes":10}"""))
                .andExpect(status().isCreated());

        // Owner C deletes Studio C cleanly without FK cascade violation
        mvc.perform(delete("/api/studio").cookie(ownerC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        // Studio C accounts, sessions, and QR Link are completely gone
        mvc.perform(get("/api/auth/me").cookie(ownerC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(get("/api/guest/" + qrTokenC))
                .andExpect(status().isNotFound());

        // Studio D remains completely intact
        mvc.perform(get("/api/rooms").cookie(ownerD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(1))
                .andExpect(jsonPath("$.rooms[0].name").value("Delta Room"));
    }
}
