package dev.lumen.ui;

import dev.lumen.core.IndexItem;
import dev.lumen.platform.ShellLauncher;
import dev.lumen.platform.WindowFocus;
import dev.lumen.providers.CommandProvider;
import dev.lumen.providers.TerminalProvider;

import javafx.animation.PauseTransition;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextInputDialog;
import javafx.util.Duration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

    dev.lumen.providers.AliasProvider aliases;
    private final Runnable hide;
    private final Runnable summon;
    private final Consumer<String> reportError;
    private final Consumer<String> clipboard;

    /**
     * @param hide        dismisses the overlay before the shell is called
     * @param summon      shows the overlay again after a deferred failure
     * @param reportError displays the inline banner
     * @param clipboard   copies text to the clipboard
     */
    ResultLauncher(Runnable hide, Runnable summon, Consumer<String> reportError,
                   Consumer<String> clipboard) {
        this.hide = hide;
        this.summon = summon;
        this.reportError = reportError;
        this.clipboard = clipboard;
    }

    // ---- ResultActions.Target ------------------------------------------

    @Override
    public void open(IndexItem item) {
        if (item.kind() == dev.lumen.core.ItemKind.APP && launchable(item.path())) {
            hide.run();
            afterRelease(() -> dev.lumen.platform.ShellApps.focusExisting(item.path())
                    || ShellLauncher.open(item.path()), "Could not open " + item.title());
        } else {
            open(item.path());
        }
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
        var alias = aliases == null ? null : aliases.command(commandName);
        if (alias != null) {
            if (!confirm(alias.path() + "\nArguments: " + alias.args()
                    + "\nWorking directory: " + java.util.Objects.toString(alias.workingDirectory(), "Default"))) return;
            runInBackground(() -> {
                try {
                    alias.builder().start();
                    return true;
                } catch (java.io.IOException e) {
                    return false;
                }
            }, "Could not run " + commandName);
            return;
        }
        var command = CommandProvider.find(commandName);
        if (command.isEmpty()) {
            reportError.accept("Unknown command");
            return;
        }
        dispatch(command.get(), this::confirm, this::runInBackground);
    }

    static void dispatch(CommandProvider.Command spec, java.util.function.Predicate<String> confirm,
                         java.util.function.BiConsumer<BooleanSupplier, String> submit) {
        if (spec.requiresConfirmation() && !confirm.test(spec.description())) return;
        submit.accept(spec.action(), "Could not run " + spec.name());
    }

    private boolean confirm(String message) {
        hide.run();
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        dialog.setTitle("Lumen");
        dialog.setHeaderText("Run this action?");
        ((Button) dialog.getDialogPane().lookupButton(ButtonType.OK)).setDefaultButton(false);
        Button cancel = (Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        cancel.setDefaultButton(true);
        dialog.setOnShown(e -> cancel.requestFocus());
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) return true;
        summon.run();
        return false;
    }

    private void runInBackground(BooleanSupplier action, String failure) {
        hide.run();
        Thread.startVirtualThread(() -> {
            try {
                if (action.getAsBoolean()) return;
            } catch (RuntimeException | LinkageError ex) {
                System.err.println("[launch] " + ex.getClass().getSimpleName());
            }
            javafx.application.Platform.runLater(() -> failed(failure));
        });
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

    /** Windows owns uninstallation and its confirmation. Never delete the shortcut. */
    void uninstall(String target) {
        open("ms-settings:appsfeatures");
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
        if (!confirm(commandName + "\n\n" + commandLine)) return;
        runInBackground(() -> {
            List<String> parts = parseCommandLine(commandLine);
            if (parts.isEmpty()) return false;
            try {
                new ProcessBuilder(parts).start();
                return true;
            } catch (java.io.IOException ex) {
                return false;
            }
        }, "Could not run custom command: " + commandName);
    }

    /** Simple command line parser handling quoted arguments. */
    static List<String> parseCommandLine(String cmdline) {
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
        return inQuotes ? List.of() : parts;
    }

    @Override
    public void openTerminal(String terminalId) {
        runInBackground(() -> TerminalProvider.launch(terminalId), "Could not open terminal: " + terminalId);
    }
}
