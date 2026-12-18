package dev.lumen.core;

/** A ranked search result. */
public record Hit(IndexItem item, int score, String snippet) {
    public Hit(IndexItem item, int score) { this(item, score, null); }

    /** Windows paths are case-insensitive. Clipboard text and URL paths are not. */
    public String id() {
        String target = switch (item.kind()) {
            case APP, FILE, FOLDER -> SearchText.lower(item.path()).replace('/', '\\');
            default -> item.path();
        };
        return item.kind() + "|" + target;
    }
}
