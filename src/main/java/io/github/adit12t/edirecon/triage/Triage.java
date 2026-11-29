package io.github.adit12t.edirecon.triage;

import io.github.adit12t.edirecon.Model.ClientResult;
import io.github.adit12t.edirecon.Model.Finding;
import io.github.adit12t.edirecon.Model.FindingType;
import io.github.adit12t.edirecon.Model.Report;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A release triage of a reconciliation report: a decision, a short summary, the root-cause themes that
 * group related findings, and one prioritised action per finding.
 *
 * <p>The findings themselves always come from code. Triage only orders and explains them, and
 * {@link TriagePolicy} decides the minimum decision and priorities, so no triager can wave a problem through.
 */
public record Triage(Decision decision, String summary, List<Theme> themes, List<Item> items,
                     String triager, String note) {

    public enum Decision { PASS, REVIEW, BLOCK }

    public enum Priority { P1, P2, P3 }

    public record Theme(String title, List<String> findingIds, String explanation) {}

    public record Item(String findingId, Priority priority, String action) {}

    /** Findings numbered F1, F2, ... in report order, so a triager can refer to them without copying them. */
    public static Map<String, Finding> numbered(Report report) {
        Map<String, Finding> byId = new LinkedHashMap<>();
        int n = 1;
        for (ClientResult result : report.results()) {
            for (Finding finding : result.findings()) {
                byId.put("F" + n++, finding);
            }
        }
        return byId;
    }

    /** The finding types present, for summaries and tests. */
    public static List<FindingType> types(Map<String, Finding> findings) {
        List<FindingType> types = new ArrayList<>();
        findings.values().forEach(f -> {
            if (!types.contains(f.type())) {
                types.add(f.type());
            }
        });
        return types;
    }

    public Triage withTriager(String name, String newNote) {
        return new Triage(decision, summary, themes, items, name, newNote);
    }
}
