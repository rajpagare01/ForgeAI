package com.forgeai.project.application.service;

/**
 * Deterministic base-36 lexicographic rank generator (LexoRank-style)
 * for O(1) Kanban card reordering within a column without rewriting all rows.
 */
public final class LexoRankUtil {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";
    private static final int BASE = ALPHABET.length();
    private static final char MIN_CHAR = ALPHABET.charAt(0);
    private static final char MAX_CHAR = ALPHABET.charAt(BASE - 1);
    public static final String DEFAULT_RANK = "m";

    private LexoRankUtil() {
    }

    /**
     * Computes a rank string strictly between {@code prev} and {@code next}
     * in standard ASCII lexicographical order (using lowercase base-36 chars).
     */
    public static String between(String prev, String next) {
        String left = normalize(prev);
        String right = normalize(next);

        if (left == null && right == null) {
            return DEFAULT_RANK;
        }
        if (left == null) {
            return before(right);
        }
        if (right == null) {
            return after(left);
        }
        if (left.compareTo(right) >= 0) {
            // Fallback when column ranks are equal or out of order: extend after left
            return after(left);
        }

        StringBuilder out = new StringBuilder();
        int maxLen = Math.max(left.length(), right.length());
        for (int i = 0; i < maxLen; i++) {
            int lVal = i < left.length() ? indexOf(left.charAt(i)) : 0;
            int rVal = i < right.length() ? indexOf(right.charAt(i)) : BASE;

            if (rVal - lVal > 1) {
                int mid = lVal + (rVal - lVal) / 2;
                out.append(ALPHABET.charAt(mid));
                return out.toString();
            }

            // Characters are adjacent or equal: copy left char and continue deeper
            out.append(ALPHABET.charAt(lVal));
            if (rVal - lVal == 1) {
                // Find midpoint suffix above left's remainder
                String leftRest = (i + 1 < left.length()) ? left.substring(i + 1) : "";
                return out + after(leftRest.isEmpty() ? "0" : leftRest);
            }
        }
        return left + "i";
    }

    public static String before(String rank) {
        String r = normalize(rank);
        if (r == null || r.isEmpty()) {
            return "g";
        }
        for (int i = 0; i < r.length(); i++) {
            int val = indexOf(r.charAt(i));
            if (val > 1) {
                return r.substring(0, i) + ALPHABET.charAt(val / 2);
            }
        }
        return "0".repeat(r.length()) + "i";
    }

    public static String after(String rank) {
        String l = normalize(rank);
        if (l == null || l.isEmpty()) {
            return "s";
        }
        int last = l.length() - 1;
        int val = indexOf(l.charAt(last));
        if (val < BASE - 2) {
            int nextVal = val + Math.max(1, (BASE - 1 - val) / 2);
            return l.substring(0, last) + ALPHABET.charAt(nextVal);
        }
        return l + "i";
    }

    private static String normalize(String rank) {
        if (rank == null || rank.isBlank()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (char c : rank.trim().toLowerCase().toCharArray()) {
            if (ALPHABET.indexOf(c) >= 0) {
                sb.append(c);
            }
        }
        if (sb.isEmpty()) {
            return null;
        }
        return sb.length() > 60 ? sb.substring(0, 60) : sb.toString();
    }

    private static int indexOf(char c) {
        int idx = ALPHABET.indexOf(c);
        if (idx >= 0) return idx;
        if (c < MIN_CHAR) return 0;
        if (c > MAX_CHAR) return BASE - 1;
        return BASE / 2;
    }
}
