import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.IndexProvider;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Run unmodified against either build's compiled classes. Interleave queries to avoid hot-key bias. */
public final class SearchComparison {
    // More than one cache capacity between identical inputs.
    static final List<String> QUERIES = Boolean.getBoolean("distinct")
            ? java.util.stream.IntStream.range(0, 64).mapToObj(i -> "report " + (1000 + i)).toList()
            : Boolean.getBoolean("stress")
            ? List.of("99999", "report-999999", "in:workspace74 invoice", "ext:zip 812")
            : List.of("c","chr","chrome","report","quarterly report",
            "vsc","ext:pdf","in:documents report","apps chrome");

    public static void main(String[] args) throws Exception {
        int count = Integer.parseInt(args[0]);
        int runs = Integer.parseInt(args[1]);
        Path temp = Files.createTempDirectory("lumen-bench");
        var store = new IndexStore(temp.resolve("index.json"));
        var items = new ArrayList<>(SyntheticCorpus.build());
        for (int i = items.size(); i < count; i++) {
            String folder = "folder" + i % 200;
            String name = "report " + i + (i % 3 == 0 ? ".pdf" : ".txt");
            items.add(IndexItem.file(name, "C:\\Users\\me\\Documents\\" + folder + "\\" + name, folder));
        }
        if (Boolean.getBoolean("mixed")) {
            Random rng = new Random(2026);
            String[] folders = {"Desktop", "Documents", "Videos", "Projects", "Music", "Downloads"};
            String[] titles = {"invoice", "quarterly report", "schedule", "budget", "report", "vacation",
                    "notes", "meeting", "proposal", "chrome", "readme", "server", "index", "app", "archive"};
            String[] extensions = {"pdf", "jpg", "txt", "md", "docx", "java", "png", "mp4", "zip"};
            for (int i = 240; i < count; i++) {
                String folder = folders[rng.nextInt(folders.length)] + "\\workspace" + rng.nextInt(100);
                String name = titles[rng.nextInt(titles.length)] + "-" + i + "." + extensions[rng.nextInt(extensions.length)];
                items.set(i, IndexItem.file(name, "C:\\Users\\me\\" + folder + "\\" + name, folder));
            }
        }
        store.replace(items.subList(0, count));
        items.clear();
        var usage = new UsageStore(temp.resolve("usage.json"));
        if (Boolean.getBoolean("history")) {
            // Include both app usage and a result near the very end of the file index.
            for (int i = 0; i < 40; i++) usage.record(store.entries().get(i).item().path());
            usage.record(store.entries().get(count - 1).item().path());
        }
        var config = new Config();
        var engine = new SearchEngine(List.of(new IndexProvider(store, usage, config)), config, usage);
        long[][] times = new long[QUERIES.size()][runs];
        int results = 0;
        var cpu = ManagementFactory.getThreadMXBean();
        long cpuStart = 0;
        for (int i = -Math.min(runs, 20); i < runs; i++) {
            if (i == 0) {
                System.gc();
                System.out.printf("%d entries, %d samples/query, heap %.1f MiB%n", count, runs,
                        ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed()/1048576.);
                cpuStart = cpu.getCurrentThreadCpuTime();
            }
            for (int j = 0; j < QUERIES.size(); j++) {
                long start = System.nanoTime();
                results += engine.search(QUERIES.get(j)).size();
                if (i >= 0) times[j][i] = System.nanoTime() - start;
            }
        }
        System.out.printf(Locale.ROOT, "CPU %.2f ms/query, results %d%n",
                (cpu.getCurrentThreadCpuTime()-cpuStart)/1e6/runs/QUERIES.size(), results);
        for (int j = 0; j < times.length; j++) {
            Arrays.sort(times[j]);
            System.out.printf(Locale.ROOT, "%-23s %.2f %.2f%n", QUERIES.get(j),
                    times[j][runs/2]/1e6, times[j][(int)Math.ceil(.95*runs)-1]/1e6);
        }
        usage.shutdown();
        Files.deleteIfExists(temp.resolve("usage.json"));
        Files.deleteIfExists(temp);
    }
}
