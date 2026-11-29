package io.github.adit12t.edirecon.triage;

import io.github.adit12t.edirecon.Json;
import io.github.adit12t.edirecon.Model.Finding;
import io.github.adit12t.edirecon.Model.Report;
import io.github.adit12t.edirecon.llm.LlmClient;
import io.github.adit12t.edirecon.triage.Triage.Decision;
import io.github.adit12t.edirecon.triage.Triage.Item;
import io.github.adit12t.edirecon.triage.Triage.Priority;
import io.github.adit12t.edirecon.triage.Triage.Theme;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Asks a model to triage the findings as JSON, then checks the reply against {@link TriagePolicy}.
 *
 * <p>An invalid reply is sent back once with the list of violations; if the second reply is still invalid
 * (or the call fails), the offline triage is used and the report says why. The model never sees the raw
 * files and never produces a finding: it can only group, order and explain the findings code produced.
 */
public class LlmTriager implements Triager {

    static final String SYSTEM = """
            You triage EDI reconciliation findings before a release. The findings are produced by code and are correct.
            Reply with one JSON object and nothing else:
            {"decision": "PASS|REVIEW|BLOCK",
             "summary": "two sentences for the release manager",
             "themes": [{"title": "...", "findingIds": ["F1"], "explanation": "likely shared root cause"}],
             "items": [{"findingId": "F1", "priority": "P1|P2|P3", "action": "one concrete next step"}]}
            Rules: one item for every finding id, no other ids. MISSING, NO_FILES and DUPLICATE are P1 and force BLOCK.
            CHANGED and EXTRA are at least P2 and at least REVIEW. Group findings that probably share a cause.
            Only mention member ids, client ids and finding ids that appear in the input.""";

    private final LlmClient client;
    private final Triager fallback;

    public LlmTriager(LlmClient client, Triager fallback) {
        this.client = client;
        this.fallback = fallback;
    }

    @Override
    public Triage triage(Report report) {
        Map<String, Finding> findings = Triage.numbered(report);
        if (findings.isEmpty()) {
            return fallback.triage(report);
        }
        String prompt = prompt(report, findings);
        List<String> lastErrors = List.of();
        for (int attempt = 1; attempt <= 2; attempt++) {
            String request = attempt == 1 ? prompt : prompt
                    + "\n\nYour previous reply broke these rules; fix all of them:\n- " + String.join("\n- ", lastErrors);
            try {
                Triage triage = parse(client.complete(SYSTEM, request));
                lastErrors = TriagePolicy.violations(triage, findings);
                if (lastErrors.isEmpty()) {
                    return triage.withTriager(client.describe(),
                            attempt == 1 ? null : "accepted after one correction");
                }
            } catch (IOException | RuntimeException e) {
                lastErrors = List.of("reply could not be used: " + e.getMessage());
            }
        }
        return fallback.triage(report).withTriager("rule-based (offline)",
                "model reply rejected (" + String.join("; ", lastErrors) + "); offline triage used");
    }

    static String prompt(Report report, Map<String, Finding> findings) {
        StringBuilder json = new StringBuilder("{\"reference\":").append(Json.quote(report.referenceName()))
                .append(",\"candidate\":").append(Json.quote(report.candidateName()))
                .append(",\"lineOfBusiness\":").append(Json.quote(report.lineOfBusiness()))
                .append(",\"findings\":[");
        boolean first = true;
        for (Map.Entry<String, Finding> entry : findings.entrySet()) {
            Finding f = entry.getValue();
            json.append(first ? "" : ",").append("{\"id\":").append(Json.quote(entry.getKey()))
                    .append(",\"type\":").append(Json.quote(f.type().name()))
                    .append(",\"client\":").append(Json.quote(f.clientId()))
                    .append(",\"member\":").append(Json.quote(f.memberId()))
                    .append(",\"detail\":").append(Json.quote(f.detail()))
                    .append(",\"ruleHint\":").append(Json.quote(f.likelyCause())).append('}');
            first = false;
        }
        return json.append("]}").toString();
    }

    /** Parses the model's JSON; tolerates a Markdown code fence or text around the object. */
    static Triage parse(String reply) {
        int start = reply.indexOf('{');
        int end = reply.lastIndexOf('}');
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("no JSON object in the reply");
        }
        Map<String, Object> root = Json.parseObject(reply.substring(start, end + 1));
        List<Theme> themes = new ArrayList<>();
        for (Map<?, ?> t : maps(root.get("themes"))) {
            themes.add(new Theme(text(t.get("title")), strings(t.get("findingIds")), text(t.get("explanation"))));
        }
        List<Item> items = new ArrayList<>();
        for (Map<?, ?> i : maps(root.get("items"))) {
            items.add(new Item(text(i.get("findingId")), enumOf(Priority.class, i.get("priority")), text(i.get("action"))));
        }
        return new Triage(enumOf(Decision.class, root.get("decision")), text(root.get("summary")), themes, items,
                null, null);
    }

    private static List<Map<?, ?>> maps(Object value) {
        List<Map<?, ?>> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            list.forEach(v -> {
                if (v instanceof Map<?, ?> m) {
                    out.add(m);
                }
            });
        }
        return out;
    }

    private static List<String> strings(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            list.forEach(v -> out.add(String.valueOf(v)));
        }
        return out;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, Object value) {
        try {
            return value == null ? null : Enum.valueOf(type, String.valueOf(value).trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
