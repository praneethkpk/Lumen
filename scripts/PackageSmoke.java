import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.*;
import dev.lumen.ui.Overlay;
import dev.lumen.ui.SettingsWindow;
import javafx.application.Platform;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Run against the packaged runtime without showing any windows or registering a hotkey. */
public final class PackageSmoke {
    public static void main(String[] args) throws Exception {
        Config config = new Config();
        Path dir = Path.of(args[0]);
        var usage = new UsageStore(dir.resolve("usage.json"));
        var clipboard = new ClipboardProvider(config);
        var check = new FutureTask<Void>(() -> {
            var stage = new Stage();
            var engine = new SearchEngine(List.of(new CommandProvider(config), new TerminalProvider(),
                    clipboard, new CalculatorProvider()), config, usage);
            var overlay = new Overlay(stage, engine, usage, () -> 0, false);
            overlay.install();
            new SettingsWindow(stage, config, new IndexStore(dir.resolve("index.json")), usage, clipboard);
            var scene = stage.getScene();
            scene.getRoot().applyCss();
            var field = (TextField) scene.lookup(".search-field");
            var list = (ListView<?>) scene.lookup(".result-list");
            field.setText("cmd settings");
            checkSelection(list, "settings");
            field.setText("term cmd");
            checkSelection(list, "cmd");
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, true, false, false));
            if (!scene.lookup(".result-preview").isVisible()) throw new AssertionError("Preview did not open");
            overlay.hide();
            if (scene.lookup(".result-preview").isVisible()) throw new AssertionError("Preview stayed open");
            return null;
        });
        try {
            Platform.startup(check);
            check.get(20, TimeUnit.SECONDS);
            System.out.println("PASS: packaged JavaFX, settings, commands, terminals and preview toggle");
        } finally {
            clipboard.shutdown();
            usage.shutdown();
            Platform.exit();
        }
    }

    private static void checkSelection(ListView<?> list, String expected) {
        var hit = (Hit) list.getSelectionModel().getSelectedItem();
        if (hit == null || !expected.equals(hit.item().path())) throw new AssertionError(expected);
    }
}
