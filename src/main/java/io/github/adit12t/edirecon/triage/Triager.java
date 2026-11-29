package io.github.adit12t.edirecon.triage;

import io.github.adit12t.edirecon.Model.Report;

/** Turns a reconciliation report into a release triage. */
public interface Triager {

    Triage triage(Report report);
}
