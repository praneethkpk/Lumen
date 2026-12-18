package dev.lumen.core;

/**
 * Fuzzy matching utilities for typo tolerance.
 *
 * <p>Adapted from quick-search's fuzzy matcher: uses optimized Levenshtein distance
 * with early exit and prefix matching for fast typing feedback.
 */
public final class FuzzyMatch {

    private FuzzyMatch() {
    }

    /**
     * Result of a fuzzy match check.
     */
    public record Result(boolean matches, int distance, int maxDistance) {
    }

    /**
     * Checks if a query fuzzy-matches a target string.
     * Uses Levenshtein distance with early exit for performance.
     *
     * @param query      the user's query (normalized)
     * @param target     the target string to match against (normalized)
     * @param maxDistance maximum allowed edit distance
     * @return true if within maxDistance edits
     */
    public static Result check(String query, String target, int maxDistance) {
        if (query == null || target == null) {
            return new Result(false, Integer.MAX_VALUE, maxDistance);
        }
        if (query.isEmpty()) {
            return new Result(true, 0, maxDistance);
        }
        if (target.isEmpty()) {
            return new Result(false, query.length(), maxDistance);
        }

        // Quick exact prefix check first (fast path)
        if (target.startsWith(query)) {
            return new Result(true, 0, maxDistance);
        }

        int distance = levenshteinDistance(query, target, maxDistance);
        return new Result(distance <= maxDistance, distance, maxDistance);
    }

    /**
     * Checks if any word in the target starts with a fuzzy match of the query.
     * Useful for multi-word titles like "Visual Studio Code" matching "vsc" or "vs cod".
     */
    public static Result checkWordPrefix(String query, String target, int maxDistance) {
        if (query == null || target == null) {
            return new Result(false, Integer.MAX_VALUE, maxDistance);
        }
        if (query.isEmpty()) {
            return new Result(true, 0, maxDistance);
        }

        // Match the original \s+ boundaries without compiling a regex or allocating
        // a string for every path segment. Only plausible edits need a substring.
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < target.length();) {
            if (separator(target.charAt(i))) { i++; continue; }
            int start = i;
            while (i < target.length() && !separator(target.charAt(i))) i++;
            int length = i - start;
            if (length >= query.length() && target.startsWith(query, start))
                return new Result(true, 0, maxDistance);
            if (Math.abs(length - query.length()) > maxDistance) continue;
            int distance = levenshteinDistance(query, target.substring(start, i), maxDistance);
            if (distance <= maxDistance && distance < bestDistance) bestDistance = distance;
        }

        return new Result(bestDistance <= maxDistance, bestDistance == Integer.MAX_VALUE ? query.length() : bestDistance, maxDistance);
    }

    private static boolean separator(char c) {
        return c == ' ' || (c >= '\t' && c <= '\r');
    }

    /**
     * Computes the Levenshtein edit distance between two strings with early exit.
     * Returns maxDistance + 1 if the distance exceeds maxDistance.
     */
    private static int levenshteinDistance(String a, String b, int maxDistance) {
        int lenA = a.length();
        int lenB = b.length();

        // Quick bounds check
        if (Math.abs(lenA - lenB) > maxDistance) {
            return maxDistance + 1;
        }

        // Use single array for space efficiency
        int[] previous = new int[lenB + 1];
        int[] current = new int[lenB + 1];

        // Initialize previous row
        for (int j = 0; j <= lenB; j++) {
            previous[j] = j;
        }

        for (int i = 1; i <= lenA; i++) {
            current[0] = i;

            // Track minimum value in current row for early exit
            int minInRow = current[0];
            int startJ = Math.max(1, i - maxDistance);
            int endJ = Math.min(lenB, i + maxDistance);

            for (int j = 1; j <= lenB; j++) {
                if (j < startJ || j > endJ) {
                    current[j] = maxDistance + 1;
                    continue;
                }

                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(
                        Math.min(current[j - 1] + 1,      // insertion
                                previous[j] + 1),         // deletion
                        previous[j - 1] + cost            // substitution
                );

                // Transposition check
                if (i > 1 && j > 1
                        && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    current[j] = Math.min(current[j], previous[j - 2] + 1);
                }

                if (current[j] < minInRow) {
                    minInRow = current[j];
                }
            }

            // Early exit if entire row exceeds maxDistance
            if (minInRow > maxDistance) {
                return maxDistance + 1;
            }

            // Swap arrays
            int[] temp = previous;
            previous = current;
            current = temp;
        }

        return previous[lenB];
    }

    /**
     * Computes the maximum allowed edit distance based on query length.
     * Short queries: max 1 edit. Longer queries: scale up to 3.
     */
    public static int maxDistanceForQuery(String query) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        int len = query.length();
        if (len <= 3) return 1;
        if (len <= 6) return 2;
        return 3;
    }

    /**
     * Checks if two strings are similar within a fuzzy tolerance.
     * Convenience method for single-string matching.
     */
    public static boolean similar(String a, String b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        int maxDist = maxDistanceForQuery(a);
        return check(a, b, maxDist).matches();
    }
}