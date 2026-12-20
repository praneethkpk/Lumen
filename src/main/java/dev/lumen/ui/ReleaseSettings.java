package dev.lumen.ui;

import dev.lumen.config.Config;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javafx.concurrent.Task;
import static dev.lumen.ui.SettingsControls.*;

import dev.lumen.release.Updates;
import dev.lumen.platform.ShellLauncher;
import dev.lumen.core.IndexStore;
import java.util.function.Supplier;

record ReleaseSettings(Stage stage, Config config, IndexStore indexStore, Runnable save, Supplier<Runnable> exit) {
    private static <T> void background(Callable<T> operation, Consumer<T> success, Runnable failed) {
        Task<T> task = new Task<>() {
            @Override protected T call() throws Exception { return operation.call(); }
        };
        task.setOnSucceeded(e -> success.accept(task.getValue()));
        task.setOnFailed(e -> failed.run());
        Thread.startVirtualThread(task);
    }

    VBox panel() {
        Label title = new Label("Lumen " + Updates.VERSION);
        title.getStyleClass().add("settings-title");
        Label message = new Label("Checks contact GitHub. Installation always requires approval.");
        message.setWrapText(true);
        ComboBox<String> channel = new ComboBox<>();
        channel.getItems().addAll("Stable", "Stable and beta");
        channel.getSelectionModel().select(config.betaUpdates ? 1 : 0);
        Button releases = button("View releases", () -> ShellLauncher.open(Updates.RELEASES));
        channel.setOnAction(e -> {
            config.betaUpdates = channel.getSelectionModel().getSelectedIndex() == 1;
            releases.setText("View releases");
            releases.setOnAction(event -> ShellLauncher.open(Updates.RELEASES));
            message.setText("Check for updates on the selected channel.");
        });
        Button checkNow = new Button("Check for updates");
        Consumer<String> finish = text -> {
            message.setText(text);
            checkNow.setDisable(false);
            channel.setDisable(false);
        };
        checkNow.setOnAction(e -> {
            releases.setText("View releases");
            releases.setOnAction(event -> ShellLauncher.open(Updates.RELEASES));
            boolean beta = config.betaUpdates;
            checkNow.setDisable(true);
            channel.setDisable(true);
            message.setText("Checking GitHub…");
            background(() -> Updates.check(beta), version -> {
                if (!stage.isShowing()) {
                    finish.accept("Update cancelled.");
                } else if (version == null) {
                    finish.accept("No newer release on this channel.");
                } else if (!Updates.managed() || exit.get() == null) {
                    releases.setText("Get " + version);
                    releases.setOnAction(event -> ShellLauncher.open(Updates.RELEASES + "/tag/v" + version));
                    finish.accept("Update available. Download it from GitHub, then quit Lumen before installing.");
                } else {
                    var prompt = new Alert(Alert.AlertType.CONFIRMATION,
                            "Download and verify Lumen " + version + ", then quit and open Windows Installer?",
                            ButtonType.CANCEL, ButtonType.OK);
                    prompt.initOwner(stage);
                    if (prompt.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                        finish.accept("Update cancelled.");
                        return;
                    }
                    message.setText("Downloading and verifying… Keep this window open.");
                    background(() -> Updates.download(version, beta, Config.dataDir().resolve("updates")), file -> {
                        if (!stage.isShowing()) {
                            finish.accept("Update cancelled.");
                            return;
                        }
                        try {
                            save.run();
                            Updates.installAfterExit(file);
                            exit.get().run();
                        } catch (Exception failure) {
                            finish.accept("Could not start the installer.");
                        }
                    }, () -> finish.accept("Update unavailable or verification failed. No changes applied."));
                }
            }, () -> finish.accept("Could not check GitHub. Try again later."));
        });
        return new VBox(8, title, row("Release channel", channel),
                check("Check GitHub on startup, at most daily", config.autoCheckUpdates, v -> config.autoCheckUpdates = v),
                new FlowPane(6, 6, checkNow, releases,
                        button("Report a bug", () -> ShellLauncher.open(
                                "https://github.com/praneethkpk/Lumen/issues/new?template=beta.yml")),
                        button("Copy diagnostics", () -> {
                            var data = new javafx.scene.input.ClipboardContent();
                            data.putString("Lumen " + Updates.VERSION + "\nWindows " + System.getProperty("os.version")
                                    + " " + System.getProperty("os.arch") + "\nJava " + Runtime.version()
                                    + "\nLast uncaught error " + dev.lumen.util.Log.lastFailure()
                                    + "\nHotkey registered " + dev.lumen.platform.HotkeyManager.currentStatus().registered()
                                    + "\nIndexed items " + indexStore.size() + "\nHeap MiB "
                                    + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576);
                            javafx.scene.input.Clipboard.getSystemClipboard().setContent(data);
                            message.setText("Diagnostics copied. Review before sharing. No paths, queries or logs.");
                        })), message);
    }

}
