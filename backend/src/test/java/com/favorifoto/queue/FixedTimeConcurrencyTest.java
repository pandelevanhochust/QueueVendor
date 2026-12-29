package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Verifies PostgreSQL btree_gist exclusion constraint under 50 concurrent Fixed-Time Checkout requests.
 * Runs automatically whenever TEST_DB_URL points at a PostgreSQL instance.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedTimeConcurrencyTest.FixedClockConfig.class)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class FixedTimeConcurrencyTest {
    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedTestClock() {
            // 2026-12-25 10:00:00 GMT+7 so 18:00 is always well past the 30-min lead time
            return Clock.fixed(Instant.parse("2026-12-25T03:00:00Z"), ClockConfig.STUDIO_ZONE);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;

    @Test
    void fiftyParallelFixedTimeRequestsYieldExactlyOneReservation() throws Exception {
        Cookie owner = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"studioName":"Race Studio","ownerName":"Owner","email":"race@studio.vn","password":"password123"}"""))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getCookie("favori_session");

        var roomRes = mvc.perform(post("/api/rooms").cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Booth 1","defaultDurationMinutes":15,"changeoverMinutes":2,"maxFixedPerHour":2}"""))
                .andExpect(status().isCreated()).andReturn();
        long roomId = om.readTree(roomRes.getResponse().getContentAsString()).path("id").asLong();

        var pkgRes = mvc.perform(post("/api/online-booking/packages").cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Solo","shootCount":1,"priceVnd":100000,"active":true}"""))
                .andExpect(status().isCreated()).andReturn();
        long packageId = om.readTree(pkgRes.getResponse().getContentAsString()).path("id").asLong();

        var settingsRes = mvc.perform(patch("/api/online-booking").cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onlineBookingEnabled":true,"paymentEnabled":true,"bankBin":"970436","bankAccountNumber":"1234567890","bankAccountName":"FAVORI"}"""))
                .andExpect(status().isOk()).andReturn();
        String code = om.readTree(settingsRes.getResponse().getContentAsString()).path("bookingCode").asText();

        int concurrency = 50;
        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        AtomicInteger created = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < concurrency; i++) {
            final int idx = i;
            tasks.add(() -> {
                gate.await();
                String phone = String.format("090%07d", 1000000 + idx);
                int status = mvc.perform(post("/api/public/studios/" + code + "/bookings")
                                .header("X-Forwarded-For", "10.0.0." + (idx % 250 + 1))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"guestPhone":"%s","guestName":"Guest %d","roomId":%d,"packageId":%d,"scheduledStart":"18:00","bookingType":"FIXED_TIME"}"""
                                        .formatted(phone, idx, roomId, packageId)))
                        .andReturn().getResponse().getStatus();
                if (status == 201) created.incrementAndGet();
                else if (status == 409) conflicts.incrementAndGet();
                return null;
            });
        }

        List<Future<Void>> futures = new ArrayList<>();
        for (Callable<Void> task : tasks) futures.add(pool.submit(task));
        gate.countDown();
        for (Future<Void> f : futures) f.get();
        pool.shutdownNow();

        assertEquals(1, created.get(), "Exactly one Fixed-Time Checkout must win the btree_gist reservation");
        assertEquals(concurrency - 1, conflicts.get(), "All other 49 concurrent attempts must receive 409 Conflict");
    }
}
