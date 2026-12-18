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
        for (TitledPane page : java.util.List.of(buildGeneralSection(), buildAppearanceSection(),
                buildSearchSection(), buildClipboardSection(), buildCommandsSection(), buildTerminalSection())) {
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
        stage.setOnHidden(e -> applyChanges());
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

    private TitledPane buildGeneralSection() {
        VBox vbox = new VBox(12);
        vbox.setPadding(new Insets(10, 0, 0, 0));

        // Hotkey label and field
        Label hotkeyLabel = new Label("Hotkey");
        hotkeyLabel.getStyleClass().add("field-label");
        hotkeyField = new TextField(config.hotkey);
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
        vbox.getChildren().addAll(statusLabel, shortcuts);
        for (String[] pair : new String[][]{{"Choose search category", "Ctrl 1–6"},
                {"Show or hide preview", "Ctrl Tab"}, {"Show actions", "Ctrl K"},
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
        Label diskHint = new Label("Includes indexed file contents on Windows Search. Restart Lumen to apply.");
        diskHint.setWrapText(true);
        diskHint.getStyleClass().add("hint");
        vbox.getChildren().addAll(enableAi, backendLabel, backendBox, status, testRow,
                aiHint, rootsLabel, rootsField, exclLabel, exclField, diskSearch, diskHint);

        return new TitledPane("Search", vbox);
    }

    private TitledPane buildClipboardSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        CheckBox capture = new CheckBox("Record copied text for clip searches (may include secrets)");
        capture.setSelected(config.enableClipboardHistory);
        capture.setOnAction(e -> config.enableClipboardHistory = capture.isSelected());

        // Persist clipboard history
        CheckBox persistClipboard = new CheckBox("Save new clipboard history encrypted with Windows DPAPI");
        persistClipboard.disableProperty().bind(capture.selectedProperty().not());
        persistClipboard.setSelected(config.persistClipboardHistory);
        persistClipboard.setOnAction(e -> config.persistClipboardHistory = persistClipboard.isSelected());

        // Max clipboard history
        Label maxClipLabel = new Label("Max clipboard entries:");
        Spinner<Integer> maxClipSpinner = new Spinner<>(10, 500, config.maxClipboardHistory);
        maxClipSpinner.valueProperty().addListener((obs, old, val) -> {
            config.maxClipboardHistory = val;
            System.out.println("Max clipboard entries set to: " + val);
        });

        Button clear = new Button("Clear Lumen clipboard history…");
        Label outcome = new Label();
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
        vbox.getChildren().addAll(capture, persistClipboard, maxClipLabel, maxClipSpinner, clear, outcome);

        return new TitledPane("Clipboard", vbox);
    }

    private TitledPane buildCommandsSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label infoLabel = new Label("Custom commands (name → command line). Edit config.json directly for now.");
        infoLabel.getStyleClass().add("field-hint");
        infoLabel.setWrapText(true);

        // Show current custom commands
        if (config.customCommands != null && !config.customCommands.isEmpty()) {
            for (java.util.Map.Entry<String, String> entry : config.customCommands.entrySet()) {
                HBox cmdRow = new HBox(12);
                Label nameLabel = new Label(entry.getKey());
                nameLabel.setMinWidth(120);
                nameLabel.getStyleClass().add("cmd-name");
                Label cmdLabel = new Label(entry.getValue());
                cmdLabel.getStyleClass().add("cmd-value");
                cmdRow.getChildren().addAll(nameLabel, cmdLabel);
                vbox.getChildren().add(cmdRow);
            }
        }

        vbox.getChildren().add(infoLabel);

        return new TitledPane("Commands", vbox);
    }

    private TitledPane buildTerminalSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label infoLabel = new Label("Type term to browse installed shells. Try term cmd or term powershell.");
        infoLabel.getStyleClass().add("field-hint");
        infoLabel.setWrapText(true);

        vbox.getChildren().add(infoLabel);

        return new TitledPane("Terminal", vbox);
    }

    private TitledPane buildAppearanceSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label themeLabel = new Label("Color theme");
        themeLabel.getStyleClass().add("field-label");
        ComboBox<String> themes = new ComboBox<>();
        themes.getItems().addAll("Dark", "Light", "System");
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
        Label maxResultsLabel = new Label("Max results:");
        Spinner<Integer> maxResultsSpinner = new Spinner<>(5, 200, config.maxResults);
        maxResultsSpinner.valueProperty().addListener((obs, old, val) -> {
            config.maxResults = val;
            System.out.println("Max results set to: " + val);
        });

        vbox.getChildren().addAll(themeLabel, themes, compact, explanation, maxResultsLabel, maxResultsSpinner);

        return new TitledPane("Appearance", vbox);
    }

    private void applyHotkeyNow(String newSpec) {
        // Update the config first so the UI reflects it immediately
        config.hotkey = newSpec;
        hotkeyField.setText(newSpec);

        // Reinstall the hotkey with the new combination
        HotkeyManager.uninstall();
        HotkeyManager.install(newSpec, settingsOverlayCallback, label -> {
            // label is the effective key combo, or null if nothing available
            if (label != null) {
                TrayManager.notify("Hotkey set", "Using " + label + " to open Lumen");
                // Update field to show what actually registered
                hotkeyField.setText(label);
            } else {
                TrayManager.notify("Hotkey unavailable",
                        "Another app owns " + newSpec + ". Right-click the tray icon to open Lumen.");
                // Reset to default
                config.hotkey = "ALT+SPACE";
                hotkeyField.setText("ALT+SPACE");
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
            bounds = new javafx.geometry.Rectangle2D(ownerStage.getX(), ownerStage.getY(),
                    ownerStage.getWidth(), ownerStage.getHeight());
        } else {
            bounds = Screen.getPrimary().getVisualBounds();
        }
        stage.setWidth(Math.min(stage.getWidth(), bounds.getWidth()));
        stage.setHeight(Math.min(stage.getHeight(), bounds.getHeight()));
        stage.setX(bounds.getMinX() + Math.max(0, (bounds.getWidth() - stage.getWidth()) / 2));
        stage.setY(bounds.getMinY() + Math.max(0, (bounds.getHeight() - stage.getHeight()) / 2));
    }
}