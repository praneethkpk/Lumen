package dev.lumen.providers;

import com.sun.net.httpserver.HttpServer;
import dev.lumen.config.Config;
import dev.lumen.core.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ProviderIntegrationTest {
    @TempDir Path dir;
    final Config config = new Config();
    private UsageStore usage;

    @BeforeEach void setup() { usage = new UsageStore(dir.resolve("usage.json")); }
    @AfterEach void close() { usage.shutdown(); }

    @Test void onlyExplicitPromptsReachTheBackend() throws Exception {
        var requests = new LinkedBlockingQueue<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{\"choices\":[{\"message\":{\"content\":\"Test answer\"}}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, answer.length);
            try (var out = exchange.getResponseBody()) { out.write(answer); }
        });
        server.start();
        config.aiBackend = "free";
        config.aiSearchBaseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        FreeLLMProvider ai = new FreeLLMProvider(config);
        var ready = new CountDownLatch(1);
        ai.setOnAnswer(q -> ready.countDown());
        try {
            SearchEngine engine = new SearchEngine(List.of(ai), config, usage);
            assertTrue(engine.search("ai disabled prompt").isEmpty());
            config.enableAISearch = true;
            for (String q : List.of("", "private file", "ext:pdf ai invoice", "AI.txt", "ai",
                    "kind:app ask secret", "ai-project", "ordinary search")) {
                assertTrue(engine.search(q).isEmpty(), q);
            }
            assertFalse(engine.search("ask pending prompt").isEmpty());
            engine.search("ordinary search");
            assertNull(requests.poll(1, TimeUnit.SECONDS));
            String prompt = "AI Explain C++ in MyProject?";
            assertEquals(ItemKind.AI, engine.search(prompt).getFirst().item().kind());
            assertTrue(ready.await(8, TimeUnit.SECONDS));
            assertTrue(requests.remove().contains("Explain C++ in MyProject?"));
            assertEquals("Test answer", engine.search(prompt).getFirst().item().path());
            assertTrue(requests.isEmpty());
        } finally {
            ai.shutdown();
            server.stop(0);
        }
    }

    @Test void clipboardOptInAndEncryptedRoundTrip() throws Exception {
        Path file = dir.resolve("clipboard.dpapi");
        ClipboardProvider clip = new ClipboardProvider(config, file);
        SearchEngine engine = new SearchEngine(List.of(clip), config, usage);
        clip.addToHistory("disabled");
        config.enableClipboardHistory = true;
        assertTrue(engine.search("clip").isEmpty());
        clip.addToHistory("  indent  ");
        assertFalse(Files.exists(file));
        assertTrue(engine.search("indent").isEmpty());
        assertEquals("  indent  ", engine.search("clip").getFirst().item().path());
        config.persistClipboardHistory = true;
        clip.addToHistory("secret sample");
        clip.shutdown();
        assertFalse(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains("secret sample"));
        var restored = new SearchEngine(List.of(new ClipboardProvider(config, file)), config, usage);
        assertEquals("secret sample", restored.search("clip secret").getFirst().item().path());
        config.enableClipboardHistory = false;
        assertTrue(restored.search("clip").isEmpty());
        Path legacy = dir.resolve("clipboard-history.json");
        Files.writeString(legacy, "legacy");
        clip.clearHistory();
        assertFalse(Files.exists(legacy));
        assertFalse(Files.exists(file));
        config.enableClipboardHistory = true;
        assertTrue(engine.search("clip").isEmpty());
    }

    @Test void commandRoutingAndConfirmationPolicy() {
        config.customCommands.put("custom tool", "tool.exe --test");
        var commands = new CommandProvider(config);
        var terminals = new TerminalProvider();
        var engine = new SearchEngine(List.of(commands, terminals), config, usage);
        assertTrue(engine.search("shutdown").stream().noneMatch(h -> h.item().kind() == ItemKind.COMMAND));
        assertEquals("settings", engine.search("cmd settings").getFirst().item().path());
        for (String id : List.of("restart", "shutdown", "sleep", "lock", "hibernate", "recycle", "signout", "admin")) {
            assertTrue(CommandProvider.find(id).orElseThrow().requiresConfirmation());
        }
        assertFalse(CommandProvider.find("settings").orElseThrow().requiresConfirmation());
        assertTrue(CommandProvider.find("untrusted.exe").isEmpty());
        assertEquals("custom:tool.exe --test", engine.search("run custom tool").getFirst().item().path());
        for (String id : List.of("cmd", "powershell")) {
            var item = engine.search("term " + id).getFirst().item();
            assertEquals(ItemKind.TERMINAL, item.kind());
            assertEquals(id, item.path());
            assertTrue(Files.isRegularFile(TerminalProvider.executable(id).orElseThrow()));
        }
        assertTrue(TerminalProvider.executable("cmd /c echo").isEmpty());
    }

    @Test void bothBuiltInShellsCanStartWithoutExecutingUserCode() throws Exception {
        for (String id : List.of("cmd", "powershell")) {
            String exe = TerminalProvider.executable(id).orElseThrow().toString();
            Process process = (id.equals("cmd")
                    ? new ProcessBuilder(exe, "/d", "/c", "exit 0")
                    : new ProcessBuilder(exe, "-NoProfile", "-NonInteractive", "-Command", "exit 0")).start();
            try {
                assertTrue(process.waitFor(10, TimeUnit.SECONDS));
                assertEquals(0, process.exitValue());
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        }
    }

    @Test void aliasesAreUniqueAcrossAllProviders() {
        var ai = new FreeLLMProvider(config);
        try {
            List<Provider> providers = List.of(ai, new TerminalProvider(), new CommandProvider(config),
                    new ClipboardProvider(config, dir.resolve("history")), new WebSearchProvider(config),
                    new WindowProvider(), new CalculatorProvider(), new EverythingProvider(config, usage),
                    new IndexProvider(new IndexStore(dir.resolve("index.json")), usage, config));
            var seen = new java.util.HashSet<String>();
            for (Provider provider : providers) {
                for (String alias : provider.aliases()) {
                    assertTrue(seen.add(SearchText.normalize(alias)), alias);
                }
            }
        } finally {
            ai.shutdown();
        }
    }
}
