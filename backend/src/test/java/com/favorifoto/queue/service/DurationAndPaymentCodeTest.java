package com.favorifoto.queue.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.service.RoomSchedule.Interval;
import java.util.List;
import org.junit.jupiter.api.Test;

class DurationAndPaymentCodeTest {
    private static Room room(boolean fixed, int minutes) {
        Room r = new Room();
        r.setFixedDuration(fixed);
        r.setDefaultDurationMinutes(minutes);
        return r;
    }

    @Test
    void flexibleRoomSumsSevenMinuteShootsAndRoundsUpToFive() {
        Room flexible = room(false, 10);
        int[] expected = {10, 15, 25, 30, 35, 45};
        for (int shoots = 1; shoots <= expected.length; shoots++) {
            assertEquals(expected[shoots - 1], SessionDurationPolicy.minutesFor(flexible, shoots), shoots + " shoots");
        }
    }

    @Test
    void fixedRoomKeepsItsExactMinutesForOneShootAndRoundsSeveral() {
        assertEquals(12, SessionDurationPolicy.minutesFor(room(true, 12), 1));
        assertEquals(25, SessionDurationPolicy.minutesFor(room(true, 12), 2));
        assertEquals(30, SessionDurationPolicy.minutesFor(room(true, 15), 2));
    }

    @Test
    void freeStartsPackAgainstNeighbouringBlocks() {
        // Busy 10:07-10:17 and 10:30-11:00, open from 09:55 until 11:20.
        List<Integer> starts = RoomSchedule.freeStarts(
                List.of(new Interval(607, 617), new Interval(630, 660)), 595, 680, 10);
        assertEquals(List.of(595, 617, 660, 670), starts);
    }

    @Test
    void vietQrChecksumMatchesTheStandard() {
        // CRC-16/CCITT-FALSE check value, then the dynamic account-transfer example published by NAPAS.
        assertEquals("29B1", VietQrPayload.crc16("123456789"));
        assertEquals("2E2E", VietQrPayload.crc16(
                "00020101021238570010A00000072701270006970403011300110123456780208QRIBFTTA"
                        + "530370454061800005802VN62340107NPS68690819thanh toan don hang6304"));
    }

    @Test
    void vietQrCarriesAccountAmountAndReference() {
        String payload = VietQrPayload.build("970403", "0011012345678", 180000, "FF7KQ2MX");
        assertEquals("00020101021238570010A00000072701270006970403011300110123456780208QRIBFTTA"
                + "530370454061800005802VN62120808FF7KQ2MX6304", payload.substring(0, payload.length() - 4));
    }

    @Test
    void phoneNumbersAreNormalized() {
        assertEquals("0901234567", GuestBookingService.normalizePhone("+84 901 234 567"));
        assertEquals("0901234567", GuestBookingService.normalizePhone("090.123.4567"));
        assertEquals("+6591234567", GuestBookingService.normalizePhone("+65 9123 4567"));
        assertThrows(ApiException.class, () -> GuestBookingService.normalizePhone("12345"));
        assertThrows(ApiException.class, () -> GuestBookingService.normalizePhone(null));
    }
}
