package dev.lumen.core;

import dev.lumen.config.Config;
import dev.lumen.providers.Provider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class SearchCoordinatorTest {
    @TempDir Path dir;
    UsageStore usage;
    SearchCoordinator coordinator;

    record Source(String id, boolean background, long timeoutMillis,
                  Function<String, List<Hit>> source) implements Provider {
        public List<Hit> search(String text) { return source.apply(text); }
    }

    @BeforeEach void init() { usage = new UsageStore(dir.resolve("usage.json")); }
    @AfterEach void close() {
        if (coordinator != null) coordinator.close();
        usage.shutdown();
    }

    private SearchCoordinator start(Executor executor, Provider... providers) {
        coordinator = new SearchCoordinator(new SearchEngine(List.of(providers), new Config(), usage), executor);
        return coordinator;
    }

    static Hit hit(String name, int score) { return new Hit(IndexItem.app(name, name), score); }

    @Test void cacheDeliversBeforeBackgroundAndInvalidatesOnChange() throws Exception {
        var store = new IndexStore(dir.resolve("index.json"));
        var config = new Config();
        var item = IndexItem.app("Notes", "notes.exe");
        store.replace(List.of(item));
        var index = new dev.lumen.providers.IndexProvider(store, usage, config);
        var q = SearchQuery.parse("notes");
        assertNull(index.cached(q));
        var hits = index.search(q);
        assertEquals(hits, index.cached(q));
        var release = new CountDownLatch(1);
        var updates = new LinkedBlockingQueue<SearchCoordinator.Update>();
        start(Runnable::run, index, new Source("slow", true, 4000, text -> {
            try { release.await(); } catch (InterruptedException ex) { return List.of(); }
            return List.of(hit("Another", 1));
        })).submit("notes", updates::add);
        try {
            var first = updates.poll(2, TimeUnit.SECONDS);
            assertNotNull(first);
            assertEquals(hits, first.hits());
            assertFalse(first.complete());
        } finally { release.countDown(); }
        var last = updates.poll(2, TimeUnit.SECONDS);
        assertTrue(last.complete());
        assertEquals(2, last.hits().size());
        config.maxResults++;
        assertNull(index.cached(q));
        index.search(q);
        usage.pin(item.path());
        assertNull(index.cached(q));
        index.search(q);
        store.replace(List.of());
        assertNull(index.cached(q));
    }

    @Test void coldIndexSearchMergesWithLateResultsAndNeverPublishesStaleSelection() throws Exception {
        var store = new IndexStore(dir.resolve("cold.json"));
        store.replace(List.of(IndexItem.app("Editor", "editor.exe"), IndexItem.app("Paint", "paint.exe")));
        var index = new dev.lumen.providers.IndexProvider(store, usage, new Config());
        var q = SearchQuery.parse("editor");
        assertNull(index.cached(q));
        assertTrue(index.canRunInline(q));
        for (String text : List.of("", "edit notes", "edit ext:txt", "recent:3h", "x".repeat(65)))
            assertFalse(index.canRunInline(SearchQuery.parse(text)), text);

        var gate = new CountDownLatch(1);
        var updates = new LinkedBlockingQueue<SearchCoordinator.Update>();
        var deliveries = new LinkedBlockingQueue<Runnable>();
        start(deliveries::add, index, new Source("slow", true, 5000, text -> {
            try { gate.await(); } catch (InterruptedException ignored) { return List.of(); }
            return List.of(hit("Late", 1));
        }));
        try {
            coordinator.submit("editor", updates::add);
            var stale = deliveries.poll(2, TimeUnit.SECONDS);
            assertNotNull(stale);
            coordinator.submit("paint", updates::add);
            stale.run();
            assertTrue(updates.isEmpty());
            var fresh = deliveries.poll(2, TimeUnit.SECONDS);
            assertNotNull(fresh);
            fresh.run();
            var first = updates.remove();
            assertFalse(first.complete());
            assertEquals("Paint", first.hits().getFirst().item().title());
        } finally { gate.countDown(); }
        var last = deliveries.poll(2, TimeUnit.SECONDS);
        assertNotNull(last);
        last.run();
        var merged = updates.remove();
        assertTrue(merged.complete());
        assertEquals(2, merged.hits().size());
    }

    @Test void localResultsArriveBeforeSlowProviderAndMergeByStableId() throws Exception {
        var release = new CountDownLatch(1);
        var updates = new LinkedBlockingQueue<SearchCoordinator.Update>();
        start(Runnable::run,
                new Source("local", false, 3000, text -> List.of(hit("Local", 50))),
                new Source("slow", true, 3000, text -> {
                    try { release.await(); } catch (InterruptedException ex) { return List.of(); }
                    return List.of(hit("local", 1), hit("Second", 80));
                })).submit("query", updates::add);
        var early = updates.poll(2, TimeUnit.SECONDS);
        assertNotNull(early);
        assertFalse(early.complete());
        assertEquals(List.of(hit("Local", 50)), early.hits());
        release.countDown();
        var last = updates.poll(2, TimeUnit.SECONDS);
        assertTrue(last.complete());
        assertEquals(List.of(hit("Second", 80), hit("Local", 50)), last.hits());
    }

    @Test void queuedResultsOfSupersededAndDismissedQueriesAreDiscarded() throws Exception {
        var deliveries = new LinkedBlockingQueue<Runnable>();
        var shown = new java.util.ArrayList<String>();
        start(deliveries::add, new Source("local", false, 2000, q -> List.of(hit(q, 1))));
        coordinator.submit("old", u -> shown.add("old"));
        var stale = deliveries.poll(2, TimeUnit.SECONDS);
        assertNotNull(stale);
        coordinator.submit("new", u -> shown.add("new"));
        stale.run();
        deliveries.poll(2, TimeUnit.SECONDS).run();
        coordinator.submit("hidden", u -> shown.add("hidden"));
        var hidden = deliveries.poll(2, TimeUnit.SECONDS);
        coordinator.cancel();
        hidden.run();
        assertEquals(List.of("new"), shown);
    }

    @Test void timeoutCompletesEvenWhenNativeWorkIgnoresInterrupt() throws Exception {
        var release = new CountDownLatch(1);
        var completed = new CompletableFuture<List<Hit>>();
        try {
            start(Runnable::run, new Source("local", false, 2000, q -> List.of(hit(q, 10))),
                    new Source("stuck", true, 100, q -> {
                        while (release.getCount() > 0) {
                            try { release.await(); } catch (InterruptedException ignored) {}
                        }
                        return List.of(hit("late", 20));
                    })).submit("result", u -> { if (u.complete()) completed.complete(u.hits()); });
            assertEquals(List.of(hit("result", 10)), completed.get(2, TimeUnit.SECONDS));
        } finally { release.countDown(); }
    }

    @Test void cancellationInterruptsRunningWork() throws Exception {
        CountDownLatch started = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        start(Runnable::run, new Source("slow", true, 5000, q -> {
            started.countDown();
            try { Thread.sleep(5000); } catch (InterruptedException e) { interrupted.countDown(); }
            return List.of();
        })).submit("slow", u -> {});
        assertTrue(started.await(2, TimeUnit.SECONDS));
        coordinator.cancel();
        assertTrue(interrupted.await(2, TimeUnit.SECONDS));
    }

    @Test void burstTypingOnlyDeliversTheFinalQuery() throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var shown = new java.util.ArrayList<String>();
        start(queue::add, new Source("local", false, 2000, q -> List.of(hit(q, 1))));
        for (int i = 0; i < 250; i++) {
            String text = "query" + i;
            coordinator.submit(text, update -> shown.add(update.hits().getFirst().item().title()));
        }
        while (shown.isEmpty()) {
            Runnable task = queue.poll(3, TimeUnit.SECONDS);
            assertNotNull(task);
            task.run();
        }
        assertEquals(List.of("query249"), shown);
    }

    @Test void emptyAndRoutedQueriesMatchSynchronousOrdering() throws Exception {
        var index = new IndexStore(dir.resolve("index.json"));
        index.replace(SyntheticCorpus.build().subList(0, 800));
        Config config = new Config();
        var engine = new SearchEngine(List.of(new dev.lumen.providers.IndexProvider(index, usage, config),
                new dev.lumen.providers.WebSearchProvider(config)), config, usage);
        coordinator = new SearchCoordinator(engine, Runnable::run);
        for (String query : List.of("", "chrome", "apps", "apps chrome", "ext:pdf", "web cats", "ai")) {
            var result = new CompletableFuture<List<Hit>>();
            coordinator.submit(query, u -> { if (u.complete()) result.complete(u.hits()); });
            assertEquals(engine.search(query), result.get(3, TimeUnit.SECONDS), query);
        }
    }
}
