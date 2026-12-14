package dev.lumen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Provides query completion suggestions based on known apps, files, and aliases.
 */
public final class QueryCompletions {

    private QueryCompletions() {
    }

    /** A completion suggestion with optional description. */
    public record Completion(String suggestion, String description) {
    }

    /**
     * Gets completions for a partial query.
     * Returns up to 10 suggestions sorted by relevance.
     */
    public static List<Completion> suggest(String partialQuery) {
        if (partialQuery == null || partialQuery.isEmpty()) {
            return recentSuggestions();
        }

        String normalized = SearchText.normalize(partialQuery.trim());
        if (normalized.isEmpty()) {
            return recentSuggestions();
        }

        List<Completion> results = new ArrayList<>();

        // 1. Match against known apps (with synonyms)
        for (String app : SynonymRegistry.knownApps()) {
            String appLower = app.toLowerCase();
            if (appLower.startsWith(normalized) || appLower.contains(" " + normalized + " ")) {
                results.add(new Completion(app, "App"));
                if (results.size() >= 8) break;
            }
        }

        // 2. Match against acronyms (e.g., "vsc" -> "Visual Studio Code")
        for (String app : SynonymRegistry.knownApps()) {
            String acronym = SearchText.acronym(app);
            if (acronym.startsWith(normalized) || SearchText.containsCompact(acronym, normalized)) {
                Completion existing = results.stream()
                        .filter(c -> c.suggestion().equals(app))
                        .findFirst()
                        .orElse(null);
                if (existing == null) {
                    results.add(new Completion(app, "App"));
                    if (results.size() >= 10) break;
                }
            }
        }

        // 3. Common file patterns
        List<Completion> filePatterns = filePatternsForQuery(normalized);
        for (Completion pattern : filePatterns) {
            results.add(pattern);
            if (results.size() >= 10) break;
        }

        return results;
    }

    /**
     * Gets completions based on recent usage.
     */
    private static List<Completion> recentSuggestions() {
        // TODO: Integrate with UsageStore for actual recent items
        List<Completion> results = new ArrayList<>();
        results.add(new Completion("chrome", "Google Chrome"));
        results.add(new Completion("vsc", "Visual Studio Code"));
        results.add(new Completion("report", "Search report files"));
        results.add(new Completion("settings", "Windows Settings"));
        results.add(new Completion("powershell", "Windows PowerShell"));
        return results;
    }

    /**
     * Gets file pattern suggestions.
     */
    private static List<Completion> filePatternsForQuery(String query) {
        List<Completion> results = new ArrayList<>();

        if (query.isEmpty() || query.length() < 3) {
            results.add(new Completion("report ext:txt", "Text reports"));
            results.add(new Completion("report ext:pdf", "PDF reports"));
        }

        if (query.contains("doc") || query.isEmpty()) {
            results.add(new Completion("document", "Document files"));
        }

        return results;
    }

    /**
     * Checks if a query is a known partial that should be auto-completed.
     */
    public static boolean isPartialForKnownQuery(String partial) {
        if (partial == null || partial.isEmpty()) {
            return false;
        }

        String normalized = SearchText.normalize(partial);

        // Check against known apps
        for (String app : SynonymRegistry.knownApps()) {
            String appLower = app.toLowerCase();
            if (appLower.startsWith(normalized)) {
                return true;
            }
            // Check synonyms
            String canonical = SynonymRegistry.getCanonical(normalized);
            if (canonical != null) {
                String canonicalLower = canonical.toLowerCase();
                if (canonicalLower.startsWith(normalized)) {
                    return true;
                }
            }
        }

        return false;
    }
}