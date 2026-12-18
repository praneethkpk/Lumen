package dev.lumen.ui;

import dev.lumen.config.Config;
import dev.lumen.calc.Rates;
import dev.lumen.core.*;
import dev.lumen.platform.FileActions;
import dev.lumen.providers.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CalculatorSessionTest {
    private final Config config = new Config();
    private final CalculatorProvider calc = new CalculatorProvider();
    private final SearchEngine engine = new SearchEngine(List.of(calc, new WebSearchProvider(config),
            new CommandProvider(config), new ToolProvider(config)), config, null);
    private String result(String text) { return engine.search(text).getFirst().item().path(); }

    @Test void acceptedVariablesAndHistoryAreSessionLocal() {
        var assignment = engine.search("x = 5").getFirst().item();
        assertTrue(calc.search("x * 2").isEmpty());
        engine.acceptCalculation(assignment);
        assertEquals("10", result("x * 2"));
        assertEquals("5", result("calc history"));
        assertTrue(new CalculatorProvider().search("history").isEmpty());
        assertEquals("36", result("15% of 240"));
        assertEquals(LocalDate.now().plusDays(45).toString(), result("today + 45 days"));
        assertTrue(result("3pm EST in IST").startsWith("01:30 IST"));
        assertEquals("255", result("0xff in decimal"));
        assertEquals("ff", result("255 to hex"));
    }

    @Test void bundledCurrencyIsDatedAndWorksWithoutNetwork(@TempDir Path dir) throws Exception {
        var file = Files.writeString(dir.resolve("ecb.xml"), "broken");
        var rates = new Rates(null);
        var hit = calc.search("100 usd to eur").getFirst().item();
        assertEquals(rates.current().convert("100", "USD", "EUR"), hit.path());
        assertTrue(hit.subtitle().contains("ECB " + rates.current().date()));
        assertThrows(IllegalArgumentException.class, () -> Rates.parse(Files.readAllBytes(file)));
    }

    @Test void localToolsPreservePayloadAndNeverFallThrough() {
        assertEquals("QUJD", result("base64 ABC"));
        assertEquals("ABC", result("unbase64 QUJD"));
        assertEquals("A%20B%26C", result("urlencode A B&C"));
        assertEquals("A B&C", result("urldecode A%20B%26C"));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", result("sha256 abc"));
        assertEquals(4, UUID.fromString(result("uuid")).version());
        assertTrue(result("json {\"Key\":1}").contains("\n"));
        assertTrue(result("regex [A-Z]+ :: xxABC").endsWith("ABC"));
        assertTrue(engine.search("json bad secret").isEmpty());
        assertTrue(engine.search("regex ( :: bad").isEmpty());
        assertEquals("1970-01-01T00:00:00Z", result("timestamp 0"));
        assertEquals("0", result("timestamp 1970-01-01"));
        assertEquals("rgb(255, 0, 0)", result("color #ff0000"));
        assertEquals("#FF0000", result("color rgb(255,0,0)"));
        assertTrue(result("lorem 2").startsWith("Lorem"));
        config.disabledProviders = Set.of("tools");
        assertTrue(engine.search("base64 secret").isEmpty());
    }

    @Test void snippetDoesNotExposeTemplateBeforeActivation() {
        config.snippets = Map.of("signature", "PRIVATE {clipboard}");
        var item = engine.search("snip sig").getFirst().item();
        assertEquals("snippet:signature", item.path());
        assertFalse(item.toString().contains("PRIVATE"));
        assertEquals("2026-01-01 $1 {date} here", ResultLauncher.expand("{date} {clipboard} {selection}",
                "$1 {date}", "here", LocalDate.of(2026,1,1)));
    }

    @Test void webAndCommandsAreDiscoverable() {
        for (String bang : List.of("yt","wiki","gh","so")) {
            String url = result(bang + " A & B");
            assertTrue(url.contains("A%20%26%20B"), url);
            assertFalse(url.contains("google.com"));
        }
        for (String id : List.of("tile left","next monitor","wifi","night light","volume up","bluetooth","dark mode","mute"))
            assertEquals(id, result("cmd " + id));
        for (String name : List.of("wifi","bluetooth","dark mode"))
            assertTrue(CommandProvider.find(name).orElseThrow().requiresConfirmation());
    }

    @Test void filesAndArchivesCannotOverwriteOrEscape(@TempDir Path root) throws Exception {
        Path dir = FileActions.create(root, "project", true);
        Path file = FileActions.create(dir, "a.txt", false);
        Files.writeString(file, "sample");
        assertThrows(java.io.IOException.class, () -> FileActions.create(dir, "../bad", false));
        assertThrows(java.io.IOException.class, () -> FileActions.create(dir, "a.txt", false));
        Path zip = FileActions.zip(dir);
        try (var archive = new ZipFile(zip.toFile())) {
            assertEquals(6, archive.getEntry("project/a.txt").getSize());
        }
        assertThrows(FileAlreadyExistsException.class, () -> FileActions.zip(dir));
        assertEquals("sample", Files.readString(file));
    }
}
