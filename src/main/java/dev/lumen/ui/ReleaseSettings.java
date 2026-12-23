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
        if (dev.lumen.platform.StorePackage.active()) {
            message.setText("Microsoft Store manages updates for this installation.");
            return new VBox(8, title, message, button("Open Microsoft Store updates",
                    () -> ShellLauncher.open("ms-windows-store://downloadsandupdates")),
                    button("Export diagnostics ZIP", () -> export(message)));
        }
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
        CheckBox daily = check("Check GitHub daily, including while Lumen is running", config.autoCheckUpdates,
                v -> config.autoCheckUpdates = v);
        CheckBox hold = check("Pause update checks until I resume", config.holdUpdates, v -> {
            config.holdUpdates = v;
            message.setText(v ? "Update checks paused. You can still browse releases." : "Update checks resumed.");
            releases.setText("View releases");
            releases.setOnAction(event -> ShellLauncher.open(Updates.RELEASES));
        });
        daily.disableProperty().bind(hold.selectedProperty());
        checkNow.setDisable(config.holdUpdates);
        channel.setDisable(config.holdUpdates);
        hold.selectedProperty().addListener((o, old, paused) -> {
            checkNow.setDisable(paused);
            channel.setDisable(paused);
        });
        Consumer<String> finish = text -> {
            message.setText(text);
            hold.setDisable(false);
            checkNow.setDisable(false);
            channel.setDisable(false);
        };
        checkNow.setOnAction(e -> {
            releases.setText("View releases");
            releases.setOnAction(event -> ShellLauncher.open(Updates.RELEASES));
            boolean beta = config.betaUpdates;
            hold.setDisable(true);
            checkNow.setDisable(true);
            channel.setDisable(true);
            message.setText("Checking GitHub…");
            background(() -> Updates.check(beta), version -> {
                if (!stage.isShowing()) {
                    finish.accept("Update cancelled.");
                } else if (version == null) {
                    finish.accept("No newer release on this channel.");
                } else if (!Updates.canInstall(beta) || (!Updates.managed() && !version.contains("-beta.")) || exit.get() == null) {
                    releases.setText("Get " + version);
                    releases.setOnAction(event -> ShellLauncher.open(Updates.RELEASES + "/tag/v" + version));
                    finish.accept("Update available. Download it from GitHub, then quit Lumen before installing.");
                } else {
                    var prompt = new Alert(Alert.AlertType.CONFIRMATION,
                            Updates.managed()
                                    ? "Download and verify Lumen " + version + ", then quit and open Windows Installer?"
                                    : "Update to unsigned Lumen " + version + " and restart?\n\n"
                                    + "Lumen will check the download against GitHub's SHA-256 digest. "
                                    + "This does not verify the publisher. Your settings stay in place.",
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
                            config.backupForUpdate();
                            Updates.installAfterExit(file);
                            exit.get().run();
                        } catch (Exception failure) {
                            finish.accept("Could not back up settings or start the installer. Lumen is still running.");
                        }
                    }, () -> finish.accept("Download or verification failed. No changes applied. See View releases."));
                }
            }, () -> finish.accept("Could not check GitHub. Try again later."));
        });
        return new VBox(8, title, row("Release channel", channel),
                daily, hold,
                new FlowPane(6, 6, checkNow, releases,
                        button("Report a bug", () -> ShellLauncher.open(
                                "https://github.com/praneethkpk/Lumen/issues/new?template=beta.yml")),
                        button("Copy diagnostics", () -> {
                            var data = new javafx.scene.input.ClipboardContent();
                            data.putString(report());
                            javafx.scene.input.Clipboard.getSystemClipboard().setContent(data);
                            message.setText("Diagnostics copied. Review before sharing. No paths, queries or logs.");
                        }), button("Export diagnostics ZIP", () -> export(message))), message);
    }

    private String report() {
        return Diagnostics.summary(indexStore.size(), dev.lumen.platform.HotkeyManager.currentStatus().registered());
    }

    private void export(Label message) {
        var chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Save diagnostics without paths, searches or raw logs");
        chooser.setInitialFileName("Lumen-diagnostics.zip");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("ZIP archive", "*.zip"));
        var file = chooser.showSaveDialog(stage);
        if (file == null) return;
        if (!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            message.setText("Choose a file name ending in .zip.");
            return;
        }
        String info = report(), settings = Diagnostics.settings(config);
        background(() -> {
            Diagnostics.write(file.toPath(), info, settings);
            return true;
        }, ok -> message.setText("Diagnostics saved locally. Review the two text files before sharing."),
                () -> message.setText("Could not save diagnostics. Try another folder."));
    }

}
