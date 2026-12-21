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
        boolean metadata = Boolean.getBoolean("metadata");
        long now = System.currentTimeMillis();
        var items = new ArrayList<>(SyntheticCorpus.build());
        if (count < 1) throw new IllegalArgumentException("Positive entry count required");
        if (count < items.size()) items.subList(count, items.size()).clear();
        if (metadata) {
            for (int i = 0; i < items.size(); i++) {
                var item = items.get(i);
                if (item.kind() == ItemKind.FILE) items.set(i, new IndexItem(item.title(), item.subtitle(),
                        item.path(), item.kind(), new IndexItem.Attributes(i * 3001L, now - 1000L * i)));
            }
        }
        for (int i = items.size(); i < count; i++) {
            String folder = "folder" + i % 200;
            String name = "report " + i + (i % 3 == 0 ? ".pdf" : ".txt");
            String path = "C:\\Users\\me\\Documents\\" + folder + "\\" + name;
            items.add(metadata ? new IndexItem(name, folder, path, ItemKind.FILE,
                    new IndexItem.Attributes(i * 3001L, now - 1000L * i)) : IndexItem.file(name, path, folder));
        }
        long populated = items.stream().filter(item -> item.attributes() != null).count();
        System.out.printf("Entries %d with metadata %d%n", items.size(), populated);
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
            boolean idle = Boolean.getBoolean("idle");
            if (idle) {
                fx(overlay::hide);
                Thread.sleep(15_000);
            } else System.gc();
            Thread.sleep(800);
            var self = ProcessHandle.current();
            var ids = new ArrayList<String>();
            ids.add(Long.toString(self.pid()));
            self.descendants().forEach(child -> ids.add(Long.toString(child.pid())));
            if (!idle && ids.size() < 2) throw new AssertionError("No catalog process");
            String command = "$p=Get-Process -Id " + String.join(",", ids)
                    + "; $p | ForEach-Object { '{0} private {1:N1} MiB, working set {2:N1} MiB' -f "
                    + "$_.ProcessName,($_.PrivateMemorySize64/1MB),($_.WorkingSet64/1MB) };"
                    + "'Total private {0:N1} MiB, summed working sets {1:N1} MiB' -f "
                    + "(($p|Measure-Object PrivateMemorySize64 -Sum).Sum/1MB),"
                    + "(($p|Measure-Object WorkingSet64 -Sum).Sum/1MB)";
            if (new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", command)
                    .inheritIO().start().waitFor() != 0) throw new AssertionError("Cannot read counters");
            if (idle) {
                var result = new java.util.concurrent.CompletableFuture<long[]>();
                long[] typed = new long[1];
                fx(() -> {
                    var scene = stage.getScene();
                    long start = System.nanoTime();
                    var list = (javafx.scene.control.ListView<?>) scene.lookup(".result-list");
                    list.getSelectionModel().selectedItemProperty().addListener((o, before, after) -> {
                        if (after != null) Platform.runLater(() -> {
                            scene.getRoot().applyCss();
                            scene.getRoot().layout();
                            long end = System.nanoTime();
                            result.complete(new long[]{end - start, end - typed[0]});
                        });
                    });
                    TextField field = (TextField) scene.lookup(".search-field");
                    typed[0] = System.nanoTime();
                    field.setText(System.getProperty("wake.query", "chrome"));
                });
                long[] times = result.get(5, java.util.concurrent.TimeUnit.SECONDS);
                System.out.printf("First local layout after idle %.2f ms (including lookup), field to layout %.2f ms%n",
                        times[0] / 1e6, times[1] / 1e6);
            }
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
