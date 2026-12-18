package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.util.Json;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Payloads reach only this local provider, preserving case, punctuation and quoted text. */
public final class ToolProvider implements Provider {
    private final Config config;
    public ToolProvider(Config config) { this.config = config; }
    public String id() { return "tools"; }
    public boolean explicitOnly() { return true; }
    public List<String> aliases() {
        return List.of("base64", "unbase64", "urlencode", "urldecode", "sha256", "uuid",
                "json", "regex", "timestamp", "color", "lorem", "snip", "snippet", "tools");
    }
    public long timeoutMillis() { return 250; }

    public List<Hit> search(String query) {
        String[] parts = query.strip().split("\\s+", 2);
        String action = parts[0].toLowerCase(Locale.ROOT);
        String body = parts.length < 2 ? "" : parts[1];
        if (action.equals("snip") || action.equals("snippet")) {
            return config.snippets.entrySet().stream().filter(e -> e.getKey().toLowerCase(Locale.ROOT)
                    .contains(body.toLowerCase(Locale.ROOT))).limit(40)
                    .map(e -> new Hit(new IndexItem(e.getKey(), "Snippet · Enter pastes",
                            "snippet:" + e.getKey(), ItemKind.COMMAND), 100000)).toList();
        }
        if (body.length() > 8192) return List.of();
        if (action.equals("tools")) return aliases().stream().filter(a -> a.contains(body))
                .map(a -> new Hit(new IndexItem(a, "Copy tool prefix", a + " ", ItemKind.CALC), 100)).toList();
        if (body.isEmpty() && !Set.of("uuid", "timestamp", "lorem", "color").contains(action)) return List.of();
        if (action.equals("color") && body.isEmpty()) return List.of(new Hit(
                new IndexItem("Pick a color", "Enter opens the color picker", "color-picker", ItemKind.COMMAND), 100000));
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String result = switch (action) {
                case "base64" -> Base64.getEncoder().encodeToString(bytes);
                case "unbase64" -> new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
                case "urlencode" -> URLEncoder.encode(body, StandardCharsets.UTF_8).replace("+", "%20");
                case "urldecode" -> URLDecoder.decode(body, StandardCharsets.UTF_8);
                case "sha256" -> HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                case "uuid" -> UUID.randomUUID().toString();
                case "json" -> Json.mapper().reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .readTree(body).toPrettyString();
                case "regex" -> regex(body);
                case "timestamp" -> timestamp(body);
                case "color" -> color(body);
                case "lorem" -> ("Lorem ipsum dolor sit amet, consectetur adipiscing elit. "
                        + "Sed do eiusmod tempor incididunt ut labore et dolore magna aliqua. ")
                        .repeat(Math.clamp(body.isEmpty() ? 1 : Integer.parseInt(body), 1, 20)).strip();
                default -> "";
            };
            if (result.isBlank() || result.length() > 65536) return List.of();
            String label = result.substring(0, Math.min(200, result.length())).replace('\n', ' ');
            return List.of(new Hit(new IndexItem(label, action + " · Enter copies full output",
                    result, ItemKind.CALC), 100000));
        } catch (Exception | StackOverflowError invalid) {
            return List.of();
        }
    }

    private static String timestamp(String body) {
        if (body.isEmpty()) return Long.toString(Instant.now().getEpochSecond());
        if (body.matches("-?\\d{1,13}")) {
            long n = Long.parseLong(body);
            return (Math.abs(n) >= 100000000000L ? Instant.ofEpochMilli(n) : Instant.ofEpochSecond(n)).toString();
        }
        return Long.toString((body.length() == 10 ? LocalDate.parse(body).atStartOfDay(ZoneOffset.UTC).toInstant()
                : Instant.parse(body)).getEpochSecond());
    }

    private static String color(String body) {
        var c = javafx.scene.paint.Color.web(body);
        int r = (int)Math.round(c.getRed()*255), g = (int)Math.round(c.getGreen()*255), b = (int)Math.round(c.getBlue()*255);
        return body.startsWith("#") ? "rgb(%d, %d, %d)".formatted(r,g,b) : "#%02X%02X%02X".formatted(r,g,b);
    }

    private static String regex(String body) {
        int split = body.indexOf(" :: ");
        if (split <= 0 || split > 180 || body.length() > 2048) return "";
        String text = body.substring(split + 4);
        long deadline = System.nanoTime() + 20_000_000;
        CharSequence bounded = new CharSequence() {
            public int length() { return text.length(); }
            public char charAt(int i) {
                if (System.nanoTime() > deadline || Thread.currentThread().isInterrupted())
                    throw new IllegalArgumentException();
                return text.charAt(i);
            }
            public CharSequence subSequence(int a, int b) { return text.substring(a,b); }
            public String toString() { return text; }
        };
        var match = Pattern.compile(body.substring(0, split)).matcher(bounded);
        return match.find() ? "Match at " + match.start() + " · " + match.group() : "No match";
    }
}
