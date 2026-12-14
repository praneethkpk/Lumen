package dev.lumen.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Represents a group of search results organized by item kind.
 * Preserves order of groups and provides easy access to results by type.
 */
public final class GroupedResults {

    /** A group of results with a specific kind and header label. */
    public record Group(ItemKind kind, String header, List<Hit> hits) {
        public Group(ItemKind kind, String header, List<Hit> hits) {
            this.kind = kind;
            this.header = header;
            this.hits = List.copyOf(hits);
        }

        public boolean isEmpty() {
            return hits.isEmpty();
        }
    }

    private final List<Group> groups;
    private final Map<ItemKind, Group> byKind;

    private GroupedResults(List<Group> groups) {
        this.groups = List.copyOf(groups);
        Map<ItemKind, Group> map = new LinkedHashMap<>();
        for (Group g : groups) {
            map.put(g.kind(), g);
        }
        this.byKind = Map.copyOf(map);
    }

    /** Creates an empty grouped result set. */
    public static GroupedResults empty() {
        return new GroupedResults(List.of());
    }

    /** Groups results by their item kind. */
    public static GroupedResults groupByKind(List<Hit> hits) {
        if (hits == null || hits.isEmpty()) {
            return empty();
        }

        Map<ItemKind, List<Hit>> byKind = new LinkedHashMap<>();
        for (Hit hit : hits) {
            byKind.computeIfAbsent(hit.item().kind(), k -> new ArrayList<>()).add(hit);
        }

        List<Group> groups = new ArrayList<>();
        for (Map.Entry<ItemKind, List<Hit>> entry : byKind.entrySet()) {
            ItemKind kind = entry.getKey();
            List<Hit> kindHits = entry.getValue();
            if (!kindHits.isEmpty()) {
                String header = headerForKind(kind, kindHits.size());
                groups.add(new Group(kind, header, kindHits));
            }
        }

        return new GroupedResults(groups);
    }

    /**
     * Merges multiple hits from different kinds into a single flat list.
     */
    public static List<Hit> flatten(List<Group> groups) {
        List<Hit> result = new ArrayList<>();
        for (Group group : groups) {
            result.addAll(group.hits());
        }
        return result;
    }

    /** Returns all groups in order. */
    public List<Group> groups() {
        return groups;
    }

    /** Returns the group for a specific kind, or empty group if none. */
    public Group groupFor(ItemKind kind) {
        return byKind.getOrDefault(kind, new Group(kind, "", List.of()));
    }

    /** Returns all groups with results, sorted by type priority. */
    public List<Group> nonEmptyGroups() {
        List<Group> result = new ArrayList<>();
        for (Group g : groups) {
            if (!g.isEmpty()) {
                result.add(g);
            }
        }
        return result;
    }

    /** Returns total number of hits across all groups. */
    public int totalHits() {
        return groups().stream().mapToInt(g -> g.hits().size()).sum();
    }

    /** Returns a flat list of all hits, preserving group order. */
    public List<Hit> flat() {
        return flatten(groups);
    }

    private static String headerForKind(ItemKind kind, int count) {
        return switch (kind) {
            case APP -> "Apps (" + count + ")";
            case FILE -> "Files (" + count + ")";
            case FOLDER -> "Folders (" + count + ")";
            case WINDOW -> "Windows (" + count + ")";
            case WEB -> "Web Search";
            case CALC -> "Calculator";
            case CLIPBOARD -> "Clipboard History (" + count + ")";
            case COMMAND -> "Commands (" + count + ")";
            case TERMINAL -> "Terminals (" + count + ")";
            case AI -> "AI Answer";
        };
    }
}