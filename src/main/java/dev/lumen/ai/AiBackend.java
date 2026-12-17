package dev.lumen.ai;

import java.util.function.Consumer;

/**
 * One way of answering an AI question. Implementations either run a locally installed,
 * already-signed-in CLI (Codex, Claude Code) or call an HTTP endpoint.
 */
public interface AiBackend {

    /** Stable id stored in config: {@code codex}, {@code claude} or {@code free}. */
    String id();

    /** Short name shown in progress titles, e.g. {@code Codex}. */
    String shortName();

    /** Longer attribution shown under the answer, e.g. {@code Codex · ChatGPT subscription}. */
    String label();

    /** Whether this backend can be used on this machine right now. */
    boolean available();

    /** Executable path or endpoint URL, for diagnostics in Settings. */
    default String location() {
        return "";
    }

    /**
     * Answers {@code prompt}. Long-running CLI calls should hand their {@link Process} to
     * {@code processTracker} so the caller can stop them when the query changes.
     */
    String complete(String prompt, long timeoutMs, Consumer<Process> processTracker) throws Exception;
}
