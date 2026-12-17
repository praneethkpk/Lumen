package dev.lumen.ai;

import dev.lumen.config.Config;

import java.util.List;
import java.util.Locale;

/** Backend detection, selection and diagnostics shared by the provider and Settings. */
public final class AiBackends {

    /** Style instruction given to every AI backend so answers stay launcher-sized. */
    public static final String STYLE_INSTRUCTION =
            "You are Lumen, a concise desktop search assistant. "
            + "Answer the user's question directly in plain text, in at most three short sentences. "
            + "Do not use markdown headings or code fences.";

    private AiBackends() {
    }

    public static List<AiBackend> all(Config config) {
        return List.of(new CodexCliBackend(config), new ClaudeCliBackend(config), new HttpBackend(config));
    }

    /** Picks the configured backend; {@code auto} prefers an installed CLI over HTTP. */
    public static AiBackend resolve(Config config, List<AiBackend> backends) {
        String preference = config.aiBackend == null ? "auto" : config.aiBackend.trim().toLowerCase(Locale.ROOT);
        for (AiBackend backend : backends) {
            if (backend.id().equals(preference)) {
                return backend;
            }
        }
        for (AiBackend backend : backends) {
            if (!"free".equals(backend.id()) && backend.available()) {
                return backend;
            }
        }
        for (AiBackend backend : backends) {
            if ("free".equals(backend.id())) {
                return backend;
            }
        }
        return backends.get(0);
    }

    public static String statusReport(Config config) {
        StringBuilder report = new StringBuilder();
        for (AiBackend backend : all(config)) {
            if (report.length() > 0) {
                report.append('\n');
            }
            report.append(backend.shortName()).append(": ");
            if (backend.available()) {
                report.append("found");
                if (!backend.location().isBlank()) {
                    report.append(" — ").append(backend.location());
                }
            } else {
                report.append("not found");
            }
        }
        return report.toString();
    }

    /** Synchronous smoke test for the Settings window; run it on a worker thread. */
    public static String test(Config config, String backendId) throws Exception {
        List<AiBackend> all = all(config);
        AiBackend chosen;
        if (backendId == null || backendId.isBlank() || "auto".equalsIgnoreCase(backendId)) {
            chosen = resolve(config, all);
        } else {
            chosen = all.stream()
                    .filter(backend -> backend.id().equalsIgnoreCase(backendId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown backend: " + backendId));
        }
        if (!chosen.available()) {
            throw new IllegalStateException(chosen.shortName() + " is not installed");
        }
        long timeoutMs = Math.min(Math.max(5, config.aiTimeoutSeconds), 30) * 1000L;
        String reply = chosen.complete("Reply with exactly: OK", timeoutMs, ignored -> { });
        return chosen.shortName() + " replied: " + reply.strip();
    }
}
