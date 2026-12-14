package dev.lumen.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registry of query synonyms and aliases for improved matching.
 * Maps common query variations to their canonical forms.
 */
public final class SynonymRegistry {

    private SynonymRegistry() {
    }

    /** Known app synonyms: variation -> canonical name */
    private static final Map<String, String> APP_SYNONYMS = createSynonymsMap();

    @SuppressWarnings("unchecked")
    private static Map<String, String> createSynonymsMap() {
        java.util.Map<String, String> map = new java.util.LinkedHashMap<>();
        map.put("visual studio code", "visual studio code");
        map.put("vs code", "visual studio code");
        map.put("vscode", "visual studio code");
        map.put("vsc", "visual studio code");
        map.put("google chrome", "google chrome");
        map.put("chrome", "google chrome");
        map.put("mozilla firefox", "firefox");
        map.put("firefox", "firefox");
        map.put("microsoft edge", "microsoft edge");
        map.put("edge", "microsoft edge");
        map.put("adobe reader", "adobe reader");
        map.put("acrobat", "adobe reader");
        map.put("notepad", "notepad");
        map.put("notepad++", "notepad++");
        map.put("calculator", "calculator");
        map.put("calc", "calculator");
        map.put("powershell", "powershell");
        map.put("posh", "powershell");
        map.put("terminal", "terminal");
        map.put("cmd", "cmd");
        map.put("command prompt", "cmd");
        map.put("windows terminal", "windows terminal");
        map.put("wt", "windows terminal");
        map.put("git bash", "git bash");
        map.put("slack", "slack");
        map.put("spotify", "spotify");
        map.put("discord", "discord");
        map.put("steam", "steam");
        map.put("task manager", "task manager");
        map.put("taskmgr", "task manager");
        map.put("settings", "settings");
        map.put("paint", "paint");
        map.put("paint 3d", "paint");
        map.put("snipping tool", "snipping tool");
        map.put("snip", "snipping tool");
        map.put("onenote", "onenote");
        map.put("microsoft onenote", "onenote");
        map.put("youtube", "youtube");
        return Map.copyOf(map);
    }

    /**
     * Gets all known app synonyms.
     */
    public static Set<String> knownAppSynonyms() {
        return APP_SYNONYMS.keySet();
    }

    /**
     * Normalizes a query by resolving synonyms to canonical forms.
     * For example: "chrome" -> "google chrome", "vs code" -> "visual studio code"
     */
    public static String normalizeWithSynonyms(String query) {
        if (query == null || query.isEmpty()) {
            return query;
        }

        String normalized = SearchText.normalize(query);

        // Check if the entire query matches a synonym
        String canonical = APP_SYNONYMS.get(normalized);
        if (canonical != null) {
            return canonical;
        }

        // Check for partial matches (query contains a synonym)
        for (Map.Entry<String, String> entry : APP_SYNONYMS.entrySet()) {
            String variation = entry.getKey();
            String replacement = entry.getValue();
            if (normalized.equals(variation) || normalized.contains(" " + variation + " ")) {
                return normalized.replace(variation, replacement);
            }
            // Handle prefix matches (e.g., "chrome" at start of "open chrome")
            if (normalized.startsWith(variation + " ")) {
                return replacement + normalized.substring(variation.length());
            }
            // Handle suffix matches
            if (normalized.endsWith(" " + variation)) {
                return normalized.substring(0, normalized.length() - variation.length()) + " " + replacement;
            }
        }

        return normalized;
    }

    /**
     * Checks if a title matches a query, considering synonyms.
     * E.g., query "chrome" should match title "Google Chrome"
     */
    public static boolean matchesWithSynonyms(String query, String title) {
        if (title == null || query == null) {
            return false;
        }

        String normalizedQuery = SearchText.normalize(query);
        String normalizedTitle = SearchText.normalize(title);

        // Direct match
        if (normalizedTitle.contains(normalizedQuery)) {
            return true;
        }

        // Check if query is a synonym of a word in the title
        String canonicalQuery = APP_SYNONYMS.get(normalizedQuery);
        if (canonicalQuery != null && normalizedTitle.contains(canonicalQuery)) {
            return true;
        }

        // Check if any word in the query is a synonym
        String[] words = normalizedQuery.split("\\s+");
        for (String word : words) {
            String canonical = APP_SYNONYMS.get(word);
            if (canonical != null && normalizedTitle.contains(canonical)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Gets the canonical form for a query term, if known.
     */
    public static String getCanonical(String term) {
        return APP_SYNONYMS.get(SearchText.normalize(term));
    }

    /**
     * Returns all known canonical app names.
     */
    public static List<String> knownApps() {
        return List.of(
                "google chrome",
                "visual studio code",
                "firefox",
                "notepad",
                "notepad++",
                "calculator",
                "terminal",
                "powershell",
                "windows terminal",
                "cmd",
                "git bash",
                "slack",
                "spotify",
                "discord",
                "steam",
                "task manager",
                "settings",
                "paint",
                "snipping tool",
                "youtube",
                "microsoft edge",
                "adobe reader",
                "onenote"
        );
    }
}