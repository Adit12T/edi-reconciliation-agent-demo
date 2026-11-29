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

/**
 * OpenAI Chat Completions format: OpenAI, Azure OpenAI (v1 endpoint), LiteLLM, vLLM or local Ollama.
 * The API key is optional because local endpoints usually do not need one.
 */
public class OpenAiCompatibleClient implements LlmClient {

    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public OpenAiCompatibleClient(String baseUrl, String apiKey, String model) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.endpoint = URI.create(base + "/chat/completions");
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String complete(String system, String user) throws IOException {
        String body = "{\"model\":" + Json.quote(model) + ",\"temperature\":0,\"messages\":["
                + "{\"role\":\"system\",\"content\":" + Json.quote(system) + "},"
                + "{\"role\":\"user\",\"content\":" + Json.quote(user) + "}]}";
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint)
                .header("content-type", "application/json")
                .timeout(Duration.ofSeconds(120))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (apiKey != null && !apiKey.isBlank()) {
            request.header("authorization", "Bearer " + apiKey);
        }
        HttpResponse<String> response = AnthropicClient.send(http, request.build());
        if (response.statusCode() != 200) {
            throw new IOException("Model endpoint returned HTTP " + response.statusCode());
        }
        if (Json.parseObject(response.body()).get("choices") instanceof List<?> choices && !choices.isEmpty()
                && choices.get(0) instanceof Map<?, ?> choice
                && choice.get("message") instanceof Map<?, ?> message
                && message.get("content") instanceof String content) {
            return content;
        }
        throw new IOException("Model endpoint returned no message content");
    }

    @Override
    public String describe() {
        return "OpenAI-compatible " + model + " at " + endpoint.getHost();
    }
}
