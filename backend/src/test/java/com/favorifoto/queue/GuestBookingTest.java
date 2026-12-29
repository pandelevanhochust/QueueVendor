package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Guest self-booking, slot holds, Themes, Packages and minute-precise scheduling (ADR-0004). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(GuestBookingTest.TestConfig.class)
@TestPropertySource(properties = {
        "app.local-media-dir=target/test-media"
})
class GuestBookingTest {
    private static final Instant TEN_AM = Instant.parse("2026-12-25T03:00:00Z");
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
    private static int sequence = 0;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired MutableClock clock;

    private Cookie owner;
    private String code;
    private long room;
    private long theme;
    private long pack;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    static class MutableClock extends Clock {
        volatile Instant now = TEN_AM;

        @Override public ZoneId getZone() { return ClockConfig.STUDIO_ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private record Reply(int status, JsonNode body) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeEach
    void studioWithOneFlexibleRoom() throws Exception {
        clock.now = TEN_AM;
        owner = signUp();
        room = send(owner, "/api/rooms", "{\"name\":\"Garden\"}").body().path("id").asLong();
        theme = send(owner, "/api/rooms/" + room + "/themes", "{\"name\":\"Botanical\"}").body().path("id").asLong();
        pack = createPackage("Couple", 2, 150000);
        code = read(owner, "/api/online-booking").body().path("bookingCode").asText();
    }

    // ---- guest flow without payment ----

    @Test
    void guestBooksAndStaffSeeAnUnseenOnlineBookingOnTheBoard() throws Exception {
        Reply booked = book("+84 901 234 567", "10:35");
        assertEquals(201, booked.status());
        assertEquals("BOOKED", booked.body().path("status").asText());

        JsonNode ticket = read(null, "/api/guest/" + booked.body().path("guestToken").asText()).body();
        assertEquals(1, ticket.at("/booking/ticketNumber").asInt());
        assertEquals("Botanical", ticket.at("/booking/sessions/0/themeName").asText());
        assertEquals("NOT_REQUIRED", ticket.at("/booking/paymentStatus").asText());
        assertFalse(ticket.toString().contains("0901234567"));

        JsonNode board = board();
        JsonNode booking = board.at("/bookings/0");
        assertEquals("BOOKING_LINK", booking.path("source").asText());
        assertEquals("0901234567", booking.path("guestPhone").asText());
        assertTrue(booking.path("unseen").asBoolean());
        assertEquals(15, board.at("/sessions/0/durationMinutes").asInt());
        assertEquals(2, board.at("/sessions/0/shootCount").asInt());

        String seen = "{\"bookingIds\":[" + booking.path("id").asLong() + "]}";
        assertTrue(send(owner, "/api/board/online-bookings/seen", seen).body().path("changed").asBoolean());
        assertFalse(send(owner, "/api/board/online-bookings/seen", seen).body().path("changed").asBoolean());
        assertFalse(board().at("/bookings/0/unseen").asBoolean());
    }

    @Test
    void slotsWithinThirtyMinutesAreRefusedEvenWhenAskedForDirectly() throws Exception {
        assertEquals("SLOT_TOO_SOON", book("0901234567", "10:29").code());
        assertEquals("SLOT_TOO_SOON", book("0901234567", "09:00").code());
        assertEquals("10:35", slots().get(0));
        assertEquals(201, book("0901234567", "10:30").status());

        clock.now = TEN_AM.plusSeconds(1);
        assertEquals("SLOT_TOO_SOON", book("0901234567", "10:30").code());
        // Staff serve people already at the counter, so the limit does not apply to them.
        assertEquals(201, staffBook("10:05", null).status());
    }

    @Test
    void suggestedSlotsPackAgainstBookedBlocksAndCatalogCountsWaiting() throws Exception {
        assertEquals(201, staffBook("10:42", theme).status());
        // 10:35 no longer fits 15 minutes; the next one starts exactly where the 10-minute block ends.
        assertEquals("10:52", slots().get(0));

        JsonNode catalog = read(null, "/api/public/studios/" + code).body();
        assertEquals(1, catalog.at("/rooms/0/waitingCount").asInt());
        assertEquals(1, catalog.at("/rooms/0/themes/0/waitingCount").asInt());
        assertEquals("10:52", catalog.at("/rooms/0/nextStart").asText());
        assertEquals(15, catalog.at("/rooms/0/minutesByPackage/" + pack).asInt());
    }

    @Test
    void bookingLinkClosesWithoutPackagesOrWhenSwitchedOffAndOldLinksStopWorking() throws Exception {
        patchJson("/api/online-booking/packages/" + pack, "{\"active\":false}");
        assertFalse(read(null, "/api/public/studios/" + code).body().path("bookingOpen").asBoolean());
        assertEquals("PACKAGE_NOT_FOUND", book("0901234567", "11:00").code());

        patchJson("/api/online-booking/packages/" + pack, "{\"active\":true}");
        patchJson("/api/online-booking", "{\"onlineBookingEnabled\":false}");
        assertEquals("ONLINE_BOOKING_CLOSED", book("0901234567", "11:00").code());

        String next = send(owner, "/api/online-booking/link", "{}").body().path("bookingCode").asText();
        assertEquals("BOOKING_LINK_NOT_FOUND", read(null, "/api/public/studios/" + code).code());
        assertEquals(200, read(null, "/api/public/studios/" + next).status());
    }

    @Test
    void invalidGuestInputIsRefused() throws Exception {
        assertEquals("INVALID_PHONE", book("123", "11:00").code());
        assertEquals("THEME_REQUIRED", bookWith("0901234567", "11:00", null).code());
        assertEquals("OUTSIDE_OPERATING_HOURS", book("0901234567", "20:50").code());

        long otherRoom = send(owner, "/api/rooms", "{\"name\":\"Retro\"}").body().path("id").asLong();
        long otherTheme = send(owner, "/api/rooms/" + otherRoom + "/themes", "{\"name\":\"80s\"}")
                .body().path("id").asLong();
        assertEquals("THEME_NOT_FOUND", bookWith("0901234567", "11:00", otherTheme).code());
    }

    @Test
    void onePhoneNumberCanHoldThreeActiveBookings() throws Exception {
        for (String start : List.of("11:00", "11:20", "11:40")) assertEquals(201, book("0901234567", start).status());
        assertEquals("PHONE_BOOKING_LIMIT", book("+84901234567", "12:00").code());
        long session = board().at("/sessions/0/id").asLong();
        send(owner, "/api/board/sessions/" + session + "/cancel", "{}");
        assertEquals(201, book("0901234567", "12:00").status());
    }

    // ---- payment ----

    @Test
    void unpaidCheckoutHoldsTheSlotAndBecomesATicketOnceConfirmed() throws Exception {
        enablePayment();
        Reply held = book("0901234567", "11:00");
        assertEquals("AWAITING_PAYMENT", held.body().path("status").asText());
        String checkout = "/api/public/checkouts/" + held.body().path("checkoutToken").asText();

        JsonNode view = read(null, checkout).body();
        assertEquals("OPEN", view.path("status").asText());
        assertTrue(view.at("/transfer/qrPayload").asText().contains(view.path("paymentRef").asText()));
        JsonNode board = board();
        assertEquals(0, board.path("bookings").size());
        assertEquals("11:00", board.at("/holds/0/scheduledStart").asText());

        assertEquals("SLOT_HELD_ONLINE", staffBook("11:05", null).code());
        assertEquals("SLOT_HELD_ONLINE", book("0907654321", "11:10").code());
        assertFalse(slots().contains("11:00"));
        assertEquals("ROOM_HAS_ACTIVE_SESSIONS", send(owner, "/api/rooms/" + room + "/archive", "{}").code());

        String token = held.body().path("checkoutToken").asText();
        Reply submitted = send(null, checkout + "/confirm", "{}");
        assertEquals("AWAITING_VERIFICATION", submitted.body().path("status").asText());
        // Must remain completely off the Queue Board until Staff confirm payment
        board = board();
        assertEquals(0, board.path("bookings").size());
        assertEquals(1, board.path("pendingCheckouts").size());

        Reply confirmed = send(owner, "/api/board/checkouts/" + token + "/confirm-payment", "{}");
        assertEquals(200, confirmed.status());
        String ticket = confirmed.body().path("guestToken").asText();
        assertFalse(ticket.isBlank());
        board = board();
        assertEquals(1, board.path("bookings").size());
        assertEquals(0, board.path("holds").size());
        assertEquals("PAID", board.at("/bookings/0/paymentStatus").asText());
        assertEquals("PAID", read(null, "/api/guest/" + ticket).body().at("/booking/paymentStatus").asText());
    }

    @Test
    void anExpiredHoldFreesTheSlotAndHidesBankDetails() throws Exception {
        enablePayment();
        String first = "/api/public/checkouts/" + book("0901234567", "11:00").body().path("checkoutToken").asText();
        String second = "/api/public/checkouts/" + book("0901234567", "11:20").body().path("checkoutToken").asText();
        clock.now = TEN_AM.plus(Duration.ofMinutes(10));

        JsonNode expired = read(null, first).body();
        assertEquals("EXPIRED", expired.path("status").asText());
        assertTrue(expired.path("transfer").isMissingNode());

        assertEquals(201, staffBook("11:00", null).status());
        Reply lost = send(null, first + "/confirm", "{}");
        assertEquals("CHECKOUT_EXPIRED", lost.code());
        assertTrue(lost.body().at("/params/paymentRef").asText().startsWith("FF"));
        // Strict 10-min expiry (ADR-0005): expired OPEN checkouts cannot confirm even if slot is still free.
        assertEquals("CHECKOUT_EXPIRED", send(null, second + "/confirm", "{}").code());
    }

    @Test
    void goingBackReleasesTheSlotAtOnce() throws Exception {
        enablePayment();
        String checkout = "/api/public/checkouts/" + book("0901234567", "11:00").body().path("checkoutToken").asText();
        assertEquals("CANCELED", send(null, checkout + "/cancel", "{}").body().path("status").asText());
        assertEquals("CHECKOUT_EXPIRED", send(null, checkout + "/confirm", "{}").code());
        assertEquals(201, book("0907654321", "11:00").status());
    }

    @Test
    void paymentNeedsBankDetailsAndIsSkippedForFreePackages() throws Exception {
        assertEquals("BANK_DETAILS_INVALID", patchJson("/api/online-booking", "{\"paymentEnabled\":true}").code());
        enablePayment();
        assertEquals("BANK_DETAILS_INVALID", patchJson("/api/online-booking", "{\"bankAccountNumber\":\"\"}").code());
        pack = createPackage("Free trial", 1, 0);
        assertEquals("BOOKED", book("0901234567", "11:00").body().path("status").asText());
    }

    // ---- concurrency ----

    @Test
    void simultaneousGuestsNeverShareASlotOrATicketNumber() throws Exception {
        List<Callable<Reply>> sameSlot = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String phone = "090000000" + i;
            sameSlot.add(() -> book(phone, "11:00"));
        }
        assertEquals(1, runTogether(sameSlot).stream().filter(r -> r.status() == 201).count());

        List<Callable<Reply>> differentSlots = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String phone = "091000000" + i;
            String start = (12 + i) + ":00";
            differentSlots.add(() -> book(phone, start));
        }
        for (Reply r : runTogether(differentSlots)) assertEquals(201, r.status(), r.body().toString());
        TreeSet<Integer> tickets = new TreeSet<>();
        board().path("bookings").forEach(b -> tickets.add(b.path("ticketNumber").asInt()));
        assertEquals(new TreeSet<>(List.of(1, 2, 3, 4, 5, 6, 7)), tickets);
    }

    @Test
    void doubleTappingConfirmCreatesOneBooking() throws Exception {
        enablePayment();
        String checkout = "/api/public/checkouts/" + book("0901234567", "11:00").body().path("checkoutToken").asText();
        List<Callable<Reply>> taps = new ArrayList<>();
        for (int i = 0; i < 5; i++) taps.add(() -> send(null, checkout + "/confirm", "{}"));
        for (Reply r : runTogether(taps)) assertEquals("BOOKED", r.body().path("status").asText());
        assertEquals(1, board().path("bookings").size());
    }

    // ---- rooms, themes, minute-precise board ----

    @Test
    void roomsSwitchBetweenFlexibleAndFixedDuration() throws Exception {
        JsonNode flexible = read(owner, "/api/rooms").body().at("/rooms/0");
        assertFalse(flexible.path("fixedDuration").asBoolean());
        assertEquals(10, flexible.path("defaultDurationMinutes").asInt());
        assertEquals(7, flexible.path("sessionMinMinutes").asInt());

        JsonNode fixed = patchJson("/api/rooms/" + room, "{\"fixedDuration\":true,\"defaultDurationMinutes\":12}").body();
        assertEquals(12, fixed.path("defaultDurationMinutes").asInt());
        assertEquals(12, fixed.path("sessionMinMinutes").asInt());
        assertEquals("INVALID_DURATION",
                patchJson("/api/rooms/" + room, "{\"fixedDuration\":true,\"defaultDurationMinutes\":121}").code());
        assertEquals(10, patchJson("/api/rooms/" + room, "{\"fixedDuration\":false}")
                .body().path("defaultDurationMinutes").asInt());
    }

    @Test
    void staffPlaceAndSlideBlocksToAnyMinute() throws Exception {
        assertEquals(201, staffBook("10:07", null).status());
        assertEquals("SLOT_CONFLICT", staffBook("10:16", null).code());
        Reply second = staffBook("10:17", theme);
        assertEquals(201, second.status());
        String move = "/api/board/sessions/" + second.body().at("/sessions/0/id").asLong() + "/move";
        assertEquals("09:57", send(owner, move, "{\"scheduledStart\":\"09:57\"}")
                .body().at("/session/scheduledStart").asText());
        assertEquals("SLOT_CONFLICT", send(owner, move, "{\"scheduledStart\":\"09:58\"}").code());

        long other = send(owner, "/api/rooms", "{\"name\":\"Retro\"}").body().path("id").asLong();
        JsonNode moved = send(owner, move, "{\"roomId\":" + other + ",\"scheduledStart\":\"09:58\"}").body();
        assertTrue(moved.at("/session/themeName").isNull());
    }

    @Test
    void themePreviewsUploadReplaceAndDisappearWithTheTheme() throws Exception {
        assertEquals("IMAGE_TYPE_UNSUPPORTED", upload(owner, theme, "<svg onload=alert(1)>".getBytes()).code());
        assertEquals("IMAGE_TOO_LARGE", upload(owner, theme, new byte[5 * 1024 * 1024 + 1]).code());
        assertEquals("THEME_NOT_FOUND", upload(signUp(), theme, PNG).code());

        String first = upload(owner, theme, PNG).body().path("previewUrl").asText();
        MockHttpServletResponse image = mvc.perform(get(first)).andReturn().getResponse();
        assertEquals("image/png", image.getContentType());
        assertTrue(image.getHeader("Cache-Control").contains("immutable"));
        assertEquals(first, board().at("/rooms/0/themes/0/previewUrl").asText());

        String second = upload(owner, theme, PNG).body().path("previewUrl").asText();
        assertEquals(404, mvc.perform(get(first)).andReturn().getResponse().getStatus());

        assertEquals(201, book("0901234567", "11:00").status());
        assertEquals(200, call(delete("/api/themes/" + theme).cookie(owner)).status());
        assertEquals(404, mvc.perform(get(second)).andReturn().getResponse().getStatus());
        JsonNode board = board();
        assertEquals("Botanical", board.at("/sessions/0/themeName").asText());
        assertEquals("", board.at("/rooms/0/backdropTheme").asText());
    }

    @Test
    void mediaEndpointStaysInsideItsFolder() throws Exception {
        for (String path : List.of("../../pom.xml", "..%2F..%2Fpom.xml", "themes/../../../pom.xml")) {
            int status = mvc.perform(get(java.net.URI.create("/api/public/media/" + path)))
                    .andReturn().getResponse().getStatus();
            assertTrue(status >= 400, path + " -> " + status);
        }
    }

    @Test
    void setupIsAdminOnlyAndScopedToItsStudio() throws Exception {
        send(owner, "/api/team/accounts",
                "{\"loginId\":\"staff" + sequence + "\",\"displayName\":\"Mia\",\"role\":\"STAFF\",\"password\":\"secret123\"}");
        Cookie staff = mvc.perform(json(post("/api/auth/login"),
                        "{\"loginId\":\"staff" + sequence + "\",\"password\":\"secret123\"}"))
                .andReturn().getResponse().getCookie("favori_session");
        assertEquals(403, read(staff, "/api/online-booking").status());
        assertEquals(403, send(staff, "/api/rooms/" + room + "/themes", "{\"name\":\"X\"}").status());
        assertEquals(401, read(null, "/api/online-booking").status());

        Cookie stranger = signUp();
        assertEquals(404, send(stranger, "/api/rooms/" + room + "/themes", "{\"name\":\"X\"}").status());
        assertEquals(404, call(delete("/api/online-booking/packages/" + pack).cookie(stranger)).status());
        book("0901234567", "11:00");
        long booking = board().at("/bookings/0/id").asLong();
        assertEquals(404, send(stranger, "/api/board/bookings/" + booking + "/payment-verified", "{}").status());
    }

    @Test
    void deletingAStudioRemovesItsOnlineBookingData() throws Exception {
        enablePayment();
        String checkout = "/api/public/checkouts/" + book("0901234567", "11:00").body().path("checkoutToken").asText();
        send(null, checkout + "/confirm", "{}");
        book("0901234567", "11:20");
        Reply deleted = call(delete("/api/studio").cookie(owner));
        assertEquals(200, deleted.status(), deleted.body().toString());
        assertEquals(404, read(null, checkout).status());
        assertEquals(404, read(null, "/api/public/studios/" + code).status());
    }

    // ---- helpers ----

    private Cookie signUp() throws Exception {
        int n = ++sequence;
        return mvc.perform(json(post("/api/auth/signup"),
                        "{\"studioName\":\"Studio %d\",\"ownerName\":\"Owner\",\"email\":\"o%d@example.com\",\"password\":\"password123\"}"
                                .formatted(n, n)))
                .andReturn().getResponse().getCookie("favori_session");
    }

    private void enablePayment() throws Exception {
        assertEquals(200, patchJson("/api/online-booking",
                "{\"paymentEnabled\":true,\"bankBin\":\"970436\",\"bankAccountNumber\":\"0123 456 789\",\"bankAccountName\":\"NGUYEN VAN A\"}")
                .status());
    }

    private long createPackage(String name, int shoots, long price) throws Exception {
        return send(owner, "/api/online-booking/packages",
                "{\"name\":\"%s\",\"shootCount\":%d,\"priceVnd\":%d}".formatted(name, shoots, price))
                .body().path("id").asLong();
    }

    private Reply book(String phone, String start) throws Exception {
        return bookWith(phone, start, theme);
    }

    private Reply bookWith(String phone, String start, Long themeId) throws Exception {
        // A separate address per call keeps the rate limit out of tests about other rules.
        return call(json(post("/api/public/studios/" + code + "/bookings"),
                "{\"guestPhone\":\"%s\",\"roomId\":%d,\"themeId\":%s,\"packageId\":%d,\"scheduledStart\":\"%s\"}"
                        .formatted(phone, room, themeId, pack, start))
                .header("X-Forwarded-For", java.util.UUID.randomUUID().toString()));
    }

    private Reply staffBook(String start, Long themeId) throws Exception {
        return send(owner, "/api/board/bookings",
                "{\"guestName\":\"Walk-in\",\"segments\":[{\"roomId\":%d,\"scheduledStart\":\"%s\",\"themeId\":%s}]}"
                        .formatted(room, start, themeId));
    }

    private List<String> slots() throws Exception {
        List<String> out = new ArrayList<>();
        read(null, "/api/public/studios/" + code + "/slots?roomId=" + room + "&packageId=" + pack)
                .body().path("slots").forEach(s -> out.add(s.path("start").asText()));
        return out;
    }

    private JsonNode board() throws Exception {
        return read(owner, "/api/board").body();
    }

    private Reply upload(Cookie cookie, long themeId, byte[] data) throws Exception {
        return call(multipart(HttpMethod.PUT, "/api/themes/" + themeId + "/preview")
                .file(new MockMultipartFile("file", "photo.png", "image/png", data)).cookie(cookie));
    }

    private Reply read(Cookie cookie, String url) throws Exception {
        return call(cookie == null ? get(url) : get(url).cookie(cookie));
    }

    private Reply send(Cookie cookie, String url, String body) throws Exception {
        MockHttpServletRequestBuilder req = json(post(url), body);
        return call(cookie == null ? req : req.cookie(cookie));
    }

    private Reply patchJson(String url, String body) throws Exception {
        return call(json(patch(url), body).cookie(owner));
    }

    private Reply call(MockHttpServletRequestBuilder req) throws Exception {
        MockHttpServletResponse res = mvc.perform(req).andReturn().getResponse();
        return new Reply(res.getStatus(), om.readTree(res.getContentAsByteArray()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static List<Reply> runTogether(List<Callable<Reply>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            List<Reply> out = new ArrayList<>();
            for (Future<Reply> f : pool.invokeAll(calls)) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
