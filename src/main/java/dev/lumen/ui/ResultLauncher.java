package dev.lumen.ui;

import dev.lumen.core.IndexItem;
import dev.lumen.core.UsageStore;
import dev.lumen.platform.ShellLauncher;
import dev.lumen.platform.WindowFocus;
import javafx.animation.PauseTransition;
import javafx.scene.control.TextInputDialog;
import javafx.util.Duration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Opens results, and keeps a failure visible instead of closing as if it worked.
 *
 * <p>A target is existence-checked before the overlay hides, so a file deleted after indexing
 * produces an inline message rather than a silent dismissal. Launching is deferred by a frame
 * or two because the overlay must release the foreground before the launched window can take
 * it; a failure from that deferred step re-summons the overlay with the reason.
 */
final class ResultLauncher implements ResultActions.Target {

    private static final Duration RELEASE_DELAY = Duration.millis(60);

    private final Runnable hide;
    private final Runnable summon;
    private final Consumer<String> reportError;
    private final Consumer<String> clipboard;
    private final UsageStore usage;

    /**
     * @param hide        dismisses the overlay before the shell is called
     * @param summon      shows the overlay again after a deferred failure
     * @param reportError displays the inline banner
     * @param clipboard   copies text to the clipboard
     */
    ResultLauncher(Runnable hide, Runnable summon, Consumer<String> reportError,
                   Consumer<String> clipboard) {
        this(hide, summon, reportError, clipboard, null);
    }

    ResultLauncher(Runnable hide, Runnable summon, Consumer<String> reportError,
                   Consumer<String> clipboard, UsageStore usage) {
        this.hide = hide;
        this.summon = summon;
        this.reportError = reportError;
        this.clipboard = clipboard;
        this.usage = usage;
    }



    // ---- ResultActions.Target ------------------------------------------

    @Override
    public void open(IndexItem item) {
        open(item.path());
    }

    @Override
    public void openAsAdmin(IndexItem item) {
        openAsAdmin(item.path());
    }

    @Override
    public void openWithArgs(IndexItem item) {
        openWithArgs(item.path());
    }

    @Override
    public void uninstall(IndexItem item) {
        uninstall(item.path());
    }

    @Override
    public void reveal(IndexItem item) {
        reveal(item.path());
    }

    @Override
    public void switchTo(IndexItem item) {
        hide.run();
        switchTo(item.path());
    }

    @Override
    public void copy(String text) {
        hide.run();
        clipboard.accept(text);
    }

    @Override
    public void paste(String text) {
        hide.run();
        clipboard.accept(text);
        // Use Java Robot to paste (Ctrl+V)
        afterRelease(() -> {
            try {
                java.awt.Robot robot = new java.awt.Robot();
                robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
                robot.keyPress(java.awt.event.KeyEvent.VK_V);
                robot.keyRelease(java.awt.event.KeyEvent.VK_V);
                robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
                return true;
            } catch (Exception e) {
                System.err.println("[paste] failed: " + e.getMessage());
                return false;
            }
        }, "Could not paste");
    }

    @Override
    public void runCommand(String commandName) {
        // The CommandProvider handles execution in its search results
        // This is a fallback - the actual command runs when the Hit is selected
        hide.run();
    }

    // ---- direct forms --------------------------------------------------

    void open(String target) {
        if (!launchable(target)) {
            reportError.accept("Not found: " + target);
            return;
        }
        hide.run();
        afterRelease(() -> ShellLauncher.open(target), "Could not open " + target);
    }

    /** Opens with the {@code runas} verb, which is what raises the UAC prompt. */
    void openAsAdmin(String target) {
        if (!launchable(target)) {
            reportError.accept("Not found: " + target);
            return;
        }
        hide.run();
        afterRelease(() -> ShellLauncher.openAsAdmin(target),
                "Could not run " + target + " as administrator");
    }

    /** Prompts for arguments, then launches the target with them. */
    void openWithArgs(String target) {
        if (!launchable(target)) {
            reportError.accept("Not found: " + target);
            return;
        }
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Run with arguments");
        dialog.setHeaderText(target);
        dialog.setContentText("Arguments:");
        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty()) {
            return; // cancelled
        }
        String args = result.get();
        hide.run();
        afterRelease(() -> ShellLauncher.open(target, args),
                "Could not open " + target + " with arguments");
    }

    /** Removes a Start Menu shortcut, or opens the Apps settings page otherwise. */
    void uninstall(String target) {
        if (target == null || target.isBlank()) {
            return;
        }
        Path path;
        try {
            path = Path.of(target);
        } catch (RuntimeException e) {
            path = null;
        }
        if (path != null && Files.isRegularFile(path)) {
            String name = path.getFileName().toString().toLowerCase();
            if (name.endsWith(".lnk") || name.endsWith(".url") || name.endsWith(".appref-ms")) {
                try {
                    Files.delete(path);
                    return;
                } catch (Exception e) {
                    System.err.println("[uninstall] could not delete " + path + ": " + e.getMessage());
                }
            }
        }
        // Fall back to the system's app management surface.
        ShellLauncher.open("ms-settings:appsfeatures");
    }

    void reveal(String target) {
        if (!launchable(target)) {
            reportError.accept("Not found: " + target);
            return;
        }
        hide.run();
        if (!ShellLauncher.reveal(target)) {
            failed("Could not show " + target + " in Explorer");
        }
    }

    /**
     * Switching is deferred for the same reason launching is: the overlay must be gone and
     * must no longer hold the foreground before Windows will hand it to the target window.
     */
    void switchTo(String handle) {
        long value;
        try {
            value = Long.parseLong(handle);
        } catch (NumberFormatException e) {
            return;
        }
        afterRelease(() -> WindowFocus.claimHandle(value), "That window is no longer open");
    }

    private void afterRelease(BooleanSupplier action, String failure) {
        PauseTransition delay = new PauseTransition(RELEASE_DELAY);
        delay.setOnFinished(e -> {
            if (!action.getAsBoolean()) {
                failed(failure);
            }
        });
        delay.play();
    }

    /** A deferred failure happened while the overlay was hidden: bring it back with the reason. */
    private void failed(String message) {
        summon.run();
        reportError.accept(message);
    }

    /** URLs and shell URIs are launchable by definition; real paths must still exist. */
    private static boolean launchable(String target) {
        if (target == null || target.isBlank()) {
            return false;
        }
        if (target.contains("://") || target.startsWith("shell:") || target.startsWith("ms-")) {
            return true;
        }
        try {
            return Files.exists(Path.of(target));
        } catch (RuntimeException e) {
            return true; // not a parseable path: let the shell decide
        }
    }

    /** Runs a custom user-defined command. */
    public void runCustomCommand(String commandName, String commandLine) {
        hide.run();
        afterRelease(() -> {
            try {
                // Parse command line into executable + args
                List<String> parts = parseCommandLine(commandLine);
                if (parts.isEmpty()) {
                    return false;
                }
                String exe = parts.get(0);
                String[] args = parts.size() > 1 ? parts.subList(1, parts.size()).toArray(new String[0]) : new String[0];
                new ProcessBuilder().command(exe).command(args).start();
                return true;
            } catch (Exception e) {
                System.err.println("[custom command] failed to run " + commandName + ": " + e.getMessage());
                return false;
            }
        }, "Could not run custom command: " + commandName);
    }

    /** Simple command line parser handling quoted arguments. */
    private static List<String> parseCommandLine(String cmdline) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < cmdline.length(); i++) {
            char c = cmdline.charAt(i);
            if (c == '"' && (i == 0 || cmdline.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
            } else if (Character.isWhitespace(c) && !inQuotes) {
                if (!current.isEmpty()) {
                    parts.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) {
            parts.add(current.toString());
        }
        return parts;
    }

    /** Opens a terminal by ID. */
    public void openTerminal(String terminalId) {
        hide.run();
        afterRelease(() -> {
            try {
                // Delegate to TerminalProvider's launcher
                // For now, use a simple map - could be enhanced to use TerminalProvider directly
                return launchTerminal(terminalId);
            } catch (Exception e) {
                System.err.println("[terminal] failed to open " + terminalId + ": " + e.getMessage());
                return false;
            }
        }, "Could not open terminal: " + terminalId);
    }

    private boolean launchTerminal(String terminalId) {
        try {
            return switch (terminalId) {
                case "wt" -> {
                    new ProcessBuilder("wt.exe").start();
                    yield true;
                }
                case "cmd" -> {
                    new ProcessBuilder("cmd.exe").start();
                    yield true;
                }
                case "powershell" -> {
                    new ProcessBuilder("powershell.exe").start();
                    yield true;
                }
                case "pwsh" -> {
                    new ProcessBuilder("pwsh.exe").start();
                    yield true;
                }
                case "gitbash" -> {
                    String programFiles = System.getenv("ProgramFiles");
                    String bashPath = programFiles != null ? programFiles + "\\Git\\bin\\bash.exe" : "bash.exe";
                    new ProcessBuilder(bashPath, "--login", "-i").start();
                    yield true;
                }
                case "wsl" -> {
                    new ProcessBuilder("wsl.exe").start();
                    yield true;
                }
                default -> false;
            };
        } catch (Exception e) {
            System.err.println("[terminal] failed to launch " + terminalId + ": " + e.getMessage());
            return false;
        }
    }
}
