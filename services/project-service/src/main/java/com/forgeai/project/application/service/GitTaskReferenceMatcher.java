package com.forgeai.project.application.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Token-boundary and clause-scoped parser for Git commit messages, PR titles/bodies,
 * and branch names referencing project task keys (e.g. {@code FQA-101}).
 */
public final class GitTaskReferenceMatcher {

    private static final Pattern EXTRACT_KEY_PATTERN = Pattern.compile(
            "(?<![A-Z0-9_-])([A-Z][A-Z0-9]{1,9}-\\d+)(?![A-Z0-9_]|-\\d)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern COMPLETION_KEYWORD_PATTERN = Pattern.compile(
            "(?i)(?<![A-Z0-9_])(?:fix|fixes|fixed|close|closes|closed|resolve|resolves|resolved|complete|completes|completed|done)(?![A-Z0-9_])"
    );

    private static final Pattern CLAUSE_BREAK_PATTERN = Pattern.compile(
            "(?i)"
                    + "[.;!\\r\\n()\\[\\]]+"
                    + "|,\\s*(?!(?:(?:and|&)\\s+)?#?[A-Z][A-Z0-9]{1,9}-\\d+(?![A-Z0-9_]|-\\d))"
                    + "|(?=\\b(?:related\\s+to|relates\\s+to|refs?(?:\\b|:)|references?\\b|see\\b|mentions?\\b|touches\\b|updates?\\b|updating\\b|for\\s+(?:tracking|context|reference)\\b|part\\s+of\\b|work(?:ing)?\\s+on\\b|progress\\s+on\\b|alongside\\b|while\\b|but\\b|however\\b|without\\b|wip\\b|partial(?:ly)?\\b)\\b)"
    );

    private static final Pattern NON_CLOSING_PREFIX_PATTERN = Pattern.compile(
            "(?i)^\\s*(?:related\\s+to|relates\\s+to|refs?(?:\\b|:)|references?\\b|see\\b|mentions?\\b|touches\\b|updates?\\b|updating\\b|part\\s+of\\b|work(?:ing)?\\s+on\\b|progress\\s+on\\b|alongside\\b|wip\\b|partial(?:ly)?\\b)"
    );

    private static final Pattern NEGATION_OR_PARTIAL_PATTERN = Pattern.compile(
            "(?i)\\b(?:not|never|wip|partial|partially|doesn't|don't|didn't|won't|cannot|can't)\\b"
    );

    private GitTaskReferenceMatcher() {
    }

    /**
     * Returns true when {@code taskKey} appears as a standalone token in {@code text},
     * rejecting substring collisions like {@code FQA-1010} or {@code FQA-101-2} for {@code FQA-101}.
     */
    public static boolean containsExactKey(String text, String taskKey) {
        if (text == null || taskKey == null || taskKey.isBlank()) {
            return false;
        }
        String trimmed = taskKey.trim();
        Pattern exact = Pattern.compile(
                "(?<![A-Z0-9_])" + Pattern.quote(trimmed) + "(?![A-Z0-9_]|-\\d)",
                Pattern.CASE_INSENSITIVE
        );
        return exact.matcher(text).find();
    }

    /**
     * Boundary-aware identifier matcher used by traceability search/linking,
     * preserving compact forms (e.g. {@code REQ1} for {@code REQ-1}) without substring collisions
     * ({@code REQ-10} / {@code FQA-1010} will not match {@code REQ-1} / {@code FQA-101}).
     */
    public static boolean containsExactIdentifierVariant(String haystack, String needle) {
        if (haystack == null || needle == null || needle.isBlank()) {
            return false;
        }
        String trimmed = needle.trim();
        if (containsExactKey(haystack, trimmed)) {
            return true;
        }
        String noHyphen = trimmed.replace("-", "");
        if (!noHyphen.equals(trimmed) && containsExactKey(haystack, noHyphen)) {
            return true;
        }
        String noUnderscore = trimmed.replace("_", "");
        return !noUnderscore.equals(trimmed) && containsExactKey(haystack, noUnderscore);
    }

    public static Set<String> extractTaskKeys(String text) {
        Set<String> keys = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return keys;
        }
        Matcher matcher = EXTRACT_KEY_PATTERN.matcher(text);
        while (matcher.find()) {
            keys.add(matcher.group(1).toUpperCase());
        }
        return keys;
    }

    /**
     * Returns true only if a completion keyword explicitly governs the clause mentioning {@code taskKey},
     * ensuring e.g. {@code "Fixes FQA-101, related to FQA-102"} marks {@code FQA-101} DONE while
     * leaving {@code FQA-102} non-completed.
     */
    public static boolean isTaskCompletedInText(String text, String taskKey) {
        if (!containsExactKey(text, taskKey)) {
            return false;
        }
        for (String clause : splitClauses(text)) {
            if (!containsExactKey(clause, taskKey)) {
                continue;
            }
            if (NON_CLOSING_PREFIX_PATTERN.matcher(clause).find()) {
                continue;
            }
            if (NEGATION_OR_PARTIAL_PATTERN.matcher(clause).find()) {
                continue;
            }
            if (COMPLETION_KEYWORD_PATTERN.matcher(clause).find()) {
                return true;
            }
        }
        return false;
    }

    private static List<String> splitClauses(String text) {
        String[] rawParts = CLAUSE_BREAK_PATTERN.split(text);
        List<String> clauses = new ArrayList<>(rawParts.length);
        for (String part : rawParts) {
            if (part != null && !part.isBlank()) {
                clauses.add(part.trim());
            }
        }
        return clauses;
    }
}
