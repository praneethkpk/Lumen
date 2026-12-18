import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.*;
import dev.lumen.ui.Overlay;
import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.FutureTask;

/** Warm offscreen overlay and catalog worker. Prints aggregate process counters only. */
public class MemoryComparison {
    private static Overlay overlay;
    private static Stage stage;

    public static void main(String[] args) throws Exception {
        var config = new Config();
        var usage = new UsageStore(Path.of("target/compare/memory-usage.json"));
        var store = new IndexStore(Path.of("target/compare/memory-index.json"));
        int count = args.length == 0 ? 120_000 : Integer.parseInt(args[0]);
        var items = new ArrayList<>(SyntheticCorpus.build());
        for (int i = items.size(); i < count; i++) {
            String folder = "folder" + i % 200;
            String name = "report " + i + (i % 3 == 0 ? ".pdf" : ".txt");
            items.add(IndexItem.file(name, "C:\\Users\\me\\Documents\\" + folder + "\\" + name, folder));
        }
        store.replace(items);
        items.clear();
        items.trimToSize();
        Platform.startup(() -> {});
        try (var disk = new DiskProvider(config, usage)) {
            var engine = new SearchEngine(List.of(new IndexProvider(store, usage, config), disk), config, usage);
            fx(() -> {
                stage = new Stage();
                overlay = new Overlay(stage, engine, usage, store::size, false);
                overlay.install();
            });
            for (int i = 0; i < 100 && disk.search("report").isEmpty(); i++) Thread.sleep(50);
            for (int i = 0; i < 24; i++) {
                String q = (i % 2 == 0) ? "chrome" : "report";
                fx(() -> ((TextField) stage.getScene().lookup(".search-field")).setText(q));
                Thread.sleep(80);
                fx(() -> {
                    var root = stage.getScene().getRoot();
                    root.applyCss();
                    root.layout();
                });
            }
            System.gc();
            Thread.sleep(800);
            var self = ProcessHandle.current();
            var ids = new ArrayList<String>();
            ids.add(Long.toString(self.pid()));
            self.descendants().forEach(child -> ids.add(Long.toString(child.pid())));
            if (ids.size() < 2) throw new AssertionError("No catalog process");
            String command = "$p=Get-Process -Id " + String.join(",", ids)
                    + "; $p | ForEach-Object { '{0} private {1:N1} MiB, working set {2:N1} MiB' -f "
                    + "$_.ProcessName,($_.PrivateMemorySize64/1MB),($_.WorkingSet64/1MB) };"
                    + "'Total private {0:N1} MiB, summed working sets {1:N1} MiB' -f "
                    + "(($p|Measure-Object PrivateMemorySize64 -Sum).Sum/1MB),"
                    + "(($p|Measure-Object WorkingSet64 -Sum).Sum/1MB)";
            if (new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", command)
                    .inheritIO().start().waitFor() != 0) throw new AssertionError("Cannot read counters");
        } finally {
            if (overlay != null) fx(overlay::shutdown);
            usage.shutdown();
            Platform.exit();
        }
    }

    private static void fx(Runnable work) throws Exception {
        var task = new FutureTask<Void>(work, null);
        Platform.runLater(task);
        task.get();
    }
}
