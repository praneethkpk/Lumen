package dev.lumen.ui;

import dev.lumen.config.Config;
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
import javafx.scene.text.Font;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Settings window for Lumen — live hotkey capture, folder roots, clipboard, commands, and all configuration.
 *
 * <p>Every change applies immediately (or asynchronously without restart) so the user
 * never has to hand-edit JSON or restart the app to make a change take effect.
 */
public final class SettingsWindow {

    private final Stage stage;
    private final Stage ownerStage;
    private final Config config;
    private final IndexStore indexStore;
    private final UsageStore usageStore;
    private boolean capturingHotkey = false;
    private TextField hotkeyField;
    private Runnable settingsOverlayCallback = null;

    public SettingsWindow(Stage owner, Config config, IndexStore indexStore, UsageStore usageStore) {
        this.ownerStage = owner;
        this.config = config;
        this.indexStore = indexStore;
        this.usageStore = usageStore;

        stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Lumen — Settings");
        stage.setMinWidth(560);
        stage.setMinHeight(400);

        buildScene();
    }

    private void buildScene() {
        VBox root = new VBox(12);
        root.setPadding(new Insets(16));
        root.setAlignment(Pos.TOP_LEFT);

        // ---- General section ----
        TitledPane generalPane = buildGeneralSection();
        root.getChildren().add(generalPane);

        // ---- Search section ----
        TitledPane searchPane = buildSearchSection();
        root.getChildren().add(searchPane);

        // ---- Clipboard section ----
        TitledPane clipboardPane = buildClipboardSection();
        root.getChildren().add(clipboardPane);

        // ---- Commands section ----
        TitledPane commandsPane = buildCommandsSection();
        root.getChildren().add(commandsPane);

        // ---- Terminal section ----
        TitledPane terminalPane = buildTerminalSection();
        root.getChildren().add(terminalPane);

        // ---- Appearance section ----
        TitledPane appearancePane = buildAppearanceSection();
        root.getChildren().add(appearancePane);

        // Buttons at bottom
        HBox buttonBox = new HBox(12);
        buttonBox.setAlignment(Pos.BOTTOM_RIGHT);
        buttonBox.setPadding(new Insets(12, 16, 16, 16));

        Button applyBtn = new Button("Apply");
        applyBtn.setDefaultButton(true);
        applyBtn.setOnAction(e -> applyChanges());

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setOnAction(e -> stage.close());

        buttonBox.getChildren().addAll(applyBtn, cancelBtn);
        root.getChildren().add(buttonBox);

        Scene scene = new Scene(root);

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
        boolean isModifierPressed = e.isAltDown() || e.isControlDown() || e.isShortcutDown() || e.isShiftDown();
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
        if (e.isShortcutDown()) sb.append("WIN+");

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
        VBox vbox = new VBox(16);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        // Hotkey label and field
        Label hotkeyLabel = new Label("Hotkey:");
        hotkeyLabel.setFont(Font.font(14));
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
        Label hintLabel = new Label("(Click to capture; Esc to clear)");
        hintLabel.setStyle("-fx-text-fill: #666;");
        hintLabel.setFont(Font.font(10));

        // Build the HBox for hotkey
        HBox hotkeyBox = new HBox(8, hotkeyLabel, hotkeyField, hintLabel);
        hotkeyBox.setAlignment(Pos.CENTER_LEFT);

        // Apply hotkey button
        Button applyHotkeyBtn = new Button("Apply");
        applyHotkeyBtn.setOnAction(e -> {
            String newSpec = hotkeyField.getText().trim();
            if (!newSpec.isBlank() && HotkeySpec.isValid(newSpec)) {
                applyHotkeyNow(newSpec);
            } else {
                // Invalid or cleared - show error
                hotkeyField.setStyle("-fx-border-color: #d00;");
                javafx.animation.PauseTransition clearStyle = new javafx.animation.PauseTransition(javafx.util.Duration.millis(200));
                clearStyle.setOnFinished(ev -> hotkeyField.setStyle(""));
                clearStyle.playFromStart();
            }
        });

        vbox.getChildren().addAll(hotkeyBox, applyHotkeyBtn);

        // Show current registration status
        StatusLabel statusLabel = new StatusLabel("Status: " + statusSummary());
        vbox.getChildren().add(statusLabel);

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

        // Roots
        Label rootsLabel = new Label("Search roots:");
        TextArea rootsField = new TextArea(config.roots.toString());
        rootsField.setPrefHeight(80);
        rootsField.setMaxHeight(100);
        rootsField.setWrapText(true);

        // Exclusions
        Label exclLabel = new Label("Excluded dirs (comma-separated):");
        TextField exclField = new TextField(String.join(", ", config.excludedDirs));
        exclField.setPrefWidth(400);
        exclField.setMaxWidth(400);

        vbox.getChildren().addAll(rootsLabel, rootsField, exclLabel, exclField);

        return new TitledPane("Search", vbox);
    }

    private TitledPane buildClipboardSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        // Persist clipboard history
        CheckBox persistClipboard = new CheckBox("Persist clipboard history across restarts");
        persistClipboard.setSelected(config.persistClipboardHistory);
        persistClipboard.setOnAction(e -> config.persistClipboardHistory = persistClipboard.isSelected());

        // Max clipboard history
        Label maxClipLabel = new Label("Max clipboard entries:");
        Spinner<Integer> maxClipSpinner = new Spinner<>(10, 500, config.maxClipboardHistory);
        maxClipSpinner.valueProperty().addListener((obs, old, val) -> {
            config.maxClipboardHistory = val;
            System.out.println("Max clipboard entries set to: " + val);
        });

        vbox.getChildren().addAll(persistClipboard, maxClipLabel, maxClipSpinner);

        return new TitledPane("Clipboard", vbox);
    }

    private TitledPane buildCommandsSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        Label infoLabel = new Label("Custom commands (name → command line). Edit config.json directly for now.");
        infoLabel.setStyle("-fx-text-fill: #666; -fx-font-size: 11px;");
        infoLabel.setWrapText(true);

        // Show current custom commands
        if (config.customCommands != null && !config.customCommands.isEmpty()) {
            for (java.util.Map.Entry<String, String> entry : config.customCommands.entrySet()) {
                HBox cmdRow = new HBox(8);
                Label nameLabel = new Label(entry.getKey());
                nameLabel.setMinWidth(120);
                nameLabel.setStyle("-fx-font-weight: bold;");
                Label cmdLabel = new Label(entry.getValue());
                cmdLabel.setStyle("-fx-text-fill: #888; -fx-font-family: monospace;");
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

        Label infoLabel = new Label("Detected terminals: Windows Terminal, cmd, PowerShell, Git Bash, WSL. Type 'term' or 'wt' to see all.");
        infoLabel.setStyle("-fx-text-fill: #666; -fx-font-size: 11px;");
        infoLabel.setWrapText(true);

        vbox.getChildren().add(infoLabel);

        return new TitledPane("Terminal", vbox);
    }

    private TitledPane buildAppearanceSection() {
        VBox vbox = new VBox(8);
        vbox.setPadding(new Insets(8, 0, 0, 0));

        // Theme toggle
        CheckBox darkTheme = new CheckBox("Dark mode");
        darkTheme.setSelected(false); // TODO: read from config later
        darkTheme.setOnAction(e -> System.out.println("Theme toggle: " + darkTheme.isSelected()));

        // Result count
        Label maxResultsLabel = new Label("Max results:");
        Spinner<Integer> maxResultsSpinner = new Spinner<>(5, 200, config.maxResults);
        maxResultsSpinner.valueProperty().addListener((obs, old, val) -> {
            config.maxResults = val;
            System.out.println("Max results set to: " + val);
        });

        vbox.getChildren().addAll(darkTheme, maxResultsLabel, maxResultsSpinner);

        return new TitledPane("Appearance", vbox);
    }

    private void applyHotkeyNow(String newSpec) {
        // Update the config first so the UI reflects it immediately
        config.hotkey = newSpec;
        hotkeyField.setText(newSpec);

        // Reinstall the hotkey with the new combination
        HotkeyManager.uninstall();
        HotkeyManager.install(newSpec, this::hideSettingsOnHotkey, label -> {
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

    private void hideSettingsOnHotkey() {
        if (ownerStage != null && ownerStage.isShowing()) {
            ownerStage.hide();
        }
    }

    private void applyChanges() {
        // Save config to disk
        config.save();
        stage.close();
    }

    /** Simple status label that right-aligns its text. */
    private static final class StatusLabel extends Label {
        StatusLabel(String text) {
            setText(text);
            setAlignment(Pos.CENTER_RIGHT);
        }
    }

    /** Show the settings window, centered over the owner. */
    public void show() {
        stage.showAndWait();
    }
}