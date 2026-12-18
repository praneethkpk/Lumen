package dev.lumen.ui;

import dev.lumen.config.Config;
import dev.lumen.providers.ClipboardProvider;
import dev.lumen.core.IndexStore;
import dev.lumen.core.UsageStore;
import dev.lumen.platform.HotkeyManager;
import dev.lumen.platform.HotkeySpec;
import dev.lumen.platform.TrayManager;
import dev.lumen.platform.WindowFocus;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.image.Image;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import java.nio.file.*;
import java.util.List;
import dev.lumen.platform.ShellLauncher;
import javafx.stage.FileChooser;

/**
 * Settings window for Lumen — live hotkey capture, folder roots, clipboard, commands, and all configuration.
 *
 * <p>Every change applies immediately (or asynchronously without restart) so the user
 * never has to hand-edit JSON or restart the app to make a change take effect.
 */
public final class SettingsWindow {

    private static final String TITLE = "Lumen - Settings";
    private static final int SCENE_WIDTH = 796;
    private static final int SCENE_HEIGHT = 566;

    private final Stage stage;
    private final Stage ownerStage;
    private final Config config;
    private final ClipboardProvider clipboard;
    private final IndexStore indexStore;
    private final UsageStore usageStore;
    private boolean capturingHotkey = false;
    private TextField hotkeyField;
    private Runnable settingsOverlayCallback = () -> {};
    private Runnable appearanceChanged = () -> {};
    private TextArea rootsField;
    private TextField exclField;
    private Runnable rebuild = () -> {};
    private Runnable closed = () -> {};
    private Label indexSummary;
    private java.util.function.Supplier<String> indexStatus = () -> "";
    public void indexStatus(java.util.function.Supplier<String> status) {
        indexStatus = status;
        updateStats();
    }
    private final javafx.animation.Timeline statsTimer = new javafx.animation.Timeline(
            new javafx.animation.KeyFrame(javafx.util.Duration.seconds(2), e -> updateStats()));

    public void callbacks(Runnable rebuild, Runnable closed) {
        this.rebuild = rebuild;
        this.closed = closed;
    }

    public void onSettingsChanged(Runnable appearanceChanged, Runnable toggle) {
        this.appearanceChanged = appearanceChanged;
        this.settingsOverlayCallback = toggle;
    }

    Scene scene() { return stage.getScene(); }

    public SettingsWindow(Stage owner, Config config, IndexStore indexStore, UsageStore usageStore, ClipboardProvider clipboard) {
        this.clipboard = clipboard;
        this.ownerStage = owner;
        this.config = config;
        this.indexStore = indexStore;
        this.usageStore = usageStore;

        stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(TITLE);
        stage.setMinWidth(560);
        stage.setMinHeight(480);
        stage.setWidth(SCENE_WIDTH);
        stage.setHeight(SCENE_HEIGHT);
        java.net.URL icon = getClass().getResource("/lumen.png");
        if (icon != null) {
            stage.getIcons().add(new Image(icon.toExternalForm()));
        }

        buildScene();
    }

    public void welcome() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("settings-window");
        root.setPadding(new Insets(32));
        Theme.apply(root, config.theme);
        Label heading = new Label();
        heading.getStyleClass().add("settings-title");
        Label step = new Label();
        step.getStyleClass().add("field-hint");
        VBox intro = new VBox(6, step, heading);
        root.setTop(intro);
        ScrollPane content = new ScrollPane();
        content.setFitToWidth(true);
        content.getStyleClass().add("settings-scroll");
        BorderPane.setMargin(content, new Insets(16, 0, 16, 0));
        root.setCenter(content);
        var general = buildGeneralSection(false);
        var keyboard = general.getContent();
        general.setContent(null);
        rootsField = new TextArea(String.join("\n", config.roots));
        rootsField.setPrefRowCount(5);
        rootsField.setAccessibleText("Folders to search");
        var appsOnly = new CheckBox("Apps only · skip personal folders and disk search");
        rootsField.disableProperty().bind(appsOnly.selectedProperty());
        var add = folderButton();
        add.disableProperty().bind(appsOnly.selectedProperty());
        var beyond = check("Include Everything or Windows Search for indexed names and content",
                config.diskSearch, v -> config.diskSearch = v);
        beyond.disableProperty().bind(appsOnly.selectedProperty());
        VBox locations = new VBox(12, appsOnly, rootsField, add, beyond);
        VBox finish = new VBox(18, new Label("Type a name to search. Use ↑ and ↓ to select, then Enter to open."),
                new Label("Ctrl P previews a result. Ctrl K shows actions. Press ? for all shortcuts."),
                new Label("Change these choices at any time with Ctrl + comma."));
        var pages = List.of(keyboard, locations, finish);
        var headings = List.of("Choose your shortcut", "Choose where to search", "Ready to search");
        Button next = new Button("Next");
        next.setDefaultButton(true);
        Button back = new Button("Back");
        HBox buttons = new HBox(10, back, next);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        root.setBottom(buttons);
        int[] current = {0};
        Runnable display = () -> {
            int page = current[0];
            step.setText("Lumen   /   " + (page + 1) + " of 3");
            heading.setText(headings.get(page));
            content.setContent(pages.get(page));
            content.setVvalue(0);
            back.setDisable(page == 0);
            next.setText(page == 2 ? "Start searching" : "Next");
        };
        back.setOnAction(e -> { current[0]--; display.run(); });
        next.setOnAction(e -> {
            if (current[0] == 0 && HotkeySpec.isValid(hotkeyField.getText())
                    && !hotkeyField.getText().equals(config.hotkey)) applyHotkeyNow(hotkeyField.getText());
            if (current[0] == 2) stage.close();
            else { current[0]++; display.run(); }
        });
        stage.setOnHiding(e -> {
            if (appsOnly.isSelected()) {
                rootsField.clear();
                config.diskSearch = false;
            }
        });
        stage.getScene().setRoot(root);
        display.run();
    }

    private void buildScene() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("settings-window");
        Theme.apply(root, config.theme);
        Label brand = new Label("Lumen");
        brand.getStyleClass().add("brand");
        Label caption = new Label("Settings");
        caption.getStyleClass().add("field-hint");
        VBox sidebar = new VBox(5, new VBox(2, brand, caption));
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(178);
        VBox.setMargin(sidebar.getChildren().getFirst(), new Insets(0, 10, 22, 10));
        root.setLeft(sidebar);

        Label heading = new Label();
        heading.getStyleClass().add("settings-title");
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("settings-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        ToggleGroup group = new ToggleGroup();
        for (TitledPane page : java.util.List.of(buildGeneralSection(true), buildAppearanceSection(),
                buildSearchSection(), buildClipboardSection(), buildCommandsSection(), buildProviders(), buildIndex(), buildAdvanced())) {
            ToggleButton button = new ToggleButton(page.getText());
            button.setToggleGroup(group);
            button.setMaxWidth(Double.MAX_VALUE);
            javafx.scene.Node panel = page.getContent();
            page.setContent(null);
            button.setOnAction(e -> {
                capturingHotkey = false;
                group.selectToggle(button);
                heading.setText(page.getText());
                scroll.setContent(panel);
                scroll.setVvalue(0);
            });
            sidebar.getChildren().add(button);
            if (group.getSelectedToggle() == null) button.fire();
        }
        Label note = new Label("Changes save when you close settings.");
        note.getStyleClass().add("field-hint");
        Button done = new Button("Done");
        done.setDefaultButton(true);
        done.setCancelButton(true);
        done.setOnAction(e -> stage.close());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(8, note, gap, done);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox page = new VBox(18, heading, scroll, bar);
        page.setMinWidth(0);
        page.setPadding(new Insets(28));
        root.setCenter(page);
        stage.setOnHidden(e -> {
            statsTimer.stop();
            applyChanges();
            closed.run();
        });
        Scene scene = new Scene(root, SCENE_WIDTH, SCENE_HEIGHT);
        java.net.URL css = getClass().getResource("/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }

        // Live hotkey capture via scene filter - intercepts any key event before it reaches controls
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKeyEvent);

        stage.setScene(scene);
    }

    /**
     * Live hotkey capture: when the hotkey field is focused, capture any modifier+key combination.
     * Shows the detected key combo immediately without typing. Press Esc to clear.
     */
    private void handleKeyEvent(KeyEvent e) {
        if (!capturingHotkey) {
            return;
        }

        // Check if this is a hotkey-like combination (modifier + key)
        if (e.getCode().isModifierKey()) { e.consume(); return; }
        if (e.getCode() == KeyCode.TAB) { capturingHotkey = false; return; }
        boolean isModifierPressed = e.isAltDown() || e.isControlDown() || e.isMetaDown() || e.isShiftDown();
        boolean isKeyCode = e.getCode() != KeyCode.UNDEFINED;

        if (isModifierPressed && isKeyCode) {
            capturingHotkey = false;
            String detected = hotkeyFromEvent(e);
            if (HotkeySpec.isValid(detected)) {
                hotkeyField.setText(detected);
                e.consume();
            } else {
                // Invalid - start capturing again
                capturingHotkey = true;
            }
            return;
        }

        if (e.getCode() == KeyCode.ESCAPE && capturingHotkey) {
            capturingHotkey = false;
            hotkeyField.setText("");
            e.consume();
        }
    }

    /** Convert a JavaFX key event to the HotkeyManager string format. */
    private String hotkeyFromEvent(KeyEvent e) {
        StringBuilder sb = new StringBuilder();
        if (e.isControlDown()) sb.append("CTRL+");
        if (e.isAltDown()) sb.append("ALT+");
        if (e.isShiftDown()) sb.append("SHIFT+");
        if (e.isMetaDown()) sb.append("WIN+");

        String keyName = switch (e.getCode()) {
            case KeyCode.SPACE -> "SPACE";
            case KeyCode.ENTER -> "ENTER";
            case KeyCode.TAB -> "TAB";
            case KeyCode.ESCAPE -> "ESC";
            case KeyCode.BACK_QUOTE, KeyCode.QUOTE -> "BACKTICK";
            case KeyCode.DIGIT0 -> "0";
            case KeyCode.DIGIT1 -> "1";
            case KeyCode.DIGIT2 -> "2";
            case KeyCode.DIGIT3 -> "3";
            case KeyCode.DIGIT4 -> "4";
            case KeyCode.DIGIT5 -> "5";
            case KeyCode.DIGIT6 -> "6";
            case KeyCode.DIGIT7 -> "7";
            case KeyCode.DIGIT8 -> "8";
            case KeyCode.DIGIT9 -> "9";
            case KeyCode.A -> "A";
            case KeyCode.B -> "B";
            case KeyCode.C -> "C";
            case KeyCode.D -> "D";
            case KeyCode.E -> "E";
            case KeyCode.F -> "F";
            case KeyCode.G -> "G";
            case KeyCode.H -> "H";
            case KeyCode.I -> "I";
            case KeyCode.J -> "J";
            case KeyCode.K -> "K";
            case KeyCode.L -> "L";
            case KeyCode.M -> "M";
            case KeyCode.N -> "N";
            case KeyCode.O -> "O";
            case KeyCode.P -> "P";
            case KeyCode.Q -> "Q";
            case KeyCode.R -> "R";
            case KeyCode.S -> "S";
            case KeyCode.T -> "T";
            case KeyCode.U -> "U";
            case KeyCode.V -> "V";
            case KeyCode.W -> "W";
            case KeyCode.X -> "X";
            case KeyCode.Y -> "Y";
            case KeyCode.Z -> "Z";
            default -> {
                if (e.getCode().name().startsWith("F") && e.getCode().name().length() <= 4) {
                    yield e.getCode().name();
                }
                yield e.getCode().name().replace("_", "");
            }
        };
        sb.append(keyName);
        return sb.toString();
    }

    private TitledPane buildGeneralSection(boolean showGuide) {
        VBox vbox = new VBox(12);
        vbox.setPadding(new Insets(10, 0, 0, 0));

        // Hotkey label and field
        Label hotkeyLabel = new Label("Hotkey");
        hotkeyLabel.getStyleClass().add("field-label");
        hotkeyField = new TextField(config.hotkey);
        hotkeyField.setEditable(false);
        hotkeyField.setAccessibleText("Global shortcut. Press Enter to record.");
        hotkeyField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                capturingHotkey = true;
                hotkeyField.clear();
                event.consume();
            }
        });
        hotkeyField.focusedProperty().addListener((o, was, focused) -> {
            if (!focused) {
                capturingHotkey = false;
                if (hotkeyField.getText().isBlank()) hotkeyField.setText(config.hotkey);
            }
        });
        hotkeyField.setMaxWidth(180);
        hotkeyField.setPrefWidth(180);
        hotkeyField.setAlignment(Pos.CENTER);
        hotkeyField.setFocusTraversable(true);

        // Make field clickable to start live capture
        hotkeyField.setOnMouseClicked(e -> {
            capturingHotkey = true;
            hotkeyField.setText("");
            e.consume();
        });

        // Live capture hint
        Label hintLabel = new Label("Click the field, then press a key combination to capture it. Esc clears.");
        hintLabel.getStyleClass().add("field-hint");
        hintLabel.setWrapText(true);

        // Apply hotkey button
        Button applyHotkeyBtn = new Button("Apply");
        applyHotkeyBtn.setOnAction(e -> {
            String newSpec = hotkeyField.getText().trim();
            if (!newSpec.isBlank() && HotkeySpec.isValid(newSpec)) {
                applyHotkeyNow(newSpec);
            } else {
                hotkeyField.getStyleClass().add("invalid");
                javafx.animation.PauseTransition clearStyle = new javafx.animation.PauseTransition(javafx.util.Duration.millis(900));
                clearStyle.setOnFinished(ev -> hotkeyField.getStyleClass().remove("invalid"));
                clearStyle.playFromStart();
            }
        });

        HBox hotkeyBox = new HBox(10, hotkeyLabel, hotkeyField, applyHotkeyBtn);
        hotkeyBox.setAlignment(Pos.CENTER_LEFT);
        vbox.getChildren().addAll(hotkeyBox, hintLabel);

        // Show current registration status
        StatusLabel statusLabel = new StatusLabel("Status: " + statusSummary());
        statusLabel.setWrapText(true);
        Label shortcuts = new Label("Keyboard shortcuts");
        shortcuts.getStyleClass().add("field-label");
        VBox.setMargin(shortcuts, new Insets(14, 0, 0, 0));
        ComboBox<String> language = new ComboBox<>();
        language.getItems().addAll("English", "Español");
        language.setValue(config.language);
        language.setOnAction(e -> { config.language = language.getValue(); appearanceChanged.run(); });
        vbox.getChildren().addAll(statusLabel, loginToggle(), check("Keep open until Esc",
                !config.hideOnFocusLoss, enabled -> config.hideOnFocusLoss = !enabled),
                row("Search bar language", language));
        if (!showGuide) return new TitledPane("General", vbox);
        vbox.getChildren().add(shortcuts);
        for (String[] pair : new String[][]{{"Choose search category", "Ctrl 1–6"},
                {"Show or hide preview", "Ctrl P / Ctrl Tab"}, {"Rebuild index", "F5"}, {"Shortcut guide", "?"}, {"Show actions", "Ctrl K"},
                {"Reveal in Explorer", "Ctrl Enter"}, {"Open settings", "Ctrl ,"}}) {
            Label keys = new Label(pair[1]);
            keys.getStyleClass().add("kbd");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox row = new HBox(new Label(pair[0]), gap, keys);
            row.setAlignment(Pos.CENTER_LEFT);
            vbox.getChildren().add(row);
        }

        return new TitledPane("General", vbox);
    }

    /** Returns a short status summary for the settings display. */
    private String statusSummary() {
        HotkeyManager.Status status = HotkeyManager.currentStatus();
        if (status.registered()) {
            String primary = status.primary() ? "primary" : "fallback";
            return status.label() + " (" + primary + ") - " + (status.detail());
        }
        return "Not registered - " + (status.detail());
    }

    private TitledPane buildSearchSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        CheckBox enableAi = new CheckBox("Send prompts to the selected AI backend (use with 'llm', 'ai', 'chat', 'ask')");
        enableAi.setSelected(config.enableAISearch);
        enableAi.setOnAction(e -> config.enableAISearch = enableAi.isSelected());

        Label backendLabel = new Label("AI backend");
        backendLabel.getStyleClass().add("field-label");
        ComboBox<String> backendBox = new ComboBox<>();
        backendBox.getItems().addAll(
                "Auto — prefer an installed CLI",
                "Codex — ChatGPT subscription",
                "Claude — Claude Code subscription",
                "HTTP endpoint — OpenAI-compatible URL");
        backendBox.setValue(switch (config.aiBackend == null ? "auto" : config.aiBackend) {
            case "codex" -> backendBox.getItems().get(1);
            case "claude" -> backendBox.getItems().get(2);
            case "free" -> backendBox.getItems().get(3);
            default -> backendBox.getItems().get(0);
        });
        backendBox.setOnAction(e -> config.aiBackend = switch (backendBox.getSelectionModel().getSelectedIndex()) {
            case 1 -> "codex";
            case 2 -> "claude";
            case 3 -> "free";
            default -> "auto";
        });

        Label status = new Label(dev.lumen.ai.AiBackends.statusReport(config));
        status.getStyleClass().add("field-hint");
        status.setWrapText(true);

        Button testBtn = new Button("Test AI");
        Label testResult = new Label("");
        testResult.getStyleClass().add("field-hint");
        testResult.setWrapText(true);
        testBtn.setOnAction(e -> {
            testBtn.setDisable(true);
            testResult.setText("Testing " + config.aiBackend + "…");
            String backendId = config.aiBackend;
            Thread.ofVirtual().name("lumen-ai-test").start(() -> {
                String text;
                try {
                    text = dev.lumen.ai.AiBackends.test(config, backendId);
                } catch (Exception ex) {
                    text = "Failed: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
                }
                final String resultText = text;
                javafx.application.Platform.runLater(() -> {
                    testResult.setText(resultText);
                    testBtn.setDisable(false);
                });
            });
        });
        HBox testRow = new HBox(10, testBtn, testResult);
        testRow.setAlignment(Pos.CENTER_LEFT);

        Label aiHint = new Label("Codex and Claude use your existing CLI subscription login. "
                + "The HTTP endpoint uses aiSearchBaseUrl / aiSearchModel in config.json.");
        aiHint.getStyleClass().add("field-hint");
        aiHint.setWrapText(true);

        // Roots
        Label rootsLabel = new Label("Search folders · one per line · restart to reindex");
        rootsLabel.getStyleClass().add("field-label");
        rootsField = new TextArea(String.join("\n", config.roots));
        rootsField.setPrefHeight(80);
        rootsField.setMaxHeight(100);
        rootsField.setWrapText(true);

        // Exclusions
        Label exclLabel = new Label("Excluded folders · separated by commas");
        exclLabel.getStyleClass().add("field-label");
        exclField = new TextField(String.join(", ", config.excludedDirs));
        exclField.setPrefWidth(400);
        exclField.setMaxWidth(400);

        CheckBox diskSearch = new CheckBox("Search beyond these folders with Everything or Windows Search");
        diskSearch.setSelected(config.diskSearch);
        diskSearch.setWrapText(true);
        diskSearch.setOnAction(event -> config.diskSearch = diskSearch.isSelected());
        Label diskHint = new Label("Includes indexed file contents on Windows Search. Applies when settings close.");
        diskHint.setWrapText(true);
        diskHint.getStyleClass().add("hint");
        vbox.getChildren().addAll(enableAi, backendLabel, backendBox, status, testRow,
                aiHint, rootsLabel, rootsField, folderButton(), exclLabel, exclField,
                number("Folder depth", 1, 24, config.maxDepth, v -> config.maxDepth = v), diskSearch, diskHint);

        return new TitledPane("Search", vbox);
    }

    private TitledPane buildClipboardSection() {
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

    private TitledPane buildCommandsSection() {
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

    private Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> action.run());
        return b;
    }

    private HBox row(String text, Control input) {
        Label label = new Label(text);
        label.setLabelFor(input);
        HBox.setHgrow(input, Priority.ALWAYS);
        label.setMinWidth(172);
        input.setAccessibleText(text);
        HBox box = new HBox(12, label, input);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private HBox number(String name, int min, int max, int current, java.util.function.IntConsumer apply) {
        Spinner<Integer> spinner = new Spinner<>(min, max, current);
        spinner.setPrefWidth(115);
        spinner.valueProperty().addListener((obs, old, val) -> {
            apply.accept(val);
            appearanceChanged.run();
        });
        return row(name, spinner);
    }

    private CheckBox check(String text, boolean selected, java.util.function.Consumer<Boolean> apply) {
        CheckBox box = new CheckBox(text);
        box.setSelected(selected);
        box.setOnAction(e -> apply.accept(box.isSelected()));
        return box;
    }

    private Button folderButton() {
        return button("Add folder…", () -> {
            var chosen = new javafx.stage.DirectoryChooser().showDialog(stage);
            if (chosen != null && rootsField.getText().lines().noneMatch(chosen.getPath()::equalsIgnoreCase))
                rootsField.setText((rootsField.getText().strip() + "\n" + chosen.getPath()).strip());
        });
    }

    private CheckBox loginToggle() {
        Path shortcut = Path.of(System.getenv().getOrDefault("APPDATA", "."),
                "Microsoft", "Windows", "Start Menu", "Programs", "Startup", "Lumen.lnk");
        Path paused = shortcut.resolveSibling("Lumen.lnk.disabled");
        String exe = System.getProperty("jpackage.app-path");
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

    private TitledPane buildProviders() {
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

    private dev.lumen.content.ContentProvider content;
    private final Label contentStatus = new Label("Off");

    public void contentProvider(dev.lumen.content.ContentProvider provider) {
        content = provider;
        contentStatus.setText(provider.status());
    }

    private VBox contentControls() {
        var title = new Label("Search inside documents");
        title.getStyleClass().add("settings-title");
        var note = new Label("Opt in by choosing folders and starting a scan. Extracted text is stored locally "
                + "without encryption. Scanning pauses on battery. Stopping keeps the database.");
        note.setWrapText(true);
        var folders = new TextArea(String.join("\n", config.contentRoots));
        folders.setPromptText("Absolute folder paths · one per line");
        folders.setPrefRowCount(2);
        var add = button("Add folder…", () -> {
            var folder = new javafx.stage.DirectoryChooser().showDialog(stage);
            if (folder != null) folders.appendText((folders.getText().isBlank() ? "" : "\n") + folder);
        });
        var extensions = new TextField(config.contentExtensions);
        var exclusions = new TextArea(String.join("\n", config.contentExclusions));
        exclusions.setPrefRowCount(2);
        exclusions.setPromptText("Folder paths or globs, one per line · e.g. Private or *.key");
        var duty = new Spinner<Integer>(1, 100, Math.clamp(config.contentDutyPercent, 1, 100), 5);
        var rate = new Spinner<Integer>(64, 65536, Math.clamp(config.contentKiBPerSecond, 64, 65536), 256);
        var error = new Label();
        error.setWrapText(true);
        java.util.function.Consumer<Boolean> start = reset -> {
            if (content == null) return;
            try {
                List<String> roots = folders.getText().lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
                if (roots.isEmpty() || roots.stream().anyMatch(s -> !Path.of(s).isAbsolute())
                        || extensions.getText().isBlank()) throw new IllegalArgumentException();
                var policy = new dev.lumen.content.Policy(roots, extensions.getText(),
                        exclusions.getText().lines().map(String::strip).filter(s -> !s.isEmpty()).toList(),
                        duty.getValue(), rate.getValue());
                policy.patterns();
                config.contentRoots = roots;
                config.contentExtensions = policy.extensions();
                config.contentExclusions = policy.exclusions();
                config.contentDutyPercent = policy.duty();
                config.contentKiBPerSecond = policy.rate();
                config.contentEnabled = true;
                config.save();
                content.configure(config, reset);
                error.setText("");
                updateStats();
            } catch (IllegalArgumentException ex) {
                error.setText("Check the absolute folder paths, extensions and exclusion patterns.");
            }
        };
        java.util.function.Consumer<Boolean> stop = delete -> {
            if (content == null) return;
            if (delete) {
                var alert = new Alert(Alert.AlertType.CONFIRMATION,
                        "Delete all indexed text and stop scanning? Original files are kept.");
                alert.initOwner(stage);
                if (alert.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            }
            config.contentEnabled = false;
            config.save();
            content.configure(config, delete);
            updateStats();
        };
        return new VBox(8, title, note, contentStatus, folders, add, new Label("Extensions"), extensions,
                new Label("Never index"), exclusions, row("Worker duty cycle (%)", duty),
                row("Input budget (KiB/s)", rate), new FlowPane(6, 6,
                        button("Apply & scan", () -> start.accept(false)),
                        button("Rebuild", () -> start.accept(true)),
                        button("Stop", () -> stop.accept(false)),
                        button("Delete index…", () -> stop.accept(true))), error);
    }

    private void updateStats() {
        if (content != null) contentStatus.setText(content.status());
        try {
            var file = config.indexPath();
            String details = Files.exists(file) ? String.format(" · %.1f MiB%nLast saved %s",
                    Files.size(file) / 1048576.0, Files.getLastModifiedTime(file).toInstant()
                            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0)) : "";
            indexSummary.setText(String.format("%,d items", indexStore.size()) + details + "\n" + indexStatus.get());
        } catch (java.io.IOException ex) { indexSummary.setText("Index file unavailable"); }
    }

    private TitledPane buildIndex() {
        indexSummary = new Label();
        updateStats();
        return new TitledPane("Index", new VBox(14, indexSummary,
                button("Rebuild now", () -> { applyChanges(); rebuild.run(); indexSummary.setText("Updating index…"); }),
                button("Open data folder", () -> ShellLauncher.open(Config.dataDir().toString())), contentControls()));
    }

    private TitledPane buildAdvanced() {
        Label status = new Label("Export excludes secrets, commands, AI and clipboard permissions.");
        status.setWrapText(true);
        VBox box = new VBox(12, check("Release idle memory after 10 seconds (first search may take longer)",
                config.releaseIdleMemory, v -> config.releaseIdleMemory = v),
                check("Log errors only", config.errorsOnly, v -> config.errorsOnly = v),
                button("Open log", () -> ShellLauncher.open(Config.dataDir().resolve("lumen.log").toString())),
                status);
        for (String action : List.of("Export preferences", "Import preferences", "Reset preferences")) {
            box.getChildren().add(button(action, () -> {
                FileChooser chooser = new FileChooser();
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
                try {
                    if (action.startsWith("Export")) {
                        chooser.setInitialFileName("lumen-preferences.json");
                        var file = chooser.showSaveDialog(stage);
                        if (file == null) return;
                        applyChanges();
                        config.exportPreferences(file.toPath());
                        status.setText("Preferences exported.");
                        return;
                    }
                    var file = action.startsWith("Import") ? chooser.showOpenDialog(stage) : null;
                    if (action.startsWith("Import") && file == null) return;
                    var confirm = new Alert(Alert.AlertType.CONFIRMATION,
                            "Replace appearance, hotkey, search locations and web destinations? Only import trusted files.",
                            ButtonType.CANCEL, ButtonType.OK);
                    confirm.initOwner(stage);
                    if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
                    String before = config.hotkey;
                    if (file == null) config.applyPreferences(new Config());
                    else config.importPreferences(file.toPath());
                    if (!before.equals(config.hotkey)) applyHotkeyNow(config.hotkey);
                    buildScene();
                    applyChanges();
                } catch (java.io.IOException | RuntimeException ex) {
                    status.setText("Could not complete this action. Check the file and its settings.");
                }
            }));
        }
        return new TitledPane("Advanced", box);
    }

    private TitledPane buildAppearanceSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label themeLabel = new Label("Color theme");
        themeLabel.getStyleClass().add("field-label");
        ComboBox<String> themes = new ComboBox<>();
        themes.getItems().addAll("Dark", "Light", "System", "High contrast");
        themes.setValue(config.theme);
        themes.setOnAction(e -> {
            config.theme = themes.getValue();
            Theme.apply(stage.getScene().getRoot(), config.theme);
            appearanceChanged.run();
        });
        CheckBox compact = new CheckBox("Open with just the search bar");
        compact.setSelected(config.compactMode);
        compact.setOnAction(e -> {
            config.compactMode = compact.isSelected();
            appearanceChanged.run();
        });
        Label explanation = new Label("Start typing to see results, or press ↓ to browse quick access.");
        explanation.setWrapText(true);
        explanation.getStyleClass().add("field-hint");

        // Result count
        Spinner<Integer> maxResultsSpinner = new Spinner<>(5, 200, config.maxResults);
        maxResultsSpinner.valueProperty().addListener((obs, old, val) -> {
            config.maxResults = val;
            System.out.println("Max results set to: " + val);
        });

        vbox.getChildren().addAll(themeLabel, themes, compact, explanation,
                number("Width (px)", 640, 1100, config.overlayWidth, v -> {
                    config.overlayWidth = v; config.monitorPositions.clear();
                }),
                number("Distance from top (%)", 0, 75, config.verticalPercent, v -> {
                    config.verticalPercent = v; config.monitorPositions.clear();
                }),
                number("Opacity (%)", 75, 100, config.opacityPercent, v -> config.opacityPercent = v),
                number("Row height (px)", 48, 72, config.rowHeight, v -> config.rowHeight = v),
                check("Reduce motion", config.reduceMotion, v -> config.reduceMotion = v),
                row("Maximum results", maxResultsSpinner));

        return new TitledPane("Appearance", vbox);
    }

    private void applyHotkeyNow(String newSpec) {
        String previous = HotkeyManager.activeSpec();
        config.hotkey = newSpec;
        hotkeyField.setText(newSpec);

        // Reinstall the hotkey with the new combination
        HotkeyManager.uninstall();
        HotkeyManager.install(newSpec, settingsOverlayCallback, label -> {
            // label is the effective key combo, or null if nothing available
            if (label != null) {
                TrayManager.notify("Hotkey set", "Using " + label + " to open Lumen");
                // Update field to show what actually registered
                String effective = HotkeyManager.activeSpec();
                if (effective != null && HotkeySpec.isValid(effective)) config.hotkey = effective;
                hotkeyField.setText(config.hotkey);
                config.save();
            } else {
                TrayManager.notify("Hotkey unavailable",
                        "Another app owns " + newSpec + ". Right-click the tray icon to open Lumen.");
                config.hotkey = previous == null || !HotkeySpec.isValid(previous) ? "ALT+SPACE" : previous;
                hotkeyField.setText(config.hotkey);
                config.save();
                HotkeyManager.install(config.hotkey, settingsOverlayCallback);
            }
        });
    }

    private void applyChanges() {
        capturingHotkey = false;
        config.roots = rootsField.getText().lines().map(String::strip).filter(t -> !t.isEmpty()).toList();
        config.excludedDirs = java.util.Arrays.stream(exclField.getText().split(","))
                .map(String::strip).filter(t -> !t.isEmpty()).toList();
        config.save();
        appearanceChanged.run();
    }

    /** Simple status label that right-aligns its text. */
    private static final class StatusLabel extends Label {
        StatusLabel(String text) {
            setText(text);
            setAlignment(Pos.CENTER_RIGHT);
            getStyleClass().add("field-hint");
        }
    }

    /** Show the settings window, centered over the owner (or the screen when it is hidden). */
    public void show() {
        if (stage.isShowing()) { stage.toFront(); return; }
        statsTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        statsTimer.play();
        Theme.apply(stage.getScene().getRoot(), config.theme);
        stage.setOnShown(event -> {
            double chromeWidth = stage.getWidth() - stage.getScene().getWidth();
            double chromeHeight = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(SCENE_WIDTH + chromeWidth);
            stage.setHeight(SCENE_HEIGHT + chromeHeight);
            centerOnScreen();
            WindowFocus.applyDarkTitleBar(TITLE);
            // The native title may not be set yet at OnShown; defer past a pulse so
            // the title lookup in applyDarkTitleBar can find this window.
            javafx.application.Platform.runLater(() ->
                    javafx.application.Platform.runLater(() -> WindowFocus.applyDarkTitleBar(TITLE)));
            stage.toFront();
            stage.requestFocus();
        });
        stage.showAndWait();
    }

    private void centerOnScreen() {
        javafx.geometry.Rectangle2D bounds;
        if (ownerStage != null && ownerStage.isShowing()) {
            bounds = Screen.getScreensForRectangle(ownerStage.getX(), ownerStage.getY(),
                    ownerStage.getWidth(), ownerStage.getHeight()).stream().findFirst()
                    .orElse(Screen.getPrimary()).getVisualBounds();
        } else {
            bounds = Screen.getPrimary().getVisualBounds();
        }
        stage.setWidth(Math.min(stage.getWidth(), bounds.getWidth()));
        stage.setHeight(Math.min(stage.getHeight(), bounds.getHeight()));
        stage.setX(bounds.getMinX() + Math.max(0, (bounds.getWidth() - stage.getWidth()) / 2));
        stage.setY(bounds.getMinY() + Math.max(0, (bounds.getHeight() - stage.getHeight()) / 2));
    }
}