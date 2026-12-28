package com.favorifoto.queue.service;

import java.security.SecureRandom;
import java.util.Base64;

/** Unguessable values used in public links and transfer references. */
final class PublicTokens {
    private static final SecureRandom RANDOM = new SecureRandom();
    /** No 0/O/1/I/L so people can read the value aloud or retype it. */
    private static final String READABLE = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

    private PublicTokens() {}

    static String urlToken() {
        byte[] raw = new byte[18];
        RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    static String readable(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) sb.append(READABLE.charAt(RANDOM.nextInt(READABLE.length())));
        return sb.toString();
    }
}
