package dev.lumen.providers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.lumen.config.Config;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;
import dev.lumen.util.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * AI answers via any OpenAI-compatible chat-completions endpoint.
 *
 * <p>Queries are routed here by a leading {@code llm}, {@code ai}, {@code chat} or
 * {@code ask} token; the rest of the query is sent to the model and the reply is shown
 * as a single result (Enter copies it).
 *
 * <p>The endpoint and model are configurable ({@code aiSearchBaseUrl} / {@code aiSearchModel})
 * with a keyless public default so the feature works out of the box. The HTTP call runs on a
 * daemon worker thread: a keystroke only kicks off the request, and when the answer arrives the
 * overlay is asked to refresh. Results are cached per query, and identical in-flight requests
 * are coalesced.
 */
public final class FreeLLMProvider implements Provider {

    private static final String SYSTEM_PROMPT =
            "You are Lumen, a concise desktop search assistant. "
            + "Answer the user's question directly in plain text, in at most three short sentences. "
            + "Do not use markdown headings or code fences.";

    private static final int MAX_CACHE_ENTRIES = 40;

    /** Wait this long after the last keystroke before calling the model. */
    private static final long DEBOUNCE_MS = 400;

    private final Config config;
    private final ObjectMapper mapper = Json.mapper();
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "lumen-ai");
        thread.setDaemon(true);
        return thread;
    });

    /** The debounced request waiting for the user to stop typing. */
    private volatile ScheduledFuture<?> pending;

    /** Query -> results. LRU so memory stays bounded. */
    private final Map<String, List<Hit>> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<Hit>> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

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

        List<Hit> cached = cache.get(question);
        if (cached != null) {
            return cached;
        }
        if (inFlight.contains(question)) {
            return List.of();
        }

        // Coalesce keystrokes: only the query the user settles on is sent to the model.
        ScheduledFuture<?> waiting = pending;
        if (waiting != null && !waiting.isDone()) {
            waiting.cancel(false);
        }
        pending = scheduler.schedule(() -> {
            if (inFlight.add(question)) {
                fetchAndCache(question);
            }
        }, DEBOUNCE_MS, TimeUnit.MILLISECONDS);

        // The answer arrives asynchronously; the overlay refreshes when it does.
        return List.of();
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    private void fetchAndCache(String question) {
        List<Hit> hits = List.of();
        try {
            hits = fetch(question);
        } catch (Exception e) {
            System.err.println("[ai] request failed: " + e.getMessage());
        } finally {
            cache.put(question, hits);
            inFlight.remove(question);
        }

        Consumer<String> listener = onAnswer;
        if (listener != null) {
            listener.accept(question);
        }
    }

    private List<Hit> fetch(String question) throws Exception {
        String baseUrl = config.aiSearchBaseUrl == null ? "" : config.aiSearchBaseUrl.trim();
        if (baseUrl.isEmpty()) {
            return List.of();
        }
        String model = config.aiSearchModel == null || config.aiSearchModel.isBlank()
                ? "openai" : config.aiSearchModel.trim();

        ObjectNode body = mapper.createObjectNode();
        body.put("model", model);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", SYSTEM_PROMPT);
        messages.addObject().put("role", "user").put("content", question);
        body.put("max_tokens", 300);
        body.put("temperature", 0.3);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));

        String apiKey = config.freeLLMApiKey == null ? "" : config.freeLLMApiKey.trim();
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> response = client.send(builder.build(),
                HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            System.err.println("[ai] endpoint returned " + response.statusCode()
                    + " for " + baseUrl);
            return List.of();
        }

        String answer = extractAnswer(response.body());
        if (answer == null || answer.isBlank()) {
            return List.of();
        }
        return List.of(toHit(answer.trim(), model));
    }

    private Hit toHit(String answer, String model) {
        String firstLine = answer.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse(answer);
        String title = firstLine.length() > 120 ? firstLine.substring(0, 117) + "…" : firstLine;
        IndexItem item = new IndexItem(title, "AI answer · " + model, answer, ItemKind.AI);
        // Routed queries only reach this provider, so a single high-scoring hit is enough.
        return new Hit(item, 1000);
    }

    /** Reads choices[0].message.content from an OpenAI-compatible response. */
    private String extractAnswer(String body) {
        try {
            JsonNode root = mapper.readTree(body);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isTextual()) {
                return content.asText();
            }
            // Some servers return content as an array of parts.
            if (content.isArray()) {
                StringBuilder text = new StringBuilder();
                for (JsonNode part : content) {
                    if (part.path("text").isTextual()) {
                        text.append(part.path("text").asText());
                    }
                }
                return text.toString();
            }
        } catch (Exception e) {
            System.err.println("[ai] could not parse response: " + e.getMessage());
        }
        return null;
    }
}
