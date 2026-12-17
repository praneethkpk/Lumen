package dev.lumen.ui;

import dev.lumen.providers.CommandProvider;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PreviewAndCommandTest {
    @Test void previewHasABoundedTextExcerpt(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sample");
        Files.writeString(file, "x".repeat(100_000));
        assertEquals("Content:\n" + "x".repeat(500) + "...", ResultPreview.readPreview(file));
        Files.write(file, new byte[]{0, 1, 2});
        assertEquals("[Binary or empty file]", ResultPreview.readPreview(file));
    }

    @Test void cancellingBlocksExecutionAndAcceptingRunsExactlyOnce() {
        var calls = new AtomicInteger();
        var fake = new CommandProvider.Command("shutdown", "Simulated action", "", () -> calls.incrementAndGet() == 1);
        ResultLauncher.dispatch(fake, message -> false, (run, error) -> fail("Cancelled command dispatched"));
        assertEquals(0, calls.get());
        ResultLauncher.dispatch(fake, message -> true, (run, error) -> assertTrue(run.getAsBoolean()));
        assertEquals(1, calls.get());
    }

    @Test void preservesCustomExecutableAndQuotedArguments() {
        assertEquals(List.of("C:\\Program Files\\App.exe", "two words", "--flag"),
                ResultLauncher.parseCommandLine("\"C:\\Program Files\\App.exe\" \"two words\" --flag"));
        assertTrue(ResultLauncher.parseCommandLine("\"unfinished").isEmpty());
    }
}
