package dev.lumen.providers;

import dev.lumen.ai.AiBackend;
import dev.lumen.ai.AiBackends;
import dev.lumen.config.Config;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * AI answers via a local subscription CLI (Codex or Claude Code) or an OpenAI-compatible
 * endpoint, whichever is available and selected.
 *
 * <p>Queries are routed here by a leading {@code llm}, {@code ai}, {@code chat} or
 * {@code ask} token; the rest of the query is sent to the model and the reply is shown
 * as a single result (Enter copies it).
 *
 * <p>While an answer is being generated a lightweight "Asking …" placeholder is returned so the
 * overlay stays responsive. A new query supersedes the previous one and stops its process.
 * Results are cached per query and backend configuration.
 */
public final class FreeLLMProvider implements Provider {

    private static final int MAX_CACHE_ENTRIES = 40;

    /** Wait this long after the last keystroke before calling the model. */
    private static final long DEBOUNCE_MS = 400;

    private final Config config;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "lumen-ai-debounce");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    /** The debounced request waiting for the user to stop typing. */
    private volatile ScheduledFuture<?> pending;

    /** Full cache key -> results. LRU so memory stays bounded. */
    private final Map<String, List<Hit>> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<Hit>> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    private final Object lock = new Object();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private long generation;
    private String activeKey;
    private Process activeProcess;

    /** Invoked (on the worker thread) with the query when a new answer is ready. */
    private volatile Consumer<String> onAnswer;

    public FreeLLMProvider(Config config) {
        this.config = config;
    }

    /** The overlay wires this to refresh itself when an answer lands. */
    public void setOnAnswer(Consumer<String> onAnswer) {
        this.onAnswer = onAnswer;
    }

    @Override
    public String id() {
        return "freellm";
    }

    @Override
    public List<String> aliases() {
        return List.of("llm", "ai", "chat", "ask");
    }

    @Override
    public int minQueryLength() {
        return 3;
    }

    @Override
    public boolean explicitOnly() { return true; }

    @Override
    public void cancelPending() {
        synchronized (lock) {
            generation++;
            if (pending != null) pending.cancel(false);
        }
    }

    public void shutdown() {
        cancelPending();
        scheduler.shutdownNow();
        workers.shutdownNow();
        synchronized (lock) {
            if (activeProcess != null) activeProcess.destroyForcibly();
        }
    }

    @Override
    public int order() {
        return 900;
    }

    @Override
    public Set<ItemKind> aliasKinds(String alias) {
        return Set.of(ItemKind.CALC, ItemKind.WEB);
    }

    @Override
    public List<Hit> search(SearchQuery query) {
        if (!config.enableAISearch || query.isFilterOnly()) {
            return List.of();
        }
        String question = query.raw().trim();
        if (question.length() < minQueryLength()) {
            return List.of();
        }

        AiBackend backend = AiBackends.resolve(config, AiBackends.all(config));
        if (!backend.available()) {
            return List.of(notConfiguredHit());
        }

        String key = cacheKey(question, backend);
        List<Hit> cached = cache.get(key);
        if (cached != null) {
            return cached;
        }

        synchronized (lock) {
            if (Thread.currentThread().isInterrupted()) return List.of();
            if (!config.enableAISearch || key.equals(activeKey)) {
                return List.of(placeholder(backend));
            }
            ScheduledFuture<?> waiting = pending;
            if (waiting != null && !waiting.isDone()) {
                waiting.cancel(false);
            }
            long request = ++generation;
            pending = scheduler.schedule(() -> startFetch(question, backend, key, request), DEBOUNCE_MS, TimeUnit.MILLISECONDS);
        }

        // The answer arrives asynchronously; the overlay refreshes when it does.
        return List.of(placeholder(backend));
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    private void startFetch(String question, AiBackend backend, String key, long request) {
        workers.submit(() -> {
            synchronized (lock) {
                if (!config.enableAISearch || generation != request || key.equals(activeKey)) {
                    return;
                }
                // Supersede whatever was running: the user moved on.
                Process previous = activeProcess;
                activeProcess = null;
                if (previous != null) {
                    previous.destroyForcibly();
                }
                activeKey = key;
                inFlight.clear();
                inFlight.add(key);
            }

            List<Hit> hits;
            try {
                long timeoutMs = Math.max(5, config.aiTimeoutSeconds) * 1000L;
                String answer = backend.complete(question, timeoutMs, process -> {
                    boolean stale;
                    synchronized (lock) {
                        stale = !key.equals(activeKey);
                        if (!stale) {
                            activeProcess = process;
                        }
                    }
                    if (stale) {
                        process.destroyForcibly();
                    }
                });
                hits = List.of(answerHit(backend, truncate(answer)));
            } catch (Exception e) {
                synchronized (lock) {
                    if (!key.equals(activeKey)) {
                        return; // superseded by a newer query; don't cache or refresh
                    }
                }
                String message = e.getMessage() == null || e.getMessage().isBlank()
                        ? e.getClass().getSimpleName() : e.getMessage();
                System.err.println("[ai] request failed: " + message);
                hits = List.of(errorHit(backend, message));
            }

            synchronized (lock) {
                if (!key.equals(activeKey)) {
                    return; // superseded while finishing; the newer request owns the slot now
                }
                activeKey = null;
                activeProcess = null;
                inFlight.remove(key);
            }
            cache.put(key, hits);
            Consumer<String> listener = onAnswer;
            if (listener != null) {
                listener.accept(question);
            }
        });
    }

    private String cacheKey(String question, AiBackend backend) {
        return backend.id() + "|" + backend.location() + "|" + config.aiSearchBaseUrl + "|"
                + config.aiSearchModel + "|" + question;
    }

    private Hit placeholder(AiBackend backend) {
        IndexItem item = new IndexItem("Asking " + backend.shortName() + "…",
                backend.label(), "", ItemKind.AI);
        return new Hit(item, 1000);
    }

    private Hit notConfiguredHit() {
        IndexItem item = new IndexItem("AI isn't set up",
                "Install Codex or Claude Code, or set an endpoint in Settings → Search",
                "", ItemKind.AI);
        return new Hit(item, 1000);
    }

    private Hit errorHit(AiBackend backend, String message) {
        String title = "AI request failed";
        IndexItem item = new IndexItem(title, backend.label() + " · " + message, message, ItemKind.AI);
        return new Hit(item, 1000);
    }

    private Hit answerHit(AiBackend backend, String answer) {
        String firstLine = answer.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse(answer);
        String title = firstLine.length() > 120 ? firstLine.substring(0, 117) + "…" : firstLine;
        IndexItem item = new IndexItem(title, "AI answer · " + backend.label(), answer, ItemKind.AI);
        return new Hit(item, 1000);
    }

    private String truncate(String answer) {
        int max = Math.max(100, config.aiMaxOutputChars);
        if (answer.length() <= max) {
            return answer;
        }
        return answer.substring(0, max - 1).stripTrailing() + "…";
    }
}
