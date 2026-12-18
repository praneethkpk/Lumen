package dev.lumen.providers;

import dev.lumen.core.*;
import dev.lumen.util.Json;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Local startup snapshot. A plain path opens normally. Structured commands require confirmation. */
public final class AliasProvider implements Provider {
    public record Command(String path, List<String> args, String workingDirectory) {
        public ProcessBuilder builder() {
            var parts = new ArrayList<String>();
            parts.add(path);
            parts.addAll(args);
            var builder = new ProcessBuilder(parts);
            if (workingDirectory != null) builder.directory(Path.of(workingDirectory).toFile());
            return builder;
        }
    }

    private final Map<String, IndexItem> items = new LinkedHashMap<>();
    private final Map<String, Command> commands = new HashMap<>();

    public AliasProvider(Path file) {
        if (!Files.isRegularFile(file)) return;
        try {
            var root = Json.mapper().readTree(file.toFile());
            if (!root.isObject()) throw new IOException();
            root.fields().forEachRemaining(pair -> {
                String name = pair.getKey().strip();
                var value = pair.getValue();
                try {
                    String key = SearchText.normalize(name);
                    if (key.isBlank() || items.containsKey(key)) throw new IllegalArgumentException();
                    String path = value.isTextual() ? value.asText() : value.path("path").asText("");
                    if (!Path.of(path).isAbsolute()) throw new IllegalArgumentException();
                    if (value.isTextual()) {
                        items.put(key, new IndexItem(name, path, path, ItemKind.APP));
                        return;
                    }
                    List<String> args = new ArrayList<>();
                    if (value.has("args")) {
                        if (!value.get("args").isArray()) throw new IllegalArgumentException();
                        for (var arg : value.get("args")) {
                            if (!arg.isTextual()) throw new IllegalArgumentException();
                            args.add(arg.asText());
                        }
                    }
                    String dir = value.path("workingDirectory").asText(null);
                    if (dir != null && !Path.of(dir).isAbsolute()) throw new IllegalArgumentException();
                    String id = "alias:" + key;
                    commands.put(id, new Command(path, List.copyOf(args), dir));
                    items.put(key, new IndexItem(name, path, id, ItemKind.COMMAND));
                } catch (IllegalArgumentException ex) {
                    System.err.println("[aliases] Skipped invalid entry");
                }
            });
        } catch (IOException ex) {
            System.err.println("[aliases] Cannot read aliases.json");
        }
    }

    public Command command(String id) { return commands.get(id); }
    public boolean empty() { return items.isEmpty(); }
    public String id() { return "aliases"; }
    public boolean background() { return false; }
    public List<Hit> search(String raw) { return search(SearchQuery.parse(raw)); }
    public List<Hit> search(SearchQuery query) {
        String text = query.normalized();
        if (text.isEmpty()) return List.of();
        var results = new ArrayList<Hit>();
        items.forEach((key, item) -> {
            if (key.startsWith(text) && query.accepts(IndexEntry.of(item))) {
                results.add(new Hit(item, key.equals(text) ? 15_000 : 4_000));
            }
        });
        return results;
    }
}
