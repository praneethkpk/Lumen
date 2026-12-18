import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.IndexProvider;
import java.nio.file.Path;
import java.util.*;

/** Run in separate JVMs with each packaged version and compare stdout byte for byte. */
public final class RankingComparison {
    public static void main(String[] args) {
        Path root = Path.of(args[0]);
        var store = new IndexStore(root.resolve("index.json"));
        var usage = new UsageStore(root.resolve("usage.json"));
        try {
            var rows = new ArrayList<IndexItem>();
            var random = new Random(83);
            String[] titles = {"invoice", "report", "budget", "meeting", "résumé"};
            for (int i = 0; i < 20_000; i++) {
                String title = titles[i % titles.length] + "-" + random.nextInt(10000)
                        + "-" + i + (i % 3 == 0 ? ".pdf" : ".txt");
                String folder = "project" + (i % 173);
                rows.add(IndexItem.file(title, "C:\\" + folder + "\\" + title, folder));
            }
            store.replace(rows);
            var provider = new IndexProvider(store, usage, new Config());
            for (int i = 0; i < 100; i++) {
                for (String query : List.of("report " + (1000 + i), i + " invoice",
                        "project" + i + " ext:pdf", "in:project" + i + " 23", "resume " + i + "1")) {
                    var hits = provider.search(query);
                    System.out.println(query + "\t" + hits.size());
                    for (var hit : hits) System.out.println(hit.item().path() + "\t" + hit.score());
                }
            }
        } finally {
            usage.shutdown();
        }
    }
}
