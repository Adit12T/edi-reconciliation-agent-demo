package io.github.adit12t.edirecon;

import com.sun.net.httpserver.HttpServer;
import io.github.adit12t.edirecon.Model.Report;
import io.github.adit12t.edirecon.llm.LlmClient;
import io.github.adit12t.edirecon.llm.OpenAiCompatibleClient;
import io.github.adit12t.edirecon.triage.LlmTriager;
import io.github.adit12t.edirecon.triage.RuleBasedTriager;
import io.github.adit12t.edirecon.triage.Triage;
import io.github.adit12t.edirecon.triage.TriagePolicy;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TriageTest {

    /** Sample data, 'medical': F1 DUPLICATE, F2 CHANGED, F3 MISSING, F4 CHANGED, F5 EXTRA, F6 NO_FILES. */
    private static Report sample() throws IOException {
        return new Reconciler().reconcile(Path.of("sample-data/env-a"), Path.of("sample-data/env-b"), "medical");
    }

    private static final String VALID = """
            ```json
            {"decision": "BLOCK", "summary": "Records lost and doubled for ALPHA; BRAVO had no files.",
             "themes": [{"title": "Load problems", "findingIds": ["F1", "F3", "F6"], "explanation": "M1003 doubled, M1004 lost."},
                        {"title": "Mapping drift", "findingIds": ["F2", "F4", "F5"], "explanation": "Rules differ."}],
             "items": [{"findingId": "F1", "priority": "P1", "action": "De-duplicate."},
                       {"findingId": "F2", "priority": "P2", "action": "Check date rule."},
                       {"findingId": "F3", "priority": "P1", "action": "Check load log."},
                       {"findingId": "F4", "priority": "P2", "action": "Check plan mapping."},
                       {"findingId": "F5", "priority": "P1", "action": "Purge or load."},
                       {"findingId": "F6", "priority": "P1", "action": "Re-run export."}]}
            ```""";

    /** A fake model that returns the given replies in order and records the prompts it saw. */
    private static final class ScriptedModel implements LlmClient {
        final Deque<String> replies;
        final List<String> prompts = new ArrayList<>();

        ScriptedModel(String... replies) {
            this.replies = new ArrayDeque<>(List.of(replies));
        }

        @Override
        public String complete(String system, String user) {
            prompts.add(user);
            return replies.isEmpty() ? "" : replies.pop();
        }

        @Override
        public String describe() {
            return "scripted";
        }
    }

    @Test
    void offlineTriageMeetsThePolicy() throws IOException {
        Report report = sample();
        Triage triage = new RuleBasedTriager().triage(report);
        assertEquals(Triage.Decision.BLOCK, triage.decision());
        assertEquals(List.of(), TriagePolicy.violations(triage, Triage.numbered(report)));
    }

    @Test
    void acceptsAValidModelReplyEvenInsideACodeFence() throws IOException {
        ScriptedModel model = new ScriptedModel(VALID);
        Triage triage = new LlmTriager(model, new RuleBasedTriager()).triage(sample());
        assertEquals("scripted", triage.triager());
        assertNull(triage.note());
        assertEquals(1, model.prompts.size());
        assertTrue(model.prompts.get(0).contains("\"id\":\"F6\""));
    }

    @Test
    void sendsViolationsBackOnceAndAcceptsTheCorrection() throws IOException {
        String downgraded = VALID.replace("\"decision\": \"BLOCK\"", "\"decision\": \"PASS\"");
        ScriptedModel model = new ScriptedModel(downgraded, VALID);
        Triage triage = new LlmTriager(model, new RuleBasedTriager()).triage(sample());
        assertEquals(Triage.Decision.BLOCK, triage.decision());
        assertEquals("accepted after one correction", triage.note());
        assertTrue(model.prompts.get(1).contains("decision PASS is below the policy minimum BLOCK"));
    }

    @Test
    void rejectsInventedMembersAndMissingItemsThenFallsBack() throws IOException {
        String hallucinated = VALID.replace("M1004 lost", "M7777 lost")
                .replaceAll(",\\s*\\{\"findingId\": \"F6\"[^}]*}", "");
        Triage triage = new LlmTriager(new ScriptedModel(hallucinated, hallucinated), new RuleBasedTriager()).triage(sample());
        assertEquals("rule-based (offline)", triage.triager());
        assertTrue(triage.note().contains("member M7777, which is not in any finding"), triage.note());
        assertTrue(triage.note().contains("finding F6 has no item"), triage.note());
    }

    @Test
    void fallsBackWhenTheReplyIsNotJson() throws IOException {
        Triage triage = new LlmTriager(new ScriptedModel("Sorry, I can't help.", "still no"), new RuleBasedTriager())
                .triage(sample());
        assertEquals(Triage.Decision.BLOCK, triage.decision());
        assertTrue(triage.note().contains("no JSON object"), triage.note());
    }

    @Test
    void picksTheProviderFromTheEnvironment() {
        assertNull(LlmClient.fromEnvironment(Map.of()));
        assertTrue(LlmClient.fromEnvironment(Map.of("ANTHROPIC_API_KEY", "k")).describe().startsWith("Anthropic"));
        assertTrue(LlmClient.fromEnvironment(Map.of("OPENAI_BASE_URL", "http://localhost:11434/v1", "LLM_MODEL", "qwen3"))
                .describe().equals("OpenAI-compatible qwen3 at localhost"));
    }

    @Test
    void openAiCompatibleClientSpeaksChatCompletions() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String[] seen = new String[2];
        server.createContext("/v1/chat/completions", exchange -> {
            seen[0] = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            seen[1] = exchange.getRequestHeaders().getFirst("authorization");
            byte[] body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"hello\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
            assertEquals("hello", new OpenAiCompatibleClient(base, "secret", "m").complete("sys", "hi"));
            assertTrue(seen[0].contains("\"role\":\"system\"") && seen[0].contains("\"model\":\"m\""), seen[0]);
            assertEquals("Bearer secret", seen[1]);
        } finally {
            server.stop(0);
        }
    }
}
