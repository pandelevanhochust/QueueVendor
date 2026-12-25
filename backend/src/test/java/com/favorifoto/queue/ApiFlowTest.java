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
                                                         "10:50":{"number":22,"name":"Huy","status":"waiting"}}}],
             "nextGuest":23,"checkedIn":["Mia Lê"],"activeGuest":null}""";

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

        // --- manager setup, then creates a staff account
        Cookie manager = mvc.perform(json(post("/api/manager/setup"), "{\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("favori_manager");
        mvc.perform(json(post("/api/manager/staff"), "{\"name\":\"Mia\",\"password\":\"secret1\"}"))
                .andExpect(status().isUnauthorized());
        var created = mvc.perform(json(post("/api/manager/staff").cookie(manager), "{\"name\":\"Mia Lê\",\"password\":\"secret1\"}"))
                .andExpect(status().isCreated()).andReturn();
        long staffId = om.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(json(post("/api/manager/staff").cookie(manager), "{\"name\":\"mia lê\",\"password\":\"secret1\"}"))
                .andExpect(status().isConflict());
        mvc.perform(json(post("/api/manager/staff").cookie(manager), "{\"name\":\"Bo\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest());

        // --- staff login (case-insensitive name), wrong password rejected
        mvc.perform(json(post("/api/staff/login"), "{\"name\":\"Mia Lê\",\"password\":\"nope\"}"))
                .andExpect(status().isUnauthorized());
        var login = mvc.perform(json(post("/api/staff/login"), "{\"name\":\"MIA LÊ\",\"password\":\"secret1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Mia Lê")).andReturn();
        Cookie staff = login.getResponse().getCookie("favori_staff");
        mvc.perform(get("/api/staff/status").cookie(staff)).andExpect(jsonPath("$.authenticated").value(true));
        mvc.perform(get("/api/staff/status")).andExpect(jsonPath("$.authenticated").value(false));

        // --- staff can use the board; staff cannot touch manager endpoints
        mvc.perform(json(post("/api/state").cookie(staff), BOARD)).andExpect(status().isOk());
        mvc.perform(get("/api/state").cookie(staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextGuest").value(23))
                .andExpect(jsonPath("$.options[0].slots['10:30'].number").value(21));
        mvc.perform(get("/api/manager/storage").cookie(staff)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/manager/staff").cookie(staff)).andExpect(status().isUnauthorized());
        // staff may not delete a round
        mvc.perform(json(post("/api/state").cookie(staff),
                        "{\"options\":[{\"room\":\"R\",\"label\":\"A\",\"slots\":{}}]}")).andExpect(status().isForbidden());

        // --- attendance is recorded under the logged-in staff name, not the typed one
        mvc.perform(json(post("/api/attendance").cookie(staff), "{\"name\":\"Someone Else\",\"action\":\"in\",\"at\":\"08:30\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state.checkedIn[0]").value("Mia Lê"))
                .andExpect(jsonPath("$.state.checkedIn.length()").value(1));
        mvc.perform(json(post("/api/attendance").cookie(staff), "{\"name\":\"\",\"action\":\"bad\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/manager/storage").cookie(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance[0].name").value("Mia Lê"));

        // --- guest link (staff), guest view is public but hides other guests' names
        var link = mvc.perform(json(post("/api/guest-link").cookie(staff),
                        "{\"number\":21,\"name\":\"Lan\",\"room\":\"R\",\"label\":\"A\",\"time\":\"10:30\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode body = om.readTree(link.getResponse().getContentAsString());
        String token = body.get("token").asText();
        assertEquals("http://test.local/guest?token=" + token, body.get("url").asText());
        mvc.perform(get("/api/guest/" + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.guest.number").value(21))
                .andExpect(jsonPath("$.options[0].slots['10:30'].name").value("Lan"))
                .andExpect(jsonPath("$.options[0].slots['10:50'].name").value(""));
        mvc.perform(json(post("/api/guest/" + token + "/rating"), "{\"rating\":\"happy\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/guest/" + token + "/rating"), "{\"rating\":\"bogus\"}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/guest/nope")).andExpect(status().isNotFound());

        // --- manager: rooms, reset password kills the staff session, delete account
        mvc.perform(json(post("/api/manager/rooms").cookie(manager),
                        "{\"options\":[{\"room\":\"R2\",\"label\":\"A\",\"sourceIndex\":0}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options[0].room").value("R2"));
        mvc.perform(json(post("/api/manager/staff/" + staffId + "/password").cookie(manager), "{\"password\":\"newsecret\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/state").cookie(staff)).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/staff/login"), "{\"name\":\"Mia Lê\",\"password\":\"newsecret\"}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/manager/staff/" + staffId).cookie(manager)).andExpect(status().isOk());
        mvc.perform(json(post("/api/staff/login"), "{\"name\":\"Mia Lê\",\"password\":\"newsecret\"}"))
                .andExpect(status().isUnauthorized());

        // --- a manager session alone can also use staff endpoints
        mvc.perform(get("/api/state").cookie(manager)).andExpect(status().isOk());

        // --- live board: revisions, polling and atomic actions (room is "R2" after the rename above)
        long rev0 = om.readTree(mvc.perform(get("/api/state").cookie(manager)).andReturn().getResponse().getContentAsString())
                .get("revision").asLong();
        mvc.perform(get("/api/state").param("since", String.valueOf(rev0)).cookie(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unchanged").value(true));

        // book two consecutive rounds; a second device asking for the same slot loses with 409
        mvc.perform(json(post("/api/board/bookings").cookie(manager),
                        "{\"room\":\"R2\",\"label\":\"A\",\"time\":\"11:30\",\"rounds\":2,\"name\":\"Test\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.number").value(23))
                .andExpect(jsonPath("$.state.options[0].slots['11:30'].number").value(23))
                .andExpect(jsonPath("$.state.options[0].slots['11:40'].number").value(24))
                .andExpect(jsonPath("$.state.nextGuest").value(25));
        mvc.perform(json(post("/api/board/bookings").cookie(manager),
                        "{\"room\":\"R2\",\"label\":\"A\",\"time\":\"11:35\",\"rounds\":1,\"name\":\"Late\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/state").param("since", String.valueOf(rev0)).cookie(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options").exists());

        // start / finish respect room order; double-start is refused
        mvc.perform(post("/api/board/rounds/22/start").cookie(manager)).andExpect(status().isConflict()); // #21 is earlier
        mvc.perform(post("/api/board/rounds/21/start").cookie(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:30'].status").value("on air"));
        mvc.perform(post("/api/board/rounds/21/start").cookie(manager)).andExpect(status().isConflict());
        mvc.perform(post("/api/board/rounds/21/finish").cookie(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:30'].status").value("done"));
        mvc.perform(post("/api/board/rounds/21/finish").cookie(manager)).andExpect(status().isOk()); // idempotent
        mvc.perform(post("/api/board/rounds/22/start").cookie(manager)).andExpect(status().isOk());
        mvc.perform(post("/api/board/rounds/22/expire").cookie(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:50'].status").value("remind"));
        mvc.perform(post("/api/board/rounds/999/start").cookie(manager)).andExpect(status().isNotFound());

        // move: free slot ok, slot within 10 min of another round refused, override is manager-only
        mvc.perform(json(post("/api/board/rounds/23/move").cookie(manager), "{\"time\":\"10:55\"}"))
                .andExpect(status().isConflict());
        mvc.perform(json(post("/api/board/rounds/23/move").cookie(manager), "{\"time\":\"11:10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state.options[0].slots['11:10'].number").value(23));
        mvc.perform(json(post("/api/board/rounds/23/move"), "{\"time\":\"11:15\",\"override\":true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/board/rounds/23/move").cookie(manager), "{\"time\":\"10:55\",\"override\":true}"))
                .andExpect(status().isOk());

        // a whole-board save built on a stale revision is refused instead of overwriting
        mvc.perform(json(post("/api/state").cookie(manager),
                        "{\"options\":[{\"room\":\"R2\",\"label\":\"A\",\"slots\":{}}],\"baseRevision\":" + rev0 + "}"))
                .andExpect(status().isConflict());

        // --- brute-force throttle: 1 failure already counted since the last success, so 4 more reach the limit of 5
        for (int i = 0; i < 4; i++) {
            mvc.perform(json(post("/api/staff/login"), "{\"name\":\"ghost\",\"password\":\"wrongpass\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(json(post("/api/staff/login"), "{\"name\":\"ghost\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isTooManyRequests());

        // --- sessions are persisted, and only a hash of the cookie token is stored
        assertTrue(sessionRepo.count() > 0);
        assertFalse(sessionRepo.existsById(manager.getValue()));
        // an expired session row is rejected (and removed)
        var rows = sessionRepo.findAll();
        rows.forEach(r -> r.setExpiresAt(Instant.now().minusSeconds(5)));
        sessionRepo.saveAll(rows);
        mvc.perform(get("/api/state").cookie(manager)).andExpect(status().isUnauthorized());
    }

    @Test
    void openApiDocsListTheApi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Favori Foto Queue API"))
                .andExpect(jsonPath("$.paths['/api/state']").exists())
                .andExpect(jsonPath("$.paths['/api/board/bookings']").exists())
                .andExpect(jsonPath("$.paths['/api/guest/{token}']").exists())
                .andExpect(jsonPath("$.paths['/api/manager/staff/{id}']").exists())
                .andExpect(jsonPath("$.paths['/health']").exists())
                .andExpect(jsonPath("$.paths['/guest']").doesNotExist())
                .andExpect(jsonPath("$.components.securitySchemes.staffCookie.name").value("favori_staff"));
    }
}
