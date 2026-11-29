package io.github.adit12t.edirecon.triage;

import io.github.adit12t.edirecon.Model.Finding;
import io.github.adit12t.edirecon.Model.FindingType;
import io.github.adit12t.edirecon.triage.Triage.Decision;
import io.github.adit12t.edirecon.triage.Triage.Item;
import io.github.adit12t.edirecon.triage.Triage.Priority;
import io.github.adit12t.edirecon.triage.Triage.Theme;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rules every triage must follow, checked in code. A triager may be stricter than the policy, never looser.
 *
 * <ul>
 *   <li>Lost or doubled records (NO_FILES, MISSING, DUPLICATE) block a release and are P1.</li>
 *   <li>CHANGED and EXTRA records need review and are at least P2.</li>
 *   <li>Every finding gets exactly one action; no finding id may be invented.</li>
 *   <li>The summary and themes may only name members and clients that appear in the findings
 *       (a simple groundedness check against hallucinated ids).</li>
 * </ul>
 */
public final class TriagePolicy {

    private static final Pattern MEMBER_ID = Pattern.compile("\\bM\\d{3,}\\b");
    private static final Pattern FINDING_ID = Pattern.compile("\\bF\\d+\\b");

    private TriagePolicy() {}

    public static Priority minimumPriority(FindingType type) {
        return switch (type) {
            case NO_FILES, MISSING, DUPLICATE -> Priority.P1;
            case CHANGED, EXTRA -> Priority.P2;
        };
    }

    public static Decision minimumDecision(Collection<Finding> findings) {
        Decision decision = Decision.PASS;
        for (Finding finding : findings) {
            Decision needed = minimumPriority(finding.type()) == Priority.P1 ? Decision.BLOCK : Decision.REVIEW;
            if (needed.compareTo(decision) > 0) {
                decision = needed;
            }
        }
        return decision;
    }

    /** All rule violations; an empty list means the triage is acceptable. */
    public static List<String> violations(Triage triage, Map<String, Finding> findings) {
        List<String> errors = new ArrayList<>();
        if (triage.decision() == null) {
            errors.add("decision is missing (use PASS, REVIEW or BLOCK)");
        } else if (triage.decision().compareTo(minimumDecision(findings.values())) < 0) {
            errors.add("decision " + triage.decision() + " is below the policy minimum "
                    + minimumDecision(findings.values()));
        }
        if (triage.summary() == null || triage.summary().isBlank()) {
            errors.add("summary is empty");
        }

        Set<String> seen = new HashSet<>();
        for (Item item : triage.items()) {
            Finding finding = findings.get(item.findingId());
            if (finding == null) {
                errors.add("item refers to unknown finding " + item.findingId());
                continue;
            }
            if (!seen.add(item.findingId())) {
                errors.add("finding " + item.findingId() + " has more than one item");
            }
            if (item.priority() == null) {
                errors.add("finding " + item.findingId() + " has no valid priority");
            } else if (item.priority().compareTo(minimumPriority(finding.type())) > 0) {
                errors.add("finding " + item.findingId() + " (" + finding.type() + ") is " + item.priority()
                        + " but must be " + minimumPriority(finding.type()) + " or higher");
            }
            if (item.action() == null || item.action().isBlank()) {
                errors.add("finding " + item.findingId() + " has no action");
            }
        }
        for (String id : findings.keySet()) {
            if (!seen.contains(id)) {
                errors.add("finding " + id + " has no item");
            }
        }

        StringBuilder prose = new StringBuilder(triage.summary() == null ? "" : triage.summary());
        for (Theme theme : triage.themes()) {
            prose.append(' ').append(theme.title()).append(' ').append(theme.explanation());
            for (String id : theme.findingIds()) {
                if (!findings.containsKey(id)) {
                    errors.add("theme '" + theme.title() + "' refers to unknown finding " + id);
                }
            }
        }
        Set<String> knownMembers = new HashSet<>();
        findings.values().forEach(f -> knownMembers.add(f.memberId()));
        Matcher member = MEMBER_ID.matcher(prose);
        while (member.find()) {
            if (!knownMembers.contains(member.group())) {
                errors.add("text names member " + member.group() + ", which is not in any finding");
            }
        }
        Matcher findingRef = FINDING_ID.matcher(prose);
        while (findingRef.find()) {
            if (!findings.containsKey(findingRef.group())) {
                errors.add("text refers to unknown finding " + findingRef.group());
            }
        }
        return errors;
    }
}
