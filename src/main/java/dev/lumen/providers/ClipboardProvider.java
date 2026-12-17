package dev.lumen.providers;

import com.sun.jna.platform.win32.Crypt32Util;
import dev.lumen.config.Config;
import dev.lumen.core.FuzzyMatcher;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;
import dev.lumen.core.SearchText;
import dev.lumen.util.Json;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Clipboard history provider.
 *
 * <p>Polls the system clipboard on a background thread and keeps the last N text entries.
 * Results appear when the user types {@code clip} or {@code copy} prefix, or when the query
 * matches clipboard content. History can be persisted across restarts.
 */
public final class ClipboardProvider implements Provider {

    private static final int POLL_MS = 500;

    private final Config config;
    private final Path historyFile;
    private final ObjectMapper mapper = Json.mapper();
    private final List<String> history = Collections.synchronizedList(new ArrayList<>());
    private volatile String lastClipboardContent = "";
    private Thread pollerThread;
    private volatile boolean running = false;

    public ClipboardProvider(Config config) {
        this(config, Config.dataDir().resolve("clipboard-history.dpapi"));
        startPolling();
    }

    ClipboardProvider(Config config, Path historyFile) {
        this.config = config;
        this.historyFile = historyFile;
        loadHistory();
    }

    private boolean persist() {
        return config.enableClipboardHistory && config.persistClipboardHistory;
    }

    private void loadHistory() {
        if (!persist()) {
            return;
        }
        try {
            if (Files.isRegularFile(historyFile)) {
                List<String> loaded = mapper.readValue(Crypt32Util.cryptUnprotectData(Files.readAllBytes(historyFile)),
                        new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});
                if (loaded != null) {
                    synchronized (history) {
                        history.addAll(loaded);
                        // Trim to max
                        while (history.size() > config.maxClipboardHistory) {
                            history.remove(history.size() - 1);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[clipboard] could not load history: " + e.getMessage());
        }
    }

    private synchronized void saveHistory() {
        if (!persist()) {
            return;
        }
        try {
            Files.createDirectories(historyFile.getParent());
            Path tmp = historyFile.resolveSibling(historyFile.getFileName() + ".tmp");
            synchronized (history) {
                Files.write(tmp, Crypt32Util.cryptProtectData(mapper.writeValueAsBytes(history)));
            }
            Files.move(tmp, historyFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            System.err.println("[clipboard] could not save history: " + e.getMessage());
        }
    }

    @Override
    public String id() {
        return "clipboard";
    }

    @Override
    public List<String> aliases() {
        return List.of("clip", "copy", "clipboard");
    }

    @Override
    public Set<ItemKind> aliasKinds(String alias) {
        return Set.of(ItemKind.CLIPBOARD);
    }

    @Override
    public int minQueryLength() {
        return 1;
    }

    @Override
    public int order() {
        return 15; // Between IndexProvider (10) and WindowProvider (30)
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    @Override
    public List<Hit> search(SearchQuery query) {
        if (!config.enableClipboardHistory || !query.kinds().contains(ItemKind.CLIPBOARD)) return List.of();
        List<String> tokens = query.tokens();

        // If explicit alias (clip: or copy:) with no filter, show all history
        if (tokens.isEmpty()) {
            synchronized (history) { return buildHits(List.copyOf(history), List.of()); }
        }

        // Build list of candidates with fuzzy scores
        List<ScoredEntry> scored = new ArrayList<>();
        synchronized (history) {
            for (int i = 0; i < history.size(); i++) {
                String entry = history.get(i);
                int score = 0;
                boolean matchedAll = true;

                for (String token : tokens) {
                    String lower = entry.toLowerCase();
                    // Quick contains check first
                    if (!lower.contains(token.toLowerCase())) {
                        // Try fuzzy match as fallback
                        int fuzzy = FuzzyMatcher.scoreToken(token, lower, SearchText.acronym(lower), "");
                        if (fuzzy < 0) {
                            matchedAll = false;
                            break;
                        }
                        score += fuzzy;
                    } else {
                        // Exact substring match - score based on position
                        int pos = lower.indexOf(token.toLowerCase());
                        score += (pos == 0) ? 1000 : (pos < 20 ? 500 : 100);
                    }
                }

                if (matchedAll) {
                    // Boost newer items
                    score += (history.size() - i) * 5;
                    scored.add(new ScoredEntry(entry, score));
                }
            }
        }

        // Sort by score descending
        scored.sort((a, b) -> Integer.compare(b.score, a.score));

        // Take top 20
        List<String> matches = new ArrayList<>();
        for (int i = 0; i < Math.min(20, scored.size()); i++) {
            matches.add(scored.get(i).entry);
        }

        return buildHits(matches, tokens);
    }

    private record ScoredEntry(String entry, int score) {}

    @Override
    public List<Hit> initial() {
        // Show recent clipboard items when query is empty and user types clip/copy
        return List.of();
    }

    private List<Hit> buildHits(List<String> entries, List<String> tokens) {
        List<Hit> hits = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            String text = entries.get(i);
            String display = truncate(text, 80);
            String subtitle = tokens.isEmpty()
                    ? "Clipboard history · Enter to paste"
                    : "Clipboard match · Enter to paste";
            IndexItem item = new IndexItem(display, subtitle, text, ItemKind.CLIPBOARD);
            // Score: newer items first (reverse index), slight boost for filter match
            int score = (entries.size() - i) * 10 + (tokens.isEmpty() ? 0 : 50);
            hits.add(new Hit(item, score));
        }
        return hits;
    }

    private String truncate(String text, int maxLen) {
        String singleLine = text.replaceAll("\\r?\\n", " ↵ ").replaceAll("\\t", " ");
        if (singleLine.length() <= maxLen) {
            return singleLine;
        }
        return singleLine.substring(0, maxLen - 1) + "…";
    }

    private void startPolling() {
        running = true;
        pollerThread = new Thread(this::pollLoop, "clipboard-poller");
        pollerThread.setDaemon(true);
        pollerThread.start();
    }

    private void pollLoop() {
        while (running) {
            try {
                if (!config.enableClipboardHistory) {
                    history.clear();
                    lastClipboardContent = "";
                } else {
                    pollClipboard();
                }
            } catch (RuntimeException ignored) {
                // Clipboard may be temporarily unavailable.
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void pollClipboard() {
        String content = getClipboardText();
        if (content != null && !content.equals(lastClipboardContent)) {
            lastClipboardContent = content;
            addToHistory(content);
        }
    }

    private String getClipboardText() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                return (String) clipboard.getData(DataFlavor.stringFlavor);
            }
        } catch (UnsupportedFlavorException | IOException | IllegalStateException e) {
            // Clipboard busy or unavailable
        }
        return null;
    }

    synchronized void addToHistory(String text) {
        if (!config.enableClipboardHistory || text.isBlank() || text.length() > 10000) {
            return; // Skip empty or huge entries
        }

        synchronized (history) {
            // Remove if already exists (move to front)
            history.remove(text);
            history.add(0, text);
            // Trim to max size
            while (history.size() > config.maxClipboardHistory) {
                history.remove(history.size() - 1);
            }
        }
        saveHistory();
    }

    /** Leave the system clipboard intact. Suppress recapture until the copied text changes. */
    public synchronized void clearHistory() throws IOException {
        history.clear();
        Files.deleteIfExists(historyFile);
        Files.deleteIfExists(historyFile.resolveSibling(historyFile.getFileName() + ".tmp"));
        Files.deleteIfExists(historyFile.resolveSibling("clipboard-history.json"));
        Files.deleteIfExists(historyFile.resolveSibling("clipboard-history.json.tmp"));
    }

    public void shutdown() {
        running = false;
        if (pollerThread != null) {
            pollerThread.interrupt();
        }
    }
}