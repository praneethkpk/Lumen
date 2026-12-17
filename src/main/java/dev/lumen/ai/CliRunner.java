package dev.lumen.ai;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Runs local CLI backends safely: no shell interpolation, prompt on stdin, hard timeout. */
final class CliRunner {

    private CliRunner() {
    }

    record Result(int exitCode, String stdout, String stderr, boolean timedOut) {
        String firstErrorLine() {
            if (stderr == null) {
                return "";
            }
            return stderr.lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty())
                    .findFirst()
                    .orElse("");
        }
    }

    /**
     * Finds an executable on PATH or among well-known install locations. On Windows the
     * runnable extensions (.exe/.cmd/.bat) are preferred over an extensionless shell script.
     */
    static Path findExecutable(String name, String configured, List<Path> extraCandidates) {
        if (configured != null && !configured.isBlank()) {
            String trimmed = configured.trim();
            Path direct = Path.of(trimmed);
            if (Files.isRegularFile(direct)) {
                return direct.toAbsolutePath();
            }
            Path byName = searchPath(trimmed);
            if (byName != null) {
                return byName;
            }
        }
        if (extraCandidates != null) {
            for (Path candidate : extraCandidates) {
                if (candidate != null && Files.isRegularFile(candidate)) {
                    return candidate.toAbsolutePath();
                }
            }
        }
        return searchPath(name);
    }

    private static Path searchPath(String name) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            pathEnv = System.getenv("Path");
        }
        if (pathEnv == null || pathEnv.isBlank()) {
            return null;
        }
        boolean hasExtension = name.contains(".");
        String[] extensions = hasExtension
                ? new String[]{""}
                : new String[]{".exe", ".cmd", ".bat", ""};
        for (String dir : pathEnv.split(File.pathSeparator)) {
            if (dir == null || dir.isBlank()) {
                continue;
            }
            for (String extension : extensions) {
                try {
                    Path candidate = Path.of(dir.trim(), name + extension);
                    if (Files.isRegularFile(candidate)) {
                        return candidate.toAbsolutePath();
                    }
                } catch (RuntimeException ignored) {
                    // invalid PATH entry
                }
            }
        }
        return null;
    }

    static boolean isBatch(Path executable) {
        String name = executable.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".cmd") || name.endsWith(".bat");
    }

    static Result run(Path executable, List<String> args, String stdin,
                      long timeoutMs, Consumer<Process> processTracker) throws Exception {
        List<String> command = new ArrayList<>();
        if (isBatch(executable)) {
            String comspec = System.getenv("COMSPEC");
            command.add(comspec == null || comspec.isBlank() ? "cmd.exe" : comspec);
            command.add("/d");
            command.add("/c");
            command.add("call");
            command.add(executable.toString());
        } else {
            command.add(executable.toString());
        }
        command.addAll(args);

        Path workDir = Files.createTempDirectory("lumen-ai-");
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.directory(workDir.toFile());
            Process process = builder.start();
            if (processTracker != null) {
                processTracker.accept(process);
            }

            ByteArrayOutputStream outBuffer = new ByteArrayOutputStream();
            ByteArrayOutputStream errBuffer = new ByteArrayOutputStream();
            Thread outReader = drain(process.getInputStream(), outBuffer);
            Thread errReader = drain(process.getErrorStream(), errBuffer);

            try (OutputStream os = process.getOutputStream()) {
                if (stdin != null && !stdin.isEmpty()) {
                    os.write(stdin.getBytes(StandardCharsets.UTF_8));
                }
            } catch (IOException ignored) {
                // process exited early; its output/error explains why
            }

            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            boolean timedOut = false;
            if (!finished) {
                timedOut = true;
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
            outReader.join(1000);
            errReader.join(1000);
            int exitCode = process.isAlive() ? -1 : process.exitValue();
            return new Result(exitCode,
                    outBuffer.toString(StandardCharsets.UTF_8),
                    errBuffer.toString(StandardCharsets.UTF_8),
                    timedOut);
        } finally {
            try {
                Files.deleteIfExists(workDir);
            } catch (IOException ignored) {
                // best effort cleanup
            }
        }
    }

    private static Thread drain(InputStream in, ByteArrayOutputStream out) {
        return Thread.ofVirtual().name("lumen-ai-reader").start(() -> {
            try (InputStream stream = in) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    synchronized (out) {
                        out.write(buffer, 0, read);
                    }
                }
            } catch (IOException ignored) {
                // stream closed when process is killed
            }
        });
    }
}
