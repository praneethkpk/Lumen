package dev.lumen.core;

import dev.lumen.config.Config;
import dev.lumen.providers.IndexProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RankingRegressionTest {
    @TempDir Path dir;
    final Config config = new Config();
    UsageStore usage;
    IndexStore store;
    SearchEngine engine;

    @BeforeEach void init() {
        store = new IndexStore(dir.resolve("index.json"));
        usage = new UsageStore(dir.resolve("usage.json"));
        engine = new SearchEngine(List.of(new IndexProvider(store, usage, config)), config, usage);
    }
    @AfterEach void close() { usage.shutdown(); }

    @Test void applicationTyposAndAcronyms() {
        store.replace(Arrays.stream(SyntheticCorpus.APP_NAMES).map(n -> IndexItem.app(n, n)).toList());
        for (var pair : Map.of("chorme", "Google Chrome", "notpad", "Notepad", "claculator", "Calculator",
                "spoftiy", "Spotify", "vsc", "Visual Studio Code", "firrfox", "Firefox").entrySet()) {
            assertFalse(engine.search(pair.getKey()).isEmpty(), pair.getKey());
            assertEquals(pair.getValue(), engine.search(pair.getKey()).getFirst().item().title(), pair.getKey());
        }
        assertTrue(engine.search("apps zzzz").isEmpty());
    }

    @Test void queryChoiceIsSpecificAndNeverPersisted() throws Exception {
        store.replace(List.of(IndexItem.app("Example Alpha", "alpha.exe"), IndexItem.app("Example Beta", "beta.exe")));
        engine.rememberOpen("apps exam", "beta.exe");
        usage.recordChoice("ex", "alpha.exe");
        assertEquals("beta.exe", engine.search("exam").getFirst().item().path());
        assertEquals("alpha.exe", engine.search("ex").getFirst().item().path());
        usage.flush();
        assertFalse(java.nio.file.Files.readString(dir.resolve("usage.json")).contains("exam"));
    }

    @Test void latePinAndRecentFiltersSurvivePruningAndIndexChanges() {
        config.maxResults = 3;
        store.replace(SyntheticCorpus.build().subList(0, 1500));
        engine.search("report");
        String path = store.entries().getLast().item().path();
        usage.pin(path);
        assertEquals(path, engine.search("report").getFirst().item().path());
        usage.record(path);
        assertEquals(path, engine.search("recent:1h report").getFirst().item().path());
        assertTrue(engine.search("recent:1h missing").isEmpty());
        store.removePath(path);
        assertTrue(engine.search("recent:1h report").isEmpty());
        store.upsert(IndexItem.app("Zebra", "z.exe"));
        assertEquals("Zebra", engine.search("apps zebra").getFirst().item().title());
    }

    @Test void blockSkippingMatchesUnprunedFileScores() {
        var random = new Random(17);
        var files = new ArrayList<IndexItem>();
        for (int i = 0; i < 3000; i++) {
            var name = List.of("Doc", "Draft", "résumé", "photo", "Résumé project", "June", "2026")
                    .get(random.nextInt(7)) + i + (i % 2 == 0 ? ".pdf" : ".txt");
            files.add(IndexItem.file(name, "C:\\folder\\" + name, "folder"));
        }
        store.replace(files);
        for (String raw : List.of("p", "doc", "resume", "pj", "june 3", "ext:pdf", "olde", "x9", "photo", "2022", "11111", "in:folder 84", "in:c:\\folder 2")) {
            SearchQuery q = SearchQuery.parse(raw);
            var exhaustive = new ArrayList<Integer>();
            for (var e : store.entries()) {
                if (!q.accepts(e)) continue;
                int sum = q.tokens().isEmpty() ? 100 : 0;
                for (var token : q.tokens()) {
                    int score = FuzzyMatcher.scoreToken(token, e.nameLower(), e.nameAcronym(), e.pathLower());
                    if (score < 0) { sum = -1; break; }
                    sum += score;
                }
                if (sum >= 0) exhaustive.add(sum - Math.min(12, e.pathDepth()));
            }
            assertEquals(exhaustive.stream().sorted(Comparator.reverseOrder()).limit(config.maxResults).toList(),
                    engine.search(raw).stream().map(Hit::score).toList(), raw);
        }
    }
}
