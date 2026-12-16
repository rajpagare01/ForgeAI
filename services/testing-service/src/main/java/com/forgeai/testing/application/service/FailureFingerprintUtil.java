package com.forgeai.testing.application.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class FailureFingerprintUtil {

    private static final Pattern ISO_TIMESTAMP = Pattern.compile("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?");
    private static final Pattern UUID_PATTERN = Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b");
    private static final Pattern HEX_ADDRESS = Pattern.compile("@?(?:0x)?[0-9a-fA-F]{6,16}\\b");
    private static final Pattern JAVA_LINE_NUMBER = Pattern.compile("(?<=\\.(?:java|kt|ts|tsx|js|jsx|py)):\\d+");
    private static final Pattern PLAIN_LINE_NUMBER = Pattern.compile(":\\d+(?=\\)?(?:\\s|$))");
    private static final Pattern NUMERIC_TOKEN = Pattern.compile("\\b\\d{2,}\\b");

    private FailureFingerprintUtil() {}

    public static String computeFingerprint(String errorMessage, String stackTrace) {
        String normalizedMsg = normalizeText(firstMeaningfulLine(errorMessage));
        String normalizedStack = extractTopFrames(stackTrace, 5);
        String basis = (normalizedMsg + "|" + normalizedStack).trim();
        if (basis.equals("|") || basis.isBlank()) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(basis.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String extractTopFrames(String stackTrace, int maxFrames) {
        if (stackTrace == null || stackTrace.isBlank()) {
            return "";
        }
        return Arrays.stream(stackTrace.split("\\R"))
                .map(String::trim)
                .filter(line -> !line.isBlank())
                .limit(maxFrames)
                .map(FailureFingerprintUtil::normalizeText)
                .collect(Collectors.joining("|"));
    }

    private static String firstMeaningfulLine(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        return Arrays.stream(message.split("\\R"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .findFirst()
                .orElse("");
    }

    public static String normalizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String s = ISO_TIMESTAMP.matcher(raw).replaceAll("<TS>");
        s = UUID_PATTERN.matcher(s).replaceAll("<UUID>");
        s = JAVA_LINE_NUMBER.matcher(s).replaceAll(":<LINE>");
        s = PLAIN_LINE_NUMBER.matcher(s).replaceAll(":<LINE>");
        s = HEX_ADDRESS.matcher(s).replaceAll("<ADDR>");
        s = NUMERIC_TOKEN.matcher(s).replaceAll("<NUM>");
        s = s.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        return s;
    }
}
