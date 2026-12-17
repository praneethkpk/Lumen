package dev.lumen.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.lumen.config.Config;
import dev.lumen.util.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Consumer;

/** Answers via an OpenAI-compatible HTTP chat-completions endpoint. */
public final class HttpBackend implements AiBackend {

    private final Config config;
    private final ObjectMapper mapper = Json.mapper();
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    public HttpBackend(Config config) {
        this.config = config;
    }

    @Override
    public String id() {
        return "free";
    }

    @Override
    public String shortName() {
        return "Endpoint";
    }

    @Override
    public String label() {
        return "Free endpoint · " + model();
    }

    @Override
    public boolean available() {
        return config.aiSearchBaseUrl != null && !config.aiSearchBaseUrl.isBlank();
    }

    @Override
    public String location() {
        return config.aiSearchBaseUrl == null ? "" : config.aiSearchBaseUrl.trim();
    }

    private String model() {
        return config.aiSearchModel == null || config.aiSearchModel.isBlank()
                ? "openai" : config.aiSearchModel.trim();
    }

    @Override
    public String complete(String prompt, long timeoutMs, Consumer<Process> processTracker) throws Exception {
        String baseUrl = config.aiSearchBaseUrl == null ? "" : config.aiSearchBaseUrl.trim();
        if (baseUrl.isEmpty()) {
            throw new IllegalStateException("No AI endpoint configured");
        }
        String model = model();

        var body = mapper.createObjectNode();
        body.put("model", model);
        var messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", AiBackends.STYLE_INSTRUCTION);
        messages.addObject().put("role", "user").put("content", prompt);
        body.put("max_tokens", 300);
        body.put("temperature", 0.3);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl))
                .timeout(Duration.ofMillis(Math.max(1000, timeoutMs)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));

        String apiKey = config.freeLLMApiKey == null ? "" : config.freeLLMApiKey.trim();
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> response = client.send(builder.build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Endpoint returned HTTP " + response.statusCode());
        }
        String answer = extractAnswer(response.body());
        if (answer == null || answer.isBlank()) {
            throw new IllegalStateException("Endpoint returned an empty answer");
        }
        return answer.trim();
    }

    /** Reads choices[0].message.content from an OpenAI-compatible response. */
    private String extractAnswer(String body) {
        try {
            JsonNode root = mapper.readTree(body);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isTextual()) {
                return content.asText();
            }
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
