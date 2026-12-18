package dev.lumen.content;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import java.nio.file.*;
import java.util.*;

public class ContentSmoke {
    /** Inject an AC supply only in this synthetic test worker. */
    public static class FixtureWorker {
        public static void main(String[] args) throws Exception {
            var policy = new com.fasterxml.jackson.databind.ObjectMapper().readValue(System.in, Policy.class);
            Crawl.run(Path.of(args[0]), policy, () -> true);
        }
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "content-check-");
        Path folder = Files.createDirectory(root.resolve("test documents"));
        try (var pdf = new PDDocument()) {
            var page = new PDPage();
            pdf.addPage(page);
            try (var out = new PDPageContentStream(pdf, page)) {
                out.beginText();
                out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                out.newLineAtOffset(40, 600);
                out.showText("invoice number 427");
                out.endText();
            }
            pdf.save(folder.resolve("bill.pdf").toFile());
        }
        try (var doc = new XWPFDocument(); var out = Files.newOutputStream(folder.resolve("letter.docx"))) {
            doc.createParagraph().createRun().setText("invoice number 428");
            doc.write(out);
        }
        for (int i = 0; i < 500; i++)
            Files.writeString(folder.resolve(i + ".txt"), "sample record " + i);
        var config = new Config();
        config.contentEnabled = true;
        config.contentDutyPercent = 100;
        config.contentRoots = List.of(folder.toString());
        var db = root.resolve("content.db");
        try (var provider = new ContentProvider(db, FixtureWorker.class)) {
            provider.configure(config, false);
            waitFor(provider, "Up to date");
            var usage = new UsageStore(root.resolve("usage.json"));
            var engine = new SearchEngine(List.of(provider), config, usage);
            var hits = engine.search("content \"invoice number\"");
            if (hits.size() != 2 || hits.stream().anyMatch(h -> !h.snippet().contains("【invoice number】")))
                throw new AssertionError("Missing PDF or Office phrase: " + hits);
            var times = new long[100];
            for (int i = 0; i < times.length; i++) {
                long start = System.nanoTime();
                if (provider.search("sample record").size() != 12) throw new AssertionError();
                times[i] = System.nanoTime() - start;
            }
            Arrays.sort(times);
            System.out.printf("FTS p50 %.2f p95 %.2f ms%n", times[49]/1e6, times[94]/1e6);
            config.contentExclusions = List.of("*.pdf");
            provider.configure(config, false);
            waitFor(provider, "Up to date");
            if (provider.search("invoice").size() != 1) throw new AssertionError("Exclusion failed");
            config.contentEnabled = false;
            provider.configure(config, true);
            waitFor(provider, "Off");
            if (Files.exists(db) || Files.exists(Path.of(db + "-wal"))) throw new AssertionError("Delete failed");
            usage.shutdown();
            System.out.println("PASS: worker, PDF, DOCX, phrase, exclusions, delete");
        }
    }

    private static void waitFor(ContentProvider provider, String expected) throws Exception {
        for (int i = 0; i < 300; i++) {
            if (provider.status().startsWith(expected)) return;
            if (provider.status().contains("retry") || provider.status().contains("Paused")) break;
            Thread.sleep(100);
        }
        throw new AssertionError(provider.status());
    }
}
