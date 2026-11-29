# EDI reconciliation report

- **Reference environment:** env-a
- **Candidate environment:** env-b
- **Line of business:** medical
- **Clients compared:** 3
- **Differences found:** 6

| Client | Members in env-a | Members in env-b | Result |
|---|---|---|---|
| ALPHA | 5 | 6 | 5 difference(s) |
| BRAVO | 3 | 0 | 1 difference(s) |
| DELTA | 2 | 2 | match |

## Release triage: BLOCK

6 difference(s); records are missing or doubled in env-b, so the release is blocked until they are explained.

- **Duplicate records** (F1): A file processed twice, or an update appended instead of replacing.
- **Changed segments** (F2, F4): A mapping rule differs between the environments.
- **Records missing** (F3): Records were filtered out or rejected during the load.
- **Records only in the candidate** (F5): Stale records or a load that has not run in the reference.
- **No files delivered** (F6): The export or transfer did not run for these clients.

| Finding | Priority | Next step |
|---|---|---|
| F1 | P1 | Check for a double-processed file and de-duplicate. |
| F2 | P2 | Compare the mapping rule for the differing segment in both environments. |
| F3 | P1 | Check the load log and eligibility rules for this member. |
| F4 | P2 | Compare the mapping rule for the differing segment in both environments. |
| F5 | P2 | Confirm whether the record should be purged or loaded in the reference. |
| F6 | P1 | Check the export job and file transfer for this client, then re-run. |

_Triage by rule-based (offline). Decisions and priorities are checked against the triage policy in code._

## ALPHA: Alpha Manufacturing (sample)

| Id | Type | Member | Detail | Likely cause |
|---|---|---|---|---|
| F1 | DUPLICATE | M1003 | appears 2 times in env-b (identical copies) | The same record was written twice. Likely a file processed twice or a re-run without de-duplication. |
| F2 | CHANGED | M1002 | DTP: env-a `DTP*356*D8*20260101` vs env-b `DTP*356*D8*20260102` | Only dates differ. Check date mapping, time zone and cut-off rules between the environments. |
| F3 | MISSING | M1004 | in env-a (ALPHA-medical-20260105.edi) but not in env-b | The record was filtered out or rejected in env-b. Check eligibility and mapping rules, and the load log for validation errors. |
| F4 | CHANGED | M1005 | HD: env-a `HD*030**HLT*PLAN-A` vs env-b `HD*030**HLT*PLAN-B` | Segment HD differs. Check the mapping rule that populates it in each environment. |
| F5 | EXTRA | M1099 | in env-b (ALPHA-medical-20260105.edi) but not in env-a | The record exists only in env-b. Likely a stale record that was not purged, or a load that has not run in env-a. |

## BRAVO: Bravo Logistics (sample)

| Id | Type | Member | Detail | Likely cause |
|---|---|---|---|---|
| F6 | NO_FILES | (all) | env-b has no files; 3 member(s) in env-a could not be compared | No files were produced or delivered in env-b. Check that the export job ran and the file transfer completed. |

## Skipped clients

- CHARLIE: enabled only in env-a
- ECHO: 'medical' is not configured in both environments

_Likely causes are rule-based hints for a developer to confirm._
