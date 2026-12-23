package dev.lumen.ui;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.*;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.*;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;

public final class UiSmoke {
    private static final double scale = Double.parseDouble(System.getProperty("snapshot.scale", "1"));
    private static final Path out = Path.of("target", scale == 1 ? "ui-check" : "ui-check-" + scale);
    private static Stage stage;
    private static Overlay overlay;
    private static TextField field;
    private static SettingsWindow settings;
    private static Config config;
    private static UsageStore usage;
    private static ClipboardProvider clipboard;
    private static ListView<?> list;

    static void fx(Runnable work) throws Exception {
        var task = new FutureTask<Void>(work, null);
        Platform.runLater(task);
        task.get(10, TimeUnit.SECONDS);
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    static void render(Scene scene, String file) {
        try {
            var root = scene.getRoot();
            root.applyCss();
            double width = scene == stage.getScene() ? 812 : 796;
            root.resize(width, Math.ceil(root.prefHeight(width)));
            if (scene != stage.getScene()) root.resize(796, 566);
            root.layout();
            var params = new SnapshotParameters();
            boolean listing = Boolean.getBoolean("store.screenshots")
                    && List.of("dark", "actions", "light").contains(file);
            if (listing) {
                // Capture the synthetic search window on an opaque, neutral desktop.
                params.setFill(javafx.scene.paint.Color.web(file.equals("dark") ? "#263449" : "#ccd8e6"));
                params.setViewport(new javafx.geometry.Rectangle2D(
                        Math.floor((root.getLayoutBounds().getWidth() * scale - 1920) / 2),
                        Math.floor((root.getLayoutBounds().getHeight() * scale - 1080) / 2), 1920, 1080));
            } else params.setFill(javafx.scene.paint.Color.TRANSPARENT);
            params.setTransform(javafx.scene.transform.Transform.scale(scale, scale));
            var image = root.snapshot(params, null);
            int w = (int) image.getWidth(), h = (int) image.getHeight();
            var result = new BufferedImage(w, h, listing ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
            int[] pixels = new int[w * h];
            image.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), pixels, 0, w);
            result.setRGB(0, 0, w, h, pixels, 0, w);
            ImageIO.write(result, "png", out.resolve(file + ".png").toFile());
            System.out.println(file + " " + w + "x" + h);
        } catch (Exception ex) { throw new RuntimeException(ex); }
    }

    static void key(KeyCode code, boolean ctrl) {
        field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, ctrl, false, false));
    }

    static void awaitRows(int count) throws Exception {
        for (int i = 0; i < 100; i++) {
            var ready = new java.util.concurrent.atomic.AtomicBoolean();
            fx(() -> ready.set(list.getItems().size() == count));
            if (ready.get()) return;
            Thread.sleep(30);
        }
        throw new AssertionError("Expected " + count + " rows");
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(out);
        config = new Config();
        usage = new UsageStore(out.resolve("usage.json"));
        clipboard = new ClipboardProvider(config);
        Platform.startup(() -> {});
        try {
            fx(() -> {
                stage = new Stage();
                var store = new IndexStore(out.resolve("index.json"));
                store.replace(List.of(
                        IndexItem.app("Notepad", "C:\\Windows\\System32\\notepad.exe"),
                        IndexItem.file("Project notes.md", "C:\\Work\\Lumen\\Project notes.md", "Work  /  Lumen"),
                        IndexItem.file("Release notes.pdf", "C:\\Documents\\Release notes.pdf", "Documents"),
                        IndexItem.folder("Notes", "C:\\Documents\\Notes", "Documents"),
                        IndexItem.file("Research notes and design references for the next release of the desktop application.txt",
                                "C:\\Research\\notes.txt", "Documents  /  Research  /  Archive")));
                var engine = new SearchEngine(List.of(new IndexProvider(store,usage,config),
                        new WebSearchProvider(config),new CommandProvider(config),new CalculatorProvider(),new ToolProvider(config)), config,usage);
                overlay = new Overlay(stage,engine,usage,() -> 12480,false);
                overlay.configure(config, () -> {});
                overlay.install();
                settings = new SettingsWindow(stage, config, store, usage, clipboard);
                list = (ListView<?>) stage.getScene().lookup(".result-list");
                field = (TextField) stage.getScene().lookup(".search-field");
                field.setText("note");
            });
            awaitRows(6);
            fx(() -> {
                render(stage.getScene(), "dark");
                check(stage.getScene().getRoot().lookupAll(".item-title").stream()
                        .anyMatch(node -> node instanceof Label l && l.getText().equals("pad")
                                && l.getWidth() > 10), "Notepad suffix visible");
                render(settings.scene(), "settings");
                for (Node node : settings.scene().getRoot().lookupAll(".sidebar .toggle-button")) {
                    ToggleButton button = (ToggleButton) node;
                    button.fire();
                    render(settings.scene(), button.getText().toLowerCase());
                    if (button.getText().equalsIgnoreCase("Advanced")) {
                        var controls = settings.scene().getRoot();
                        var pause = controls.lookupAll(".check-box").stream().map(CheckBox.class::cast)
                                .filter(box -> box.getText().startsWith("Pause update checks")).findFirst().orElseThrow();
                        var checkNow = controls.lookupAll(".button").stream().filter(n -> n instanceof Button b
                                && b.getText().equals("Check for updates")).findFirst().orElseThrow();
                        pause.fire();
                        check(checkNow.isDisabled(), "Pause blocks manual checks");
                        pause.fire();
                        check(!checkNow.isDisabled(), "Resuming restores manual checks");
                    }
                }
                settings.welcome();
                for (int page = 1; page <= 3; page++) {
                    render(settings.scene(), "welcome" + page);
                    if (page < 3) ((Button)settings.scene().getRoot().lookupAll(".button").stream()
                            .filter(node -> node instanceof Button b && b.getText().equals("Next"))
                            .findFirst().orElseThrow()).fire();
                }
                final boolean[] requested = {false};
                overlay.onRebuild(() -> requested[0] = true);
                key(KeyCode.F5, false);
                check(requested[0], "F5 rebuild");
                field.fireEvent(new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        List.of(new InputMethodTextRun("に", InputMethodHighlight.SELECTED_RAW)), "", 0));
                field.setText("intermediate");
                check(list.getItems().size() == 6, "IME composition must not clear results");
                field.setText("note");
                field.fireEvent(new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        List.of(), "", 0));
            });
            fx(() -> {
                field.setText("note");
                key(KeyCode.DIGIT3, true);
            });
            awaitRows(3);
            fx(() -> {
                check(field.getText().equals("note"), "Filtering must preserve text");
                config.theme = "Light";
                overlay.updateAppearance();
                render(stage.getScene(), "light");
                key(KeyCode.DOWN, false);
                key(KeyCode.P,true);
                check(stage.getScene().lookup(".result-preview").isVisible(), "Ctrl P preview");
                key(KeyCode.P,true);
                key(KeyCode.TAB,true);
                check(stage.getScene().lookup(".result-preview").isVisible(), "Preview");
                key(KeyCode.K,true);
                check(!stage.getScene().lookup(".result-preview").isVisible(), "One side panel at a time");
                render(stage.getScene(), "actions");
                key(KeyCode.ESCAPE,false);
                check(stage.getScene().lookup(".action-menu") == null, "Esc closes menu");
                key(KeyCode.DIGIT1,true);
            });
            awaitRows(6);
            fx(() -> {
                field.setText("pdfs");
                field.end();
                key(KeyCode.RIGHT,true);
                check(field.getText().equals("pdfs from last week"), "File phrase completion");
                field.setText("pdfs in documents");
                check(list.getItems().isEmpty() && list.getSelectionModel().getSelectedItem() == null,
                        "Rapid edits must immediately invalidate the old Enter target");
                key(KeyCode.P,true);
                check(!stage.getScene().lookup(".result-preview").isVisible(), "No stale preview while matching");
            });
            awaitRows(1);
            fx(() -> {
                check(((Hit)list.getItems().getFirst()).item().title().equals("Release notes.pdf"), "PDF filter");
                render(stage.getScene(), "intent");
                field.setText("note");
            });
            awaitRows(6);
            fx(() -> {
                config.theme = "High contrast";
                config.rowHeight = 48;
                config.overlayWidth = 660;
                overlay.updateAppearance();
                check(list.getFixedCellSize() == 48, "Density");
                render(stage.getScene(), "contrast");
                config.compactMode = true;
                field.clear();
                overlay.updateAppearance();
                render(stage.getScene(), "compact");
                check(!list.getParent().isManaged(), "Compact hides list");
                key(KeyCode.DOWN,false);
                check(list.getParent().isManaged(), "Down expands list");
                field.setText("calc 15% of 240");
            });
            awaitRows(1);
            fx(() -> {
                check(((Hit) list.getItems().getFirst()).item().path().equals("36"), "percentage");
                field.setText("base64 Hello");
            });
            awaitRows(1);
            fx(() -> {
                check(((Hit) list.getItems().getFirst()).item().path().equals("SGVsbG8="), "developer tool");
                field.setText("calc 100 usd to eur");
            });
            awaitRows(1);
            fx(() -> {
                check(((Hit) list.getItems().getFirst()).item().subtitle().contains("ECB"), "currency date");
                render(stage.getScene(), "currency");
                overlay.shutdown();
            });
        } finally {
            clipboard.shutdown();
            usage.shutdown();
            Platform.exit();
        }
    }
}
