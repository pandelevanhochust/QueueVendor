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

    private static final String BOARD = """
            {"options":[{"room":"R","label":"A","slots":{"10:30":{"number":21,"name":"Lan","status":"waiting"},
                                                         "10:50":{"number":22,"name":"Huy","status":"waiting"},
                                                         "11:30":{"number":23,"name":"Test","status":"waiting"}}}],
             "nextGuest":24,"checkedIn":["Mia Lê"],"activeGuest":null}""";

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void authSchemaAndFullFlow() throws Exception {
        // --- everything staff-facing is locked before anyone logs in
        mvc.perform(get("/api/state")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/state"), BOARD)).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/attendance"), "{\"name\":\"x\",\"action\":\"in\"}")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/guest-link"), "{\"number\":1,\"room\":\"R\",\"label\":\"A\",\"time\":\"10:30\"}"))
                .andExpect(status().isUnauthorized());

        // --- Studio Owner Admin signs up, then creates a Staff account
        Cookie owner = mvc.perform(json(post("/api/auth/signup"),
                        """
                        {"studioName":"Favori Flow Studio","ownerName":"Minh Owner","email":"owner@flow.vn","password":"password123"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getCookie("favori_session");

        mvc.perform(json(post("/api/team/accounts"),
                        """
                        {"loginId":"mia","displayName":"Mia","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isUnauthorized());

        var created = mvc.perform(json(post("/api/team/accounts").cookie(owner),
                        """
                        {"loginId":"mia.le","displayName":"Mia Lê","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isCreated()).andReturn();
        long staffId = om.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mvc.perform(json(post("/api/team/accounts").cookie(owner),
                        """
                        {"loginId":"MIA.LE","displayName":"Mia Duplicate","role":"STAFF","password":"secret1"}"""))
                .andExpect(status().isConflict());
        mvc.perform(json(post("/api/team/accounts").cookie(owner),
                        """
                        {"loginId":"bo","displayName":"Bo","role":"STAFF","password":"123"}"""))
                .andExpect(status().isBadRequest());

        // --- unified login for Staff (case-insensitive loginId), wrong password rejected
        mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"mia.le","password":"nope"}"""))
                .andExpect(status().isUnauthorized());
        var login = mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"MIA.LE","password":"secret1"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.account.displayName").value("Mia Lê"))
                .andExpect(jsonPath("$.account.role").value("STAFF"))
                .andReturn();
        Cookie staff = login.getResponse().getCookie("favori_session");
        mvc.perform(get("/api/auth/me").cookie(staff)).andExpect(jsonPath("$.authenticated").value(true));
        mvc.perform(get("/api/auth/me")).andExpect(jsonPath("$.authenticated").value(false));

        // --- Staff can use the board; Staff cannot touch admin endpoints (403 Forbidden)
        mvc.perform(json(post("/api/state").cookie(staff), BOARD)).andExpect(status().isOk());
        mvc.perform(get("/api/state").cookie(staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextGuest").value(24))
                .andExpect(jsonPath("$.options[0].slots['10:30'].number").value(21));
        mvc.perform(get("/api/manager/storage").cookie(staff)).andExpect(status().isForbidden());
        mvc.perform(get("/api/team/accounts").cookie(staff)).andExpect(status().isForbidden());
        // staff may not delete a round
        mvc.perform(json(post("/api/state").cookie(staff),
                        "{\"options\":[{\"room\":\"R\",\"label\":\"A\",\"slots\":{}}]}")).andExpect(status().isForbidden());

        // --- attendance is recorded under the logged-in staff display name, not the typed one
        mvc.perform(json(post("/api/attendance").cookie(staff), "{\"name\":\"Someone Else\",\"action\":\"in\",\"at\":\"08:30\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state.checkedIn[0]").value("Mia Lê"))
                .andExpect(jsonPath("$.state.checkedIn.length()").value(1));
        mvc.perform(json(post("/api/attendance").cookie(staff), "{\"name\":\"\",\"action\":\"bad\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/manager/storage").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance[0].name").value("Mia Lê"));

        // --- guest QR link (staff), public guest view is anonymized & studio-scoped
        var createdRoom = mvc.perform(json(post("/api/rooms").cookie(owner),
                        """
                        {"name":"Flow Room","description":"Main room","backdropTheme":"Cream","defaultDurationMinutes":10}"""))
                .andExpect(status().isCreated()).andReturn();
        long flowRoomId = om.readTree(createdRoom.getResponse().getContentAsString()).path("id").asLong();
        var bookingLan = mvc.perform(json(post("/api/board/bookings").cookie(staff),
                        """
                        {"guestName":"Lan","staffNote":"","segments":[{"roomId":%d,"scheduledStart":"10:30","durationMinutes":10}]}"""
                                .formatted(flowRoomId)))
                .andExpect(status().isCreated()).andReturn();
        long lanBookingId = om.readTree(bookingLan.getResponse().getContentAsString()).path("booking").path("id").asLong();
        mvc.perform(json(post("/api/board/bookings").cookie(staff),
                        """
                        {"guestName":"Huy","staffNote":"","segments":[{"roomId":%d,"scheduledStart":"10:50","durationMinutes":10}]}"""
                                .formatted(flowRoomId)))
                .andExpect(status().isCreated());

        var link = mvc.perform(post("/api/board/bookings/" + lanBookingId + "/qr").cookie(staff))
                .andExpect(status().isCreated()).andReturn();
        JsonNode body = om.readTree(link.getResponse().getContentAsString());
        String token = body.get("token").asText();
        assertEquals("http://test.local/guest?token=" + token, body.get("url").asText());
        String guestJson = mvc.perform(get("/api/guest/" + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.studioName").value("Favori Flow Studio"))
                .andExpect(jsonPath("$.booking.ticketNumber").value(1))
                .andExpect(jsonPath("$.booking.guestName").value("Lan"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(guestJson.contains("Huy"));
        mvc.perform(json(post("/api/guest/" + token + "/rating"), "{\"rating\":\"happy\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + token + "/rating"), "{\"rating\":\"bogus\"}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/guest/nope")).andExpect(status().isNotFound());

        // --- Owner Admin: rooms, reset password kills the staff session, delete account
        mvc.perform(json(post("/api/manager/rooms").cookie(owner),
                        "{\"options\":[{\"room\":\"R2\",\"label\":\"A\",\"sourceIndex\":0}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options[0].room").value("R2"));
        mvc.perform(json(post("/api/team/accounts/" + staffId + "/password").cookie(owner), "{\"password\":\"newsecret\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/state").cookie(staff)).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"mia.le","password":"newsecret"}"""))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/team/accounts/" + staffId).cookie(owner)).andExpect(status().isOk());
        mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"mia.le","password":"newsecret"}"""))
                .andExpect(status().isUnauthorized());

        // --- Owner Admin session alone can also use board endpoints
        mvc.perform(get("/api/state").cookie(owner)).andExpect(status().isOk());

        // --- live board: revisions, polling and legacy round actions (room is "R2" after the rename above)
        long rev0 = om.readTree(mvc.perform(get("/api/state").cookie(owner)).andReturn().getResponse().getContentAsString())
                .get("revision").asLong();
        mvc.perform(get("/api/state").param("since", String.valueOf(rev0)).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unchanged").value(true));

        // start / finish respect room order; double-start is refused
        mvc.perform(post("/api/board/rounds/22/start").cookie(owner)).andExpect(status().isConflict()); // #21 is earlier
        mvc.perform(post("/api/board/rounds/21/start").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:30'].status").value("on air"));
        mvc.perform(post("/api/board/rounds/21/start").cookie(owner)).andExpect(status().isConflict());
        mvc.perform(post("/api/board/rounds/21/finish").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:30'].status").value("done"));
        mvc.perform(post("/api/board/rounds/21/finish").cookie(owner)).andExpect(status().isOk()); // idempotent
        mvc.perform(post("/api/board/rounds/22/start").cookie(owner)).andExpect(status().isOk());
        mvc.perform(post("/api/board/rounds/22/expire").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:50'].status").value("remind"));
        mvc.perform(post("/api/board/rounds/999/start").cookie(owner)).andExpect(status().isNotFound());

        // move: free slot ok, slot within 10 min of another round refused, override is admin-only
        mvc.perform(json(post("/api/board/rounds/23/move").cookie(owner), "{\"time\":\"10:55\"}"))
                .andExpect(status().isConflict());
        mvc.perform(json(post("/api/board/rounds/23/move").cookie(owner), "{\"time\":\"11:10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state.options[0].slots['11:10'].number").value(23));
        mvc.perform(json(post("/api/board/rounds/23/move"), "{\"time\":\"11:15\",\"override\":true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/board/rounds/23/move").cookie(owner), "{\"time\":\"10:55\",\"override\":true}"))
                .andExpect(status().isOk());

        // a whole-board save built on a stale revision is refused instead of overwriting
        mvc.perform(json(post("/api/state").cookie(owner),
                        "{\"options\":[{\"room\":\"R2\",\"label\":\"A\",\"slots\":{}}],\"baseRevision\":" + rev0 + "}"))
                .andExpect(status().isConflict());

        // --- brute-force throttle scoped per (loginId, clientIp)
        for (int i = 0; i < 5; i++) {
            mvc.perform(json(post("/api/auth/login"),
                            """
                            {"loginId":"ghost.user","password":"wrongpass"}"""))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(json(post("/api/auth/login"),
                        """
                        {"loginId":"ghost.user","password":"wrongpass"}"""))
                .andExpect(status().isTooManyRequests());

        // --- sessions are persisted, and only a hash of the cookie token is stored
        assertTrue(sessionRepo.count() > 0);
        assertFalse(sessionRepo.existsById(owner.getValue()));
        // an expired session row is rejected (and removed)
        var rows = sessionRepo.findAll();
        rows.forEach(r -> r.setExpiresAt(Instant.now().minusSeconds(5)));
        sessionRepo.saveAll(rows);
        mvc.perform(get("/api/state").cookie(owner)).andExpect(status().isUnauthorized());
    }

    @Test
    void openApiDocsListTheApi() throws Exception {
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
                .andExpect(jsonPath("$.paths['/api/state']").exists())
                .andExpect(jsonPath("$.paths['/api/board']").exists())
                .andExpect(jsonPath("$.paths['/api/board/bookings']").exists())
                .andExpect(jsonPath("$.paths['/api/board/bookings/{bookingId}/qr']").exists())
                .andExpect(jsonPath("$.paths['/api/guest/{token}']").exists())
                .andExpect(jsonPath("$.paths['/health']").exists())
                .andExpect(jsonPath("$.paths['/guest']").doesNotExist())
                .andExpect(jsonPath("$.components.securitySchemes.sessionCookie.name").value("favori_session"));
    }
}
