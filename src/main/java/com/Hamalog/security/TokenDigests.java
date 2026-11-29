package com.Hamalog.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * 무작위 토큰 만들기와 SHA-256 해시 (refresh token·탈퇴 복구 토큰은 원문 대신 해시로 저장한다)
 */
public final class TokenDigests {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private TokenDigests() {}

    /** SHA-256 소문자 hex (64자). MySQL SHA2(x, 256) 과 같은 값 */
    public static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 256비트 무작위 값의 소문자 hex (64자) */
    public static String randomHex256() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
