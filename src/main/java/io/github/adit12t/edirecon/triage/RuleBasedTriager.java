package io.github.adit12t.edirecon.triage;

import io.github.adit12t.edirecon.Model.Finding;
import io.github.adit12t.edirecon.Model.FindingType;
import io.github.adit12t.edirecon.Model.Report;
import io.github.adit12t.edirecon.triage.Triage.Decision;
import io.github.adit12t.edirecon.triage.Triage.Item;
import io.github.adit12t.edirecon.triage.Triage.Theme;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Offline triage: the policy minimums, one theme per finding type, and a fixed action per type. */
public class RuleBasedTriager implements Triager {

    @Override
    public Triage triage(Report report) {
        Map<String, Finding> findings = Triage.numbered(report);
        Decision decision = TriagePolicy.minimumDecision(findings.values());

        Map<FindingType, List<String>> byType = new LinkedHashMap<>();
        List<Item> items = new ArrayList<>();
        findings.forEach((id, finding) -> {
            byType.computeIfAbsent(finding.type(), t -> new ArrayList<>()).add(id);
            items.add(new Item(id, TriagePolicy.minimumPriority(finding.type()), action(finding.type())));
        });

        List<Theme> themes = new ArrayList<>();
        byType.forEach((type, ids) -> themes.add(new Theme(title(type), ids, explanation(type))));

        String summary = switch (decision) {
            case PASS -> "No differences: " + report.candidateName() + " matches " + report.referenceName() + ".";
            case REVIEW -> findings.size() + " difference(s) need review before release; no records were lost or doubled.";
            case BLOCK -> findings.size() + " difference(s); records are missing or doubled in "
                    + report.candidateName() + ", so the release is blocked until they are explained.";
        };
        return new Triage(decision, summary, themes, items, "rule-based (offline)", null);
    }

    private static String title(FindingType type) {
        return switch (type) {
            case NO_FILES -> "No files delivered";
            case MISSING -> "Records missing";
            case EXTRA -> "Records only in the candidate";
            case DUPLICATE -> "Duplicate records";
            case CHANGED -> "Changed segments";
        };
    }

    private static String explanation(FindingType type) {
        return switch (type) {
            case NO_FILES -> "The export or transfer did not run for these clients.";
            case MISSING -> "Records were filtered out or rejected during the load.";
            case EXTRA -> "Stale records or a load that has not run in the reference.";
            case DUPLICATE -> "A file processed twice, or an update appended instead of replacing.";
            case CHANGED -> "A mapping rule differs between the environments.";
        };
    }

    private static String action(FindingType type) {
        return switch (type) {
            case NO_FILES -> "Check the export job and file transfer for this client, then re-run.";
            case MISSING -> "Check the load log and eligibility rules for this member.";
            case EXTRA -> "Confirm whether the record should be purged or loaded in the reference.";
            case DUPLICATE -> "Check for a double-processed file and de-duplicate.";
            case CHANGED -> "Compare the mapping rule for the differing segment in both environments.";
        };
    }
}
