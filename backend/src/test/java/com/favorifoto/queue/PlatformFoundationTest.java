package com.favorifoto.queue;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_foundation_test;DB_CLOSE_DELAY=-1",
        "app.cors-allowed-origins=http://localhost:3000"
})
class PlatformFoundationTest {
    @Autowired MockMvc mvc;
    @Autowired(required = false) Clock studioClock;

    @Test
    void legacyHtmlForwardingRemovedWhileHealthRemains() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        mvc.perform(get("/"))
                .andExpect(status().isNotFound());

        mvc.perform(get("/guest"))
                .andExpect(status().isNotFound());
    }

    @Test
    void structuredErrorEnvelopeReturnedForApiAndBodyErrors() throws Exception {
        mvc.perform(get("/api/board"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.message").isNotEmpty());

        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-valid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.message").isNotEmpty());

        mvc.perform(get("/api/guest/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").isString())
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void openApiDocumentsStructuredErrorsAndAccurateCreatedStatusCodes() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.Error.properties.code").exists())
                .andExpect(jsonPath("$.components.schemas.Error.properties.params").exists())
                .andExpect(jsonPath("$.components.schemas.Error.properties.message").exists())
                .andExpect(jsonPath("$.paths['/api/auth/signup'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/team/accounts'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/board/bookings/{bookingId}/qr'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/state']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/manager/storage']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/guest-link']").doesNotExist())
                .andExpect(jsonPath("$.paths['/']").doesNotExist())
                .andExpect(jsonPath("$.paths['/guest']").doesNotExist());
    }

    @Test
    void studioClockBeanDefaultsToAsiaHoChiMinh() {
        assertNotNull(studioClock, "Expected an injectable java.time.Clock bean");
        assertEquals(ZoneId.of("Asia/Ho_Chi_Minh"), studioClock.getZone());
    }

    @Test
    void corsAllowsAllRestMethodsWithCredentials() throws Exception {
        for (String method : new String[]{"GET", "POST", "PUT", "PATCH", "DELETE"}) {
            mvc.perform(options("/api/board")
                            .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, method))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString(method)))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
        }
    }
}
