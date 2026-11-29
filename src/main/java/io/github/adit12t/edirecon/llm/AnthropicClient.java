package io.github.adit12t.edirecon.llm;

import io.github.adit12t.edirecon.Json;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Anthropic Messages API, with the JDK HTTP client only. */
public class AnthropicClient implements LlmClient {

    private static final URI ENDPOINT = URI.create("https://api.anthropic.com/v1/messages");

    private final String apiKey;
    private final String model;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public AnthropicClient(String apiKey, String model) {
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String complete(String system, String user) throws IOException {
        String body = "{\"model\":" + Json.quote(model) + ",\"max_tokens\":2000,\"system\":" + Json.quote(system)
                + ",\"messages\":[{\"role\":\"user\",\"content\":" + Json.quote(user) + "}]}";
        HttpRequest request = HttpRequest.newBuilder(ENDPOINT)
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .timeout(Duration.ofSeconds(90))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = send(http, request);
        if (response.statusCode() != 200) {
            throw new IOException("Anthropic API returned HTTP " + response.statusCode());
        }
        StringBuilder text = new StringBuilder();
        if (Json.parseObject(response.body()).get("content") instanceof List<?> blocks) {
            for (Object block : blocks) {
                if (block instanceof Map<?, ?> map && "text".equals(map.get("type"))) {
                    text.append(map.get("text"));
                }
            }
        }
        return text.toString();
    }

    @Override
    public String describe() {
        return "Anthropic " + model;
    }

    static HttpResponse<String> send(HttpClient http, HttpRequest request) throws IOException {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }
}
