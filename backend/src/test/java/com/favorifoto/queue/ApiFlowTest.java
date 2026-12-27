package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.repo.AuthSessionRepository;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_test;DB_CLOSE_DELAY=-1",
        "app.public-url=http://test.local"
})
class ApiFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired AuthSessionRepository sessionRepo;

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void legacyEndpointsReturn404AndV2FullFlowWorksEndToEnd() throws Exception {
        // --- Legacy v1 endpoints are completely retired (ADR-0001 & ADR-0002)
        mvc.perform(get("/api/state")).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/state"), "{}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/manager/storage")).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/manager/rooms"), "{}")).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/attendance"), "{\"name\":\"x\",\"action\":\"in\"}")).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/guest-link"), "{\"number\":1}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/board/rounds/1/start")).andExpect(status().isNotFound());
        mvc.perform(get("/api/cleaning/status")).andExpect(status().isNotFound());

        // --- All v2 authenticated routes reject unauthenticated callers
        mvc.perform(get("/api/board")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/rooms")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/shifts/today")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/task")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/task/tags")).andExpect(status().isUnauthorized());

        // --- Studio Owner Admin signs up, creates Room + Staff account
        Cookie owner = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Flow Studio","ownerName":"Minh Owner","email":"owner@flow.vn","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getCookie("favori_session");

        var createdRoom = mvc.perform(json(post("/api/rooms").cookie(owner),
                        """
                        {"name":"Flow Room","description":"Main room","backdropTheme":"Cream","defaultDurationMinutes":10}"""))
                .andExpect(status().isCreated()).andReturn();
        long flowRoomId = om.readTree(createdRoom.getResponse().getContentAsString()).path("id").asLong();

        var createdStaff = mvc.perform(json(post("/api/team/accounts").cookie(owner),
                        """
                        {"loginId":"mia.le","displayName":"Mia Lê","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated()).andReturn();
        long staffId = om.readTree(createdStaff.getResponse().getContentAsString()).get("id").asLong();

        // --- Unified login for Staff (case-insensitive)
        Cookie staff = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"MIA.LE","password":"secret1"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.account.displayName").value("Mia Lê"))
                .andExpect(jsonPath("$.account.role").value("STAFF"))
                .andReturn().getResponse().getCookie("favori_session");

        // --- Staff cannot touch Admin routes
        mvc.perform(get("/api/team/accounts").cookie(staff)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports").cookie(staff)).andExpect(status().isForbidden());

        // --- Staff clocks IN, books two Guests, opens reusable QR Link, runs Session lifecycle
        mvc.perform(json(post("/api/shifts").cookie(staff), "{\"action\":\"IN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onDutyCount").value(1))
                .andExpect(jsonPath("$.onDuty[0].displayName").value("Mia Lê"));

        var bookingLan = mvc.perform(json(post("/api/board/bookings").cookie(staff),
                        """
                        {"guestName":"Lan","staffNote":"","segments":[{"roomId":%d,"scheduledStart":"10:30","durationMinutes":10}]}"""
                                .formatted(flowRoomId)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode lanNode = om.readTree(bookingLan.getResponse().getContentAsString());
        long lanBookingId = lanNode.path("booking").path("id").asLong();
        long lanSessionId = lanNode.path("sessions").get(0).path("id").asLong();

        mvc.perform(json(post("/api/board/bookings").cookie(staff),
                        """
                        {"guestName":"Huy","staffNote":"","segments":[{"roomId":%d,"scheduledStart":"10:50","durationMinutes":10}]}"""
                                .formatted(flowRoomId)))
                .andExpect(status().isCreated());

        var link = mvc.perform(post("/api/board/bookings/" + lanBookingId + "/qr").cookie(staff))
                .andExpect(status().isCreated()).andReturn();
        JsonNode linkBody = om.readTree(link.getResponse().getContentAsString());
        String token = linkBody.get("token").asText();
        assertEquals("http://test.local/guest?token=" + token, linkBody.get("url").asText());

        String guestJson = mvc.perform(get("/api/guest/" + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.studioName").value("Favori Flow Studio"))
                .andExpect(jsonPath("$.booking.ticketNumber").value(1))
                .andExpect(jsonPath("$.booking.guestName").value("Lan"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(guestJson.contains("Huy"));

        mvc.perform(post("/api/board/sessions/" + lanSessionId + "/start").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("ON_AIR"));
        mvc.perform(post("/api/board/sessions/" + lanSessionId + "/finish").cookie(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("DONE"));
        mvc.perform(json(post("/api/guest/" + token + "/rating"), "{\"rating\":\"happy\"}"))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + token + "/rating"), "{\"rating\":\"bogus\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/guest/nope")).andExpect(status().isNotFound());

        // --- Reset password revokes Staff session immediately; delete removes account
        mvc.perform(json(post("/api/team/accounts/" + staffId + "/password").cookie(owner), "{\"password\":\"newsecret\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/board").cookie(staff)).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/team/accounts/" + staffId).cookie(owner)).andExpect(status().isOk());

        // --- Session tokens are stored only as SHA-256 hashes; expired rows are rejected
        assertTrue(sessionRepo.count() > 0);
        assertFalse(sessionRepo.existsById(owner.getValue()));
        var rows = sessionRepo.findAll();
        rows.forEach(r -> r.setExpiresAt(Instant.now().minusSeconds(5)));
        sessionRepo.saveAll(rows);
        mvc.perform(get("/api/board").cookie(owner)).andExpect(status().isUnauthorized());
    }

    @Test
    void openApiDocsListV2EndpointsAndExcludeRetiredLegacyRoutes() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Favori Foto Queue API"))
                .andExpect(jsonPath("$.paths['/api/auth/signup']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/login']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/me']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/logout']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/password']").exists())
                .andExpect(jsonPath("$.paths['/api/team/accounts']").exists())
                .andExpect(jsonPath("$.paths['/api/team/accounts/{id}']").exists())
                .andExpect(jsonPath("$.paths['/api/studio/settings']").exists())
                .andExpect(jsonPath("$.paths['/api/operating-day/today']").exists())
                .andExpect(jsonPath("$.paths['/api/rooms']").exists())
                .andExpect(jsonPath("$.paths['/api/board']").exists())
                .andExpect(jsonPath("$.paths['/api/board/bookings']").exists())
                .andExpect(jsonPath("$.paths['/api/board/bookings/{bookingId}/qr']").exists())
                .andExpect(jsonPath("$.paths['/api/guest/{token}']").exists())
                .andExpect(jsonPath("$.paths['/api/shifts/today']").exists())
                .andExpect(jsonPath("$.paths['/api/task']").exists())
                .andExpect(jsonPath("$.paths['/api/task/tags']").exists())
                .andExpect(jsonPath("$.paths['/api/cleaning/status']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/guests']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/reports']").exists())
                .andExpect(jsonPath("$.paths['/health']").exists())
                .andExpect(jsonPath("$.paths['/api/state']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/manager/storage']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/manager/rooms']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/attendance']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/guest-link']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/board/rounds/{number}/start']").doesNotExist())
                .andExpect(jsonPath("$.paths['/guest']").doesNotExist())
                .andExpect(jsonPath("$.components.securitySchemes.sessionCookie.name").value("favori_session"));
    }
}
