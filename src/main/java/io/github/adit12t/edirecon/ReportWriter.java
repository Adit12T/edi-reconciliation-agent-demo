package io.github.adit12t.edirecon;

import io.github.adit12t.edirecon.Model.ClientResult;
import io.github.adit12t.edirecon.Model.Finding;
import io.github.adit12t.edirecon.Model.Report;
import io.github.adit12t.edirecon.Model.SkippedClient;
import io.github.adit12t.edirecon.triage.Triage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes the reconciliation report as Markdown. */
public class ReportWriter {

    public void write(Report report, Path outDir) throws IOException {
        write(report, null, outDir);
    }

    public void write(Report report, Triage triage, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        StringBuilder md = new StringBuilder("# EDI reconciliation report\n\n");
        md.append("- **Reference environment:** ").append(report.referenceName()).append('\n');
        md.append("- **Candidate environment:** ").append(report.candidateName()).append('\n');
        md.append("- **Line of business:** ").append(report.lineOfBusiness()).append('\n');
        md.append("- **Clients compared:** ").append(report.results().size()).append('\n');
        md.append("- **Differences found:** ").append(report.findingCount()).append("\n\n");

        md.append("| Client | Members in ").append(report.referenceName()).append(" | Members in ")
                .append(report.candidateName()).append(" | Result |\n|---|---|---|---|\n");
        for (ClientResult result : report.results()) {
            md.append("| ").append(result.client().id()).append(" | ").append(result.referenceCount()).append(" | ")
                    .append(result.candidateCount()).append(" | ")
                    .append(result.clean() ? "match" : result.findings().size() + " difference(s)").append(" |\n");
        }
        if (triage != null) {
            appendTriage(md, triage);
        }

        int number = 1;
        for (ClientResult result : report.results()) {
            if (result.clean()) {
                continue;
            }
            md.append("\n## ").append(result.client().id()).append(": ").append(result.client().name()).append("\n\n");
            md.append("| Id | Type | Member | Detail | Likely cause |\n|---|---|---|---|---|\n");
            for (Finding finding : result.findings()) {
                md.append("| F").append(number++).append(" | ").append(finding.type()).append(" | ").append(finding.memberId()).append(" | ")
                        .append(cell(finding.detail())).append(" | ").append(cell(finding.likelyCause())).append(" |\n");
            }
        }

        if (!report.skipped().isEmpty()) {
            md.append("\n## Skipped clients\n\n");
            for (SkippedClient skipped : report.skipped()) {
                md.append("- ").append(skipped.clientId()).append(": ").append(skipped.reason()).append('\n');
            }
        }
        md.append("\n_Likely causes are rule-based hints for a developer to confirm._\n");
        Files.writeString(outDir.resolve("report.md"), md.toString());
    }

    private static void appendTriage(StringBuilder md, Triage triage) {
        md.append("\n## Release triage: ").append(triage.decision()).append("\n\n")
                .append(triage.summary()).append("\n\n");
        for (Triage.Theme theme : triage.themes()) {
            md.append("- **").append(theme.title()).append("** (").append(String.join(", ", theme.findingIds()))
                    .append("): ").append(theme.explanation()).append('\n');
        }
        if (!triage.items().isEmpty()) {
            md.append("\n| Finding | Priority | Next step |\n|---|---|---|\n");
            for (Triage.Item item : triage.items()) {
                md.append("| ").append(item.findingId()).append(" | ").append(item.priority()).append(" | ")
                        .append(cell(item.action())).append(" |\n");
            }
        }
        md.append("\n_Triage by ").append(triage.triager())
                .append(triage.note() == null ? "" : "; " + triage.note())
                .append(". Decisions and priorities are checked against the triage policy in code._\n");
    }

    private static String cell(String text) {
        return text.replace("|", "\\|");
    }
}
