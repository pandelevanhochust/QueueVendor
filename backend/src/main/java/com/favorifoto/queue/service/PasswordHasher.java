package com.favorifoto.queue.service;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** PBKDF2-HMAC-SHA256, hex-encoded salt and hash. */
final class PasswordHasher {
    private static final int ITERATIONS = 240_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {}

    static String newSalt() {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return HexFormat.of().formatHex(salt);
    }

    static String hash(String password, String saltHex) {
        try {
            byte[] out = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(password.toCharArray(), HexFormat.of().parseHex(saltHex), ITERATIONS, 256))
                    .getEncoded();
            return HexFormat.of().formatHex(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean matches(String password, String saltHex, String expectedHashHex) {
        return MessageDigest.isEqual(hash(password, saltHex).getBytes(), expectedHashHex.getBytes());
    }
}
