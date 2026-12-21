package dev.lumen.core;

import dev.lumen.config.Config;
import dev.lumen.providers.IndexProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FileIntentTest {
    private static final ZoneId ZONE = ZoneId.of("America/New_York");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-09T16:00:00Z"), ZONE);
    @TempDir Path root;

    private static SearchQuery parse(String text) {
        return FileIntent.interpret(SearchQuery.parse(text), CLOCK);
    }

    private static IndexEntry entry(String title, long bytes, String time) {
        return IndexEntry.of(new IndexItem(title, "Downloads", "C:\\Downloads\\" + title, ItemKind.FILE,
                new IndexItem.Attributes(bytes, Instant.parse(time).toEpochMilli())));
    }

    @Test void combinesPathTypeSizeAndCalendarAcrossDaylightSaving() {
        var q = parse("large pdfs in downloads from last week");
        assertTrue(q.tokens().isEmpty());
        assertTrue(q.accepts(entry("a.PDF", 100_000_000, "2026-03-02T05:00:00Z")));
        assertFalse(q.accepts(entry("a.pdf", 99_999_999, "2026-03-08T05:00:00Z")));
        assertFalse(q.accepts(entry("a.pdf", 100_000_000, "2026-03-09T04:00:00Z")));
        assertFalse(q.accepts(entry("a.txt", 100_000_000, "2026-03-08T05:00:00Z")));
        assertEquals(23 * 3600000L, parse("screenshots yesterday").intent().until()
                - parse("screenshots yesterday").intent().from());
        assertTrue(q.accepts(entry("a.pdf", 100_000_000, "2026-03-09T03:59:59Z")));
    }

    @Test void calendarYearsAndRollingDaysUseLocalMidnight() {
        var range = parse("images from last 2 days");
        assertTrue(range.tokens().isEmpty());
        assertEquals(47 * 3600000L, range.intent().until() - range.intent().from());
        assertTrue(parse("photos past 7 days").accepts(entry("a.jpg",1,"2026-03-03T05:00:00Z")));
        assertFalse(parse("photos past 7 days").accepts(entry("a.jpg",1,"2026-03-03T04:59:59Z")));
        assertTrue(parse("pdfs last year").accepts(entry("a.pdf",1,"2026-01-01T04:59:59Z")));
        assertFalse(parse("pdfs this year").accepts(entry("a.pdf",1,"2026-01-01T04:59:59Z")));
        assertNull(parse("past 0 days").intent());
    }

    @Test void strictSizeBoundsAndExtensionAlternatives() {
        var q = parse("videos larger than 500 MB");
        assertFalse(q.accepts(entry("movie.mp4",500000000,Instant.EPOCH.toString())));
        assertTrue(q.accepts(entry("movie.mkv",500000001,Instant.EPOCH.toString())));
        assertTrue(parse("size:<1.5mib").accepts(entry("a",1572863,Instant.EPOCH.toString())));
        assertFalse(parse("size:<1.5mib").accepts(entry("a",1572864,Instant.EPOCH.toString())));
        assertTrue(parse("ext:pdf,txt").accepts(entry("a.txt",1,Instant.EPOCH.toString())));
        assertNull(parse("over the rainbow").intent());
        assertNull(parse("10 km in miles").intent());
        assertNull(parse("size:>999999999999999tb").intent());
        assertNull(parse("kind:app photos").intent());
        assertNull(parse("today").intent());
        assertNull(parse("today + 45 days").intent());
        assertNull(parse("today - 2 days").intent());
    }

    @Test void oldSnapshotsAndLiveFileMetadataRoundTrip() throws Exception {
        var json=root.resolve("items.json");
        Files.writeString(json,"""
                [{"title":"test.pdf","subtitle":"Docs","path":"test.pdf","kind":"FILE"}]
                """);
        var store = new IndexStore(json);
        store.load();
        assertTrue(parse("pdfs").accepts(store.entries().getFirst()));
        assertFalse(parse("modified:today").accepts(store.entries().getFirst()));
        Path file=Files.writeString(root.resolve("報告.pdf"),"12345");
        store.replace(List.of(IndexItem.file("報告.pdf",file.toString(),"Docs",
                Files.readAttributes(file,BasicFileAttributes.class))));
        store.save();
        var restored=new IndexStore(json);
        restored.load();
        assertTrue(parse("pdfs size:>4b").accepts(restored.entries().getFirst()));
        assertEquals(5,restored.entries().getFirst().item().attributes().bytes());
    }

    @Test void datePrefilterTracksSnapshotReplacementAndIgnoresLegacyRows() {
        var store = new IndexStore(root.resolve("dates.json"));
        var config = new Config();
        var usage = new UsageStore(root.resolve("usage.json"));
        try {
            var provider = new IndexProvider(store,usage,config);
            var engine = new SearchEngine(List.of(provider),config,usage);
            assertNull(engine.plan("last 7 days").query().recentHours());
            assertNotNull(engine.plan("last year").query().intent());
            var q = parse("screenshots past 2 days");
            var current = entry("Screenshot.png",5,"2026-03-08T05:00:00Z").item();
            var old = entry("Screenshot2.png",5,"2026-03-08T04:59:59Z").item();
            var legacy = IndexItem.file("Screenshot3.png","Screenshot3.png","Docs");
            store.replace(List.of(legacy));
            assertTrue(provider.search(q).isEmpty());
            store.replace(List.of(old,legacy,current));
            assertEquals(List.of(current), provider.search(q).stream().map(Hit::item).toList());
            store.replace(List.of(old));
            assertTrue(provider.search(q).isEmpty());
        } finally { usage.shutdown(); }
    }

    @Test void routingRankingAndDuplicateShortcuts() {
        var store = new IndexStore(root.resolve("index.json"));
        var config = new Config();
        var usage = new UsageStore(root.resolve("usage.json"));
        try {
            store.replace(List.of(IndexItem.app("Google Chrome","C:\\Apps\\Chrome.lnk"),
                    IndexItem.app("Chrome","c:/apps/chrome.lnk"),
                    IndexItem.app("Visual Studio Code","C:\\Apps\\Code.lnk"),
                    IndexItem.app("Photos","C:\\Apps\\Photos.lnk"),
                    IndexItem.file("Report.pdf","C:\\Docs\\A\\Report.pdf","Docs"),
                    IndexItem.file("Report.pdf","C:\\Docs\\B\\Report.pdf","Docs")));
            var engine=new SearchEngine(List.of(new IndexProvider(store,usage,config)),config,usage);
            assertEquals(5,store.size());
            assertEquals("Google Chrome",engine.search("chorm").getFirst().item().title());
            assertEquals("Visual Studio Code",engine.search("vsc").getFirst().item().title());
            assertEquals("Photos",engine.search("apps photos").getFirst().item().title());
            assertNotNull(engine.plan("last week").query().intent());
            assertEquals(2,engine.search("files pdfs").size());
            engine.rememberOpen("summary","C:\\Docs\\B\\Summary.txt");
            assertEquals("C:\\Docs\\B\\Report.pdf",engine.search("report").getFirst().item().path());
        } finally { usage.shutdown(); }
    }
}
