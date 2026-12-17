package com.forgeai.identity.infrastructure.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

/**
 * Shared cryptographic helper utilities for IAM tokens, API keys, and HMAC challenge tokens.
 */
public final class IamCryptoUtil {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private IamCryptoUtil() {
    }

    public static String generateRandomUrlSafeToken(int numBytes) {
        byte[] bytes = new byte[numBytes];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String input) {
        if (input == null) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 hashing failed", e);
        }
    }

    public static String signChallengeToken(String secretMaterial, String payload) {
        byte[] key = sha256Bytes(secretMaterial);
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = hmacSha256UrlSafe(key, encodedPayload);
        return encodedPayload + "." + signature;
    }

    public static String verifyChallengeToken(String secretMaterial, String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot >= token.length() - 1) {
            return null;
        }
        String encodedPayload = token.substring(0, dot);
        String providedSig = token.substring(dot + 1);
        byte[] key = sha256Bytes(secretMaterial);
        String expectedSig = hmacSha256UrlSafe(key, encodedPayload);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                providedSig.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(encodedPayload);
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] sha256Bytes(String material) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest((material != null ? material : "forgeai-fallback-secret").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 failed", e);
        }
    }

    private static String hmacSha256UrlSafe(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 signing failed", e);
        }
    }

    /**
     * Generates an 8-char Base32 prefix + 32-char URL-safe secret API key: fai_<prefix>_<random>.
     */
    public static String[] generateApiKey() {
        String prefix = generateRandomUrlSafeToken(6).replace("-", "a").replace("_", "b");
        if (prefix.length() > 8) {
            prefix = prefix.substring(0, 8);
        }
        String random = generateRandomUrlSafeToken(24);
        String fullKey = "fai_" + prefix + "_" + random;
        return new String[]{prefix, fullKey, sha256Hex(fullKey)};
    }

    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }

    public static long currentUnixTime() {
        return Instant.now().getEpochSecond();
    }
}
