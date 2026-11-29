package io.github.adit12t.edirecon.llm;

import java.io.IOException;

/** One chat completion. Implementations: {@link AnthropicClient}, {@link OpenAiCompatibleClient}. */
public interface LlmClient {

    /** Returns the model's text reply. */
    String complete(String system, String user) throws IOException;

    /** Provider and model, for the report. */
    String describe();

    /**
     * Picks a client from the environment, or returns null for offline mode.
     *
     * <ul>
     *   <li>{@code LLM_PROVIDER=anthropic} (or just {@code ANTHROPIC_API_KEY} set): Claude.</li>
     *   <li>{@code LLM_PROVIDER=openai}: any OpenAI-compatible endpoint: OpenAI, Azure OpenAI, a
     *       LiteLLM gateway, or local Ollama ({@code OPENAI_BASE_URL=http://localhost:11434/v1}).</li>
     * </ul>
     * {@code LLM_MODEL} chooses the model.
     */
    static LlmClient fromEnvironment(java.util.Map<String, String> env) {
        String provider = env.getOrDefault("LLM_PROVIDER", "").trim().toLowerCase();
        String model = env.get("LLM_MODEL");
        if (provider.isEmpty()) {
            if (notBlank(env.get("ANTHROPIC_API_KEY"))) {
                provider = "anthropic";
            } else if (notBlank(env.get("OPENAI_BASE_URL")) || notBlank(env.get("OPENAI_API_KEY"))) {
                provider = "openai";
            } else {
                return null;
            }
        }
        return switch (provider) {
            case "anthropic" -> {
                if (!notBlank(env.get("ANTHROPIC_API_KEY"))) {
                    throw new IllegalArgumentException("LLM_PROVIDER=anthropic needs ANTHROPIC_API_KEY");
                }
                yield new AnthropicClient(env.get("ANTHROPIC_API_KEY"), notBlank(model) ? model : "claude-sonnet-5-5");
            }
            case "openai" -> new OpenAiCompatibleClient(
                    env.getOrDefault("OPENAI_BASE_URL", "https://api.openai.com/v1"),
                    env.get("OPENAI_API_KEY"),
                    notBlank(model) ? model : "gpt-5-mini");
            default -> throw new IllegalArgumentException("Unknown LLM_PROVIDER: " + provider
                    + " (use anthropic or openai)");
        };
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
