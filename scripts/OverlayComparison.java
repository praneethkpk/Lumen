import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.IndexProvider;
import dev.lumen.ui.Overlay;
import javafx.application.Platform;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/** Field change to selected results and CSS/layout, without physical display or network. */
public final class OverlayComparison {
    private static final String[] QUERIES = {"c", "chr", "chrome", "report", "vsc", "ext:pdf",
            "in:documents report", "apps chrome"};
    private final long[] latency = new long[160];
    private final long[] blocked = new long[160];
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private int sample = -40;
    private long start;
    private TextField field;
    private ListView<?> list;
    private Stage stage;

    public static void main(String[] args) throws Exception {
        Config config = new Config();
        var usage = new UsageStore(Path.of(args[0], "usage.json"));
        var store = new IndexStore(Path.of(args[0], "index.json"));
        store.replace(SyntheticCorpus.build());
        var engine = new SearchEngine(List.of(new IndexProvider(store, usage, config)), config, usage);
        var test = new OverlayComparison();
        try {
            Platform.startup(() -> test.step(() -> test.run(engine, usage, store)));
            test.done.get(90, TimeUnit.SECONDS);
            report("field callback", test.blocked);
            report("field to selection + layout", test.latency);
        } finally {
            usage.shutdown();
            Platform.exit();
        }
    }

    private static void report(String label, long[] data) {
        Arrays.sort(data);
        System.out.printf(Locale.ROOT, "%s p50 %.2f ms p95 %.2f ms%n", label,
                data[data.length/2]/1e6, data[data.length*95/100-1]/1e6);
    }

    private void step(Runnable action) {
        try { action.run(); }
        catch (Throwable ex) { done.completeExceptionally(ex); }
    }

    private void run(SearchEngine engine, UsageStore usage, IndexStore store) {
        stage = new Stage();
        new Overlay(stage, engine, usage, store::size, false).install();
        field = (TextField) stage.getScene().lookup(".search-field");
        list = (ListView<?>) stage.getScene().lookup(".result-list");
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, hit) -> {
            if (hit != null) Platform.runLater(() -> step(this::received));
        });
        type();
    }

    private void type() {
        String query = QUERIES[Math.floorMod(sample, QUERIES.length)];
        start = System.nanoTime();
        field.setText(query);
        if (sample >= 0) blocked[sample] = System.nanoTime() - start;
    }

    private void received() {
        var root = stage.getScene().getRoot();
        root.applyCss();
        root.layout();
        if (sample >= 0) latency[sample] = System.nanoTime() - start;
        if (++sample == latency.length) done.complete(null);
        else Platform.runLater(() -> step(this::type));
    }
}
