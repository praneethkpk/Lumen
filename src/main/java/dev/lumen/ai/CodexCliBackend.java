package dev.lumen.ai;

import com.fasterxml.jackson.databind.JsonNode;
import dev.lumen.config.Config;
import dev.lumen.util.Json;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Answers via the locally installed Codex CLI, reusing its ChatGPT subscription login. */
public final class CodexCliBackend implements AiBackend {

    private final Path executable;

    public CodexCliBackend(Config config) {
        List<Path> candidates = new ArrayList<>();
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            candidates.add(Path.of(appData, "npm", "codex.cmd"));
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(Path.of(localAppData, "Programs", "codex", "codex.exe"));
        }
        Path home = Path.of(System.getProperty("user.home"));
        candidates.add(home.resolve(".local/bin/codex.exe"));
        candidates.add(home.resolve(".local/bin/codex"));
        candidates.add(home.resolve(".cargo/bin/codex.exe"));
        this.executable = CliRunner.findExecutable("codex", config.aiCodexPath, candidates);
    }

    @Override
    public String id() {
        return "codex";
    }

    @Override
    public String shortName() {
        return "Codex";
    }

    @Override
    public String label() {
        return "Codex · ChatGPT subscription";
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
                    "Codex CLI not found. Install it (npm i -g @openai/codex) and run `codex login`.");
        }
        List<String> args = List.of(
                "exec", "--json", "--skip-git-repo-check", "--ephemeral",
                "--sandbox", "read-only", "-");
        String fullPrompt = AiBackends.STYLE_INSTRUCTION + "\n\nQuestion: " + prompt;
        CliRunner.Result result = CliRunner.run(executable, args, fullPrompt, timeoutMs, processTracker);
        if (result.timedOut()) {
            throw new IllegalStateException("Codex timed out after " + (timeoutMs / 1000) + "s");
        }
        Parsed parsed = parse(result.stdout());
        if (!parsed.answer().isBlank()) {
            return parsed.answer();
        }
        if (parsed.error() != null && !parsed.error().isBlank()) {
            throw new IllegalStateException("Codex: " + parsed.error());
        }
        if (result.exitCode() != 0) {
            String err = result.firstErrorLine();
            throw new IllegalStateException("Codex failed"
                    + (err.isEmpty() ? " (exit " + result.exitCode() + ")" : ": " + err));
        }
        throw new IllegalStateException("Codex returned an empty answer");
    }

    private record Parsed(String answer, String error) {
    }

    private static Parsed parse(String stdout) {
        StringBuilder answer = new StringBuilder();
        String error = null;
        for (String line : stdout.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.charAt(0) != '{') {
                continue;
            }
            try {
                JsonNode node = Json.mapper().readTree(trimmed);
                String type = node.path("type").asText("");
                if ("item.completed".equals(type)) {
                    JsonNode item = node.path("item");
                    String itemType = item.path("type").asText("");
                    if ("agent_message".equals(itemType)) {
                        String text = item.path("text").asText("");
                        if (!text.isBlank()) {
                            if (answer.length() > 0) {
                                answer.append('\n');
                            }
                            answer.append(text);
                        }
                    } else if ("error".equals(itemType) && error == null) {
                        error = item.path("message").asText("");
                    }
                } else if ("turn.failed".equals(type)) {
                    error = node.path("error").path("message").asText("turn failed");
                }
            } catch (Exception ignored) {
                // non-JSON log line on stdout
            }
        }
        return new Parsed(answer.toString().trim(), error);
    }
}
