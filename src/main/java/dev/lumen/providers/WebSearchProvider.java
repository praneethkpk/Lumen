package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Always-available fallback: search the web for whatever was typed. */
public final class WebSearchProvider implements Provider {

    public static final java.util.Map<String, String> SHORTCUTS = java.util.Map.of(
            "yt", "https://www.youtube.com/results?search_query=%s",
            "gh", "https://github.com/search?q=%s",
            "so", "https://stackoverflow.com/search?q=%s",
            "wiki", "https://en.wikipedia.org/wiki/Special:Search?search=%s");
    private final Config config;

    public WebSearchProvider(Config config) {
        this.config = config;
    }

    @Override
    public boolean background() { return false; }

    @Override
    public String id() {
        return "web";
    }

    @Override
    public List<String> aliases() {
        return List.of("web", "g", "google", "search");
    }

    @Override
    public int minQueryLength() {
        return 1;
    }

    @Override
    public int order() {
        return 1_000;
    }

    @Override
    public List<Hit> search(SearchQuery query) {
        if (query.isFilterOnly()) {
            return List.of();
        }
        return search(query.raw());
    }

    @Override
    public List<Hit> search(String query) {
        String q = query.trim();
        if (q.isEmpty()) {
            return List.of();
        }
        String template = config.webSearchUrl;
        if (q.startsWith("!") || q.startsWith("gh") || q.startsWith("so") || q.startsWith("yt") || q.startsWith("wiki")) {
            String[] parts = q.split("\\s+", 2);
            if (config.bangs.containsKey(parts[0]) || SHORTCUTS.containsKey(parts[0])) {
                if (parts.length < 2) return List.of();
                template = config.bangs.getOrDefault(parts[0], SHORTCUTS.get(parts[0]));
                if (!Config.validWebTemplate(template)) return List.of();
                q = parts[1];
            }
        }
        String encoded = URLEncoder.encode(q, StandardCharsets.UTF_8).replace("+", "%20");
        String url = template.replace("%s", encoded);
        IndexItem item = new IndexItem(
                "Search the web for \"" + q + "\"",
                hostOf(template) + "   ·   Enter opens your browser",
                url,
                ItemKind.WEB);
        return List.of(new Hit(item, 0));
    }

    private static String hostOf(String template) {
        try {
            java.net.URI uri = java.net.URI.create(template.replace("%s", "x"));
            String host = uri.getHost();
            return host == null ? "the web" : host.replaceFirst("^www\\.", "");
        } catch (RuntimeException e) {
            return "the web";
        }
    }
}
