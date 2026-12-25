package com.favorifoto.queue;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

@SpringBootTest
@AutoConfigureMockMvc
@Import(ClockDeterminismTest.MutableClockConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:favori_clock_test;DB_CLOSE_DELAY=-1"
})
class ClockDeterminismTest {
    @Autowired MockMvc mvc;
    @Autowired MutableClock mutableClock;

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

    @Test
    void injectedClockDrivesBoardTimestampsSessionExpiryAndThrottleWindow() throws Exception {
        Cookie owner = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"studioName":"Clock Studio","ownerName":"Clock Owner","email":"clock@studio.vn","password":"password123"}"""))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getCookie("favori_session");

        String board = """
                {"options":[{"room":"Studio 1","label":"A","slots":{"10:00":{"number":1,"name":"Lan","status":"waiting"}}}],
                 "nextGuest":2,"checkedIn":[],"activeGuest":null}""";
        mvc.perform(post("/api/state").cookie(owner).contentType(MediaType.APPLICATION_JSON).content(board))
                .andExpect(status().isOk());

        long expectedStartMillis = mutableClock.millis();
        mvc.perform(post("/api/board/rounds/1/start").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state.options[0].slots['10:00'].startedAt").value(expectedStartMillis));

        // 5 failed logins trigger 429 RATE_LIMITED with params.minutes = 15
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginId\":\"nobody\",\"password\":\"wrongpass\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"nobody\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.params.minutes").value(15));

        // Advance clock past 15 minutes: throttle clears deterministically without Thread.sleep
        mutableClock.advance(Duration.ofMinutes(16));
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"nobody\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isUnauthorized());

        // Advance clock past 12-hour session TTL: session expires deterministically
        mutableClock.advance(Duration.ofHours(13));
        mvc.perform(get("/api/state").cookie(owner))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }
}
