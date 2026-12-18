package dev.lumen.content;

import dev.lumen.config.Config;
import java.nio.file.*;
import java.util.*;

public record Policy(List<String> roots, String extensions, List<String> exclusions, int duty, int rate) {
    public static Policy from(Config c) {
        return new Policy(List.copyOf(c.contentRoots), c.contentExtensions, List.copyOf(c.contentExclusions),
                Math.clamp(c.contentDutyPercent, 1, 100), Math.clamp(c.contentKiBPerSecond, 64, 65536));
    }

    private static final Set<String> SKIP = Set.of("node_modules", "appdata", ".git", "windows",
            "$recycle.bin", "system volume information", ".ssh", ".aws", ".gnupg");

    public List<PathMatcher> patterns() {
        var result = new ArrayList<PathMatcher>();
        for (String pattern : exclusions) {
            String normalized = pattern.replace('\\', '/');
            result.add(FileSystems.getDefault().getPathMatcher("glob:" + normalized));
        }
        return result;
    }

    static boolean blocked(Path path, List<PathMatcher> patterns) {
        for (Path part : path) if (SKIP.contains(part.toString().toLowerCase(Locale.ROOT))) return true;
        return patterns.stream().anyMatch(m -> m.matches(path) || m.matches(path.getFileName()));
    }

    Set<String> suffixes() {
        Set<String> result = new HashSet<>();
        for (String ext : extensions.split(",")) {
            String e = ext.strip().toLowerCase(Locale.ROOT);
            if (!e.isBlank()) result.add(e.startsWith(".") ? e.substring(1) : e);
        }
        return result;
    }
}
