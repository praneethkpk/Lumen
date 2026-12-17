package dev.lumen.ai;

import dev.lumen.config.Config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Answers via the locally installed Claude Code CLI, reusing its claude.ai subscription login. */
public final class ClaudeCliBackend implements AiBackend {

    private final Path executable;

    public ClaudeCliBackend(Config config) {
        List<Path> candidates = new ArrayList<>();
        Path home = Path.of(System.getProperty("user.home"));
        candidates.add(home.resolve(".local/bin/claude.exe"));
        candidates.add(home.resolve(".local/bin/claude"));
        candidates.add(home.resolve(".claude/local/claude.exe"));
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            candidates.add(Path.of(appData, "npm", "claude.cmd"));
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(Path.of(localAppData, "Programs", "claude", "claude.exe"));
            candidates.add(Path.of(localAppData, "Programs", "Claude", "claude.exe"));
        }
        this.executable = CliRunner.findExecutable("claude", config.aiClaudePath, candidates);
    }

    @Override
    public String id() {
        return "claude";
    }

    @Override
    public String shortName() {
        return "Claude";
    }

    @Override
    public String label() {
        return "Claude · Claude Code subscription";
    }

    @Override
    public boolean available() {
        return executable != null;
    }

    @Override
    public String location() {
        return executable == null ? "" : executable.toString();
    }

    @Override
    public String complete(String prompt, long timeoutMs, Consumer<Process> processTracker) throws Exception {
        if (executable == null) {
            throw new IllegalStateException(
                    "Claude Code CLI not found. Install it and sign in with `claude`.");
        }
        List<String> args = List.of(
                "-p", "--output-format", "text", "--tools", "", "--no-session-persistence");
        String fullPrompt = AiBackends.STYLE_INSTRUCTION + "\n\nQuestion: " + prompt;
        CliRunner.Result result = CliRunner.run(executable, args, fullPrompt, timeoutMs, processTracker);
        if (result.timedOut()) {
            throw new IllegalStateException("Claude Code timed out after " + (timeoutMs / 1000)
                    + "s (check that Claude Code is signed in and reachable)");
        }
        String answer = result.stdout() == null ? "" : result.stdout().strip();
        if (!answer.isBlank()) {
            return answer;
        }
        String err = result.firstErrorLine();
        if (result.exitCode() != 0) {
            throw new IllegalStateException("Claude Code failed"
                    + (err.isEmpty() ? " (exit " + result.exitCode() + ")" : ": " + err));
        }
        throw new IllegalStateException("Claude Code returned an empty answer"
                + (err.isEmpty() ? "" : ": " + err));
    }
}
