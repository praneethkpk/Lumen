package dev.lumen.ui;

import dev.lumen.config.Config;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.nio.file.*;
import java.util.List;
import static dev.lumen.ui.SettingsControls.*;

import dev.lumen.providers.ClipboardProvider;
import javafx.geometry.Insets;
import javafx.stage.FileChooser;

record ProviderSettings(Stage stage, Config config, ClipboardProvider clipboard) {
    TitledPane buildClipboardSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label outcome = new Label();
        outcome.setWrapText(true);
        Runnable showStatus = () -> outcome.setText(clipboard != null && clipboard.restoreFailed()
                ? "Some history could not be decrypted. New copies stay in memory until you clear history."
                : "");
        showStatus.run();
        CheckBox capture = new CheckBox("Record clipboard history for clip searches (may include secrets)");
        capture.setSelected(config.enableClipboardHistory);
        capture.setOnAction(e -> {
            config.enableClipboardHistory = capture.isSelected();
            if (clipboard != null) clipboard.settingsChanged();
            showStatus.run();
        });
        CheckBox images = new CheckBox("Include bitmap images up to 8 MiB");
        images.disableProperty().bind(capture.selectedProperty().not());
        images.setSelected(config.clipboardImages);
        images.setOnAction(e -> {
            config.clipboardImages = images.isSelected();
            if (clipboard != null) clipboard.settingsChanged();
            showStatus.run();
        });

        // Persist clipboard history
        CheckBox persistClipboard = new CheckBox("Save new clipboard history encrypted with Windows DPAPI");
        persistClipboard.disableProperty().bind(capture.selectedProperty().not());
        persistClipboard.setSelected(config.persistClipboardHistory);
        persistClipboard.setOnAction(e -> {
            config.persistClipboardHistory = persistClipboard.isSelected();
            if (clipboard != null) clipboard.settingsChanged();
            showStatus.run();
        });

        // Max clipboard history
        Label maxClipLabel = new Label("Max clipboard entries:");
        Spinner<Integer> maxClipSpinner = new Spinner<>(10, 500, config.maxClipboardHistory);
        maxClipSpinner.valueProperty().addListener((obs, old, val) -> {
            config.maxClipboardHistory = val;
            if (clipboard != null) clipboard.settingsChanged();
            showStatus.run();
        });

        Button clear = new Button("Clear Lumen clipboard history…");
        clear.setOnAction(e -> {
            Alert prompt = new Alert(Alert.AlertType.CONFIRMATION,
                    "Delete Lumen history, including older unencrypted copies? Your Windows clipboard will stay intact.",
                    ButtonType.CANCEL, ButtonType.OK);
            prompt.initOwner(stage);
            if (prompt.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            try {
                clipboard.clearHistory();
                outcome.setText("History cleared");
            } catch (java.io.IOException ex) {
                outcome.setText("Some history files could not be removed.");
            }
        });
        Label note = new Label("Search with clip. Use Ctrl+K to pin. Entries expire after 30 days, including pins. "
                + "Pausing or disabling capture keeps saved history. Clear it to delete saved copies.");
        note.setWrapText(true);
        vbox.getChildren().addAll(capture, images, persistClipboard, maxClipLabel, maxClipSpinner, note, clear, outcome);

        return new TitledPane("Clipboard", vbox);
    }

    TitledPane buildCommandsSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label hint = new Label("Create an app alias or a command. Commands ask before running.");
        hint.setWrapText(true);
        ComboBox<String> kind = new ComboBox<>();
        kind.getItems().addAll("App alias", "Command");
        kind.setValue("App alias");
        ComboBox<String> names = new ComboBox<>();
        names.setEditable(true);
        names.setMaxWidth(Double.MAX_VALUE);
        names.setPromptText("New name or existing entry");
        TextField target = new TextField();
        target.setPromptText("Full application path");
        TextField directory = new TextField();
        directory.setPromptText("Optional working folder");
        TextArea arguments = new TextArea();
        arguments.setPromptText("One argument per line, without extra quotes");
        arguments.setPrefRowCount(3);
        arguments.setAccessibleText("Arguments");
        directory.visibleProperty().bind(kind.valueProperty().isEqualTo("Command"));
        directory.managedProperty().bind(directory.visibleProperty());
        arguments.visibleProperty().bind(directory.visibleProperty());
        arguments.managedProperty().bind(directory.visibleProperty());
        Path file = Config.dataDir().resolve("aliases.json");
        var mapper = dev.lumen.util.Json.mapper();
        try {
            var entries = Files.exists(file) ? (com.fasterxml.jackson.databind.node.ObjectNode)
                    mapper.readTree(file.toFile()) : mapper.createObjectNode();
            entries.fieldNames().forEachRemaining(names.getItems()::add);
            names.setOnAction(e -> {
                if (names.getValue() == null) return;
                var node = entries.get(names.getValue());
                if (node == null) return;
                kind.setValue(node.isTextual() ? "App alias" : "Command");
                target.setText(node.isTextual() ? node.asText() : node.path("path").asText());
                directory.setText(node.path("workingDirectory").asText(""));
                var lines = new java.util.ArrayList<String>();
                node.path("args").forEach(a -> lines.add(a.asText()));
                arguments.setText(String.join("\n", lines));
            });
            Button browse = button("Browse…", () -> {
                var selected = new FileChooser().showOpenDialog(stage);
                if (selected != null) target.setText(selected.getPath());
            });
            HBox.setHgrow(target, Priority.ALWAYS);
            Button save = button("Save entry", () -> {
                String name = names.getEditor().getText().strip();
                String path = target.getText().strip();
                try {
                    if (name.isEmpty() || !Path.of(path).isAbsolute()) throw new IllegalArgumentException();
                    var next = entries.deepCopy();
                    if ("App alias".equals(kind.getValue())) next.put(name, path);
                    else {
                        var entry = next.putObject(name);
                        entry.put("path", path);
                        var args = entry.putArray("args");
                        arguments.getText().lines().forEach(args::add);
                        if (!directory.getText().isBlank()) {
                            String folder = directory.getText().strip();
                            if (!Path.of(folder).isAbsolute()) throw new IllegalArgumentException();
                            entry.put("workingDirectory", folder);
                        }
                    }
                    Files.createDirectories(file.getParent());
                    Path temp = Files.createTempFile(file.getParent(), "aliases-", ".tmp");
                    try {
                        mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), next);
                        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } finally { Files.deleteIfExists(temp); }
                    entries.set(name, next.get(name));
                    if (!names.getItems().contains(name)) names.getItems().add(name);
                    hint.setText("Saved. Available when settings close.");
                } catch (IllegalArgumentException ex) {
                    hint.setText("Enter a name and use absolute paths.");
                } catch (java.io.IOException ex) { hint.setText("Could not save aliases.json."); }
            });
            vbox.getChildren().addAll(hint, row("Entry type", kind), row("Name", names),
                    new HBox(8, target, browse), directory, arguments, save);
        } catch (java.io.IOException | RuntimeException ex) {
            vbox.getChildren().add(new Label("Cannot edit aliases.json. Check the file format."));
        }
        if (config.customCommands != null && !config.customCommands.isEmpty())
            vbox.getChildren().add(new Label("Legacy commands: " + String.join(", ", config.customCommands.keySet())));
        ComboBox<String> snippet = new ComboBox<>();
        snippet.setEditable(true);
        snippet.setPromptText("Name");
        snippet.getItems().addAll(config.snippets.keySet());
        TextArea template = new TextArea();
        template.setPrefRowCount(3);
        template.setAccessibleText("Snippet template");
        template.setPromptText("Use {date}, {clipboard} or {selection}");
        snippet.setOnAction(e -> {
            if (snippet.getValue() != null && config.snippets.containsKey(snippet.getValue()))
                template.setText(config.snippets.get(snippet.getValue()));
        });
        Label notice = new Label("Type snip and a name to paste. Templates are stored locally as plain text.");
        notice.setWrapText(true);
        Button saveSnippet = button("Save snippet", () -> {
            String name = snippet.getEditor().getText().strip();
            if (name.isBlank() || template.getText().isBlank()) { notice.setText("Enter a name and text."); return; }
            var values = new java.util.LinkedHashMap<>(config.snippets);
            values.put(name, template.getText());
            config.snippets = java.util.Map.copyOf(values);
            if (!snippet.getItems().contains(name)) snippet.getItems().add(name);
            notice.setText("Saved. Type snip " + name + " to paste.");
        });
        Button remove = button("Remove", () -> {
            String name = snippet.getEditor().getText().strip();
            var values = new java.util.LinkedHashMap<>(config.snippets);
            if (values.remove(name) == null) return;
            config.snippets = java.util.Map.copyOf(values);
            snippet.getItems().remove(name);
            template.clear();
            notice.setText("Removed.");
        });
        vbox.getChildren().addAll(new Separator(), row("Snippets", snippet), notice, template,
                new HBox(8, saveSnippet, remove));
        return new TitledPane("Commands", vbox);
    }

    Control loginToggle() {
        if (dev.lumen.platform.StorePackage.active()) {
            Button startup = new Button("Manage startup in Windows Settings");
            startup.setOnAction(e -> dev.lumen.platform.ShellLauncher.open("ms-settings:startupapps"));
            return startup;
        }
        String exe = System.getProperty("jpackage.app-path");
        String linkName = exe != null && Path.of(exe).getParent().endsWith("LumenDesktop")
                ? "LumenDesktop.lnk" : "Lumen.lnk";
        Path shortcut = Path.of(System.getenv().getOrDefault("APPDATA", "."),
                "Microsoft", "Windows", "Start Menu", "Programs", "Startup", linkName);
        Path paused = shortcut.resolveSibling(linkName + ".disabled");
        CheckBox login = new CheckBox("Launch at login");
        login.setSelected(Files.exists(shortcut));
        login.setDisable(exe == null);
        login.setOnAction(e -> {
            try {
                if (!login.isSelected()) Files.move(shortcut, paused);
                else if (Files.exists(paused)) Files.move(paused, shortcut);
                else {
                    Files.createDirectories(shortcut.getParent());
                    var pb = new ProcessBuilder(Path.of(System.getenv("SystemRoot"), "System32",
                            "WindowsPowerShell", "v1.0", "powershell.exe").toString(), "-NoProfile", "-NonInteractive",
                            "-Command", "$ErrorActionPreference='Stop'; $s=(New-Object -ComObject WScript.Shell)"
                            + ".CreateShortcut($env:LUMEN_LINK); $s.TargetPath=$env:LUMEN_EXE; $s.Save()");
                    pb.environment().put("LUMEN_LINK", shortcut.toString());
                    pb.environment().put("LUMEN_EXE", exe);
                    login.setDisable(true);
                    pb.start().onExit().thenRun(() -> javafx.application.Platform.runLater(() -> {
                        login.setDisable(false);
                        login.setSelected(Files.exists(shortcut));
                        if (!login.isSelected()) login.setText("Could not create login shortcut");
                    }));
                }
            } catch (java.io.IOException ex) {
                login.setSelected(Files.exists(shortcut));
                login.setText("Could not update login shortcut");
            }
        });
        return login;
    }

    TitledPane buildProviders() {
        VBox box = new VBox(10);
        for (String id : List.of("index", "aliases", "calculator", "commands", "terminal", "windows", "web", "tools")) {
            String label = switch (id) {
                case "index" -> "Indexed apps and files";
                case "terminal" -> "Terminals (term cmd or term powershell)";
                default -> Character.toUpperCase(id.charAt(0)) + id.substring(1);
            };
            box.getChildren().add(check(label, !config.disabledProviders.contains(id), on -> {
                var disabled = new java.util.HashSet<>(config.disabledProviders);
                if (on) disabled.remove(id); else disabled.add(id);
                config.disabledProviders = java.util.Set.copyOf(disabled);
            }));
        }
        ComboBox<String> engine = new ComboBox<>();
        var engines = java.util.Map.of("Google", "https://www.google.com/search?q=%s",
                "Bing", "https://www.bing.com/search?q=%s", "DuckDuckGo", "https://duckduckgo.com/?q=%s");
        engine.getItems().addAll("Google", "Bing", "DuckDuckGo");
        engine.setPromptText("Custom");
        engines.forEach((name, url) -> { if (url.equals(config.webSearchUrl)) engine.setValue(name); });
        engine.setOnAction(e -> config.webSearchUrl = engines.get(engine.getValue()));
        TextArea bangs = new TextArea();
        bangs.setPrefRowCount(3);
        bangs.setAccessibleText("Search shortcuts");
        bangs.setPromptText("!wiki https://en.wikipedia.org/wiki/Special:Search?search=%s");
        config.bangs.forEach((key, value) -> bangs.appendText(key + " " + value + "\n"));
        Label status = new Label("One shortcut and HTTPS template per line. Use %s for the query.");
        status.setWrapText(true);
        box.getChildren().addAll(row("Web search engine", engine), status, bangs,
                button("Save shortcuts", () -> {
                    var map = new java.util.LinkedHashMap<String,String>();
                    for (String line : bangs.getText().lines().toList()) {
                        if (line.isBlank()) continue;
                        String[] parts = line.strip().split("\\s+", 2);
                        if (parts.length != 2 || !parts[0].matches("![\\w-]+") || !Config.validWebTemplate(parts[1])) {
                            status.setText("Use !name followed by an HTTPS URL containing %s.");
                            return;
                        }
                        map.put(parts[0], parts[1]);
                    }
                    config.bangs = java.util.Map.copyOf(map);
                    status.setText("Shortcuts saved.");
                }));
        return new TitledPane("Providers", box);
    }

}
