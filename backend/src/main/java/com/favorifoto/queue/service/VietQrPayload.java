package com.favorifoto.queue.service;

import java.nio.charset.StandardCharsets;

/**
 * Builds the text behind a dynamic VietQR transfer code (EMVCo TLV, NAPAS account transfer).
 * Built locally so no bank details are sent to a third-party QR service.
 */
public final class VietQrPayload {
    private VietQrPayload() {}

    public static String build(String bankBin, String accountNumber, long amountVnd, String content) {
        String beneficiary = tlv("00", bankBin) + tlv("01", accountNumber);
        String merchant = tlv("00", "A000000727") + tlv("01", beneficiary) + tlv("02", "QRIBFTTA");
        String body = tlv("00", "01")
                + tlv("01", "12")
                + tlv("38", merchant)
                + tlv("53", "704")
                + tlv("54", Long.toString(amountVnd))
                + tlv("58", "VN")
                + tlv("62", tlv("08", content))
                + "6304";
        return body + crc16(body);
    }

    private static String tlv(String tag, String value) {
        return tag + String.format("%02d", value.length()) + value;
    }

    /** CRC-16/CCITT-FALSE, as required by EMVCo tag 63. */
    static String crc16(String data) {
        int crc = 0xFFFF;
        for (byte b : data.getBytes(StandardCharsets.US_ASCII)) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
            }
            crc &= 0xFFFF;
        }
        return String.format("%04X", crc);
    }
}
