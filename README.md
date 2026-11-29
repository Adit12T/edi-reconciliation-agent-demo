# EDI reconciliation agent (demo)

[![CI](https://github.com/Adit12T/edi-reconciliation-agent-demo/actions/workflows/ci.yml/badge.svg)](https://github.com/Adit12T/edi-reconciliation-agent-demo/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

Compares a client's EDI files between two environments and reports what is missing, duplicated,
extra or changed, with a likely cause for each difference, then writes a **release triage**
(BLOCK / REVIEW / PASS, root-cause themes, one prioritised action per finding). Triage is rule-based by default
or written by a model (`--llm`: Claude, or any OpenAI-compatible endpoint such as Azure OpenAI or local Ollama).
The model's reply is checked against a policy in code, so it cannot drop, invent or downgrade a finding.

## Results

Measured by [ai-eval](https://github.com/Adit12T/ai-eval) (`suites/edi-agent.yaml`, deterministic checks, no model):

| Metric | Result |
|---|---|
| Eval suite (10 cases: sample data, generated mutations, metamorphic invariants) | **10 / 10 pass** (95% Wilson CI 72–100%) |
| Precision / recall on generated, labelled differences (MISSING, EXTRA, DUPLICATE, CHANGED) | **1.00 / 1.00** |
| Invariants: identical environments → 0 findings; member order ignored; swapping environments swaps MISSING and EXTRA; deterministic output | all hold |
| Triage guardrails (unit tests with a scripted model): downgraded decision, invented member id, missing item, non-JSON reply | all rejected; one correction round, then offline fallback |

Model-written triage quality has not been scored on a labelled set yet; the guardrails above are what is tested.

> **About this repository.** This is a clean-room demo of a pattern I built and use professionally.
> It was written from scratch for this repository and contains no employer code, data, mappings or rules.
> All clients, members and files are synthetic, and the file format is a simplified X12-style layout,
> not a compliant 834 implementation.

## The problem

Before a release, someone has to confirm that a new environment produces the same EDI output as the current one.
Doing that by hand means opening files side by side, client by client. It is slow, and a single missing
or duplicated record is easy to overlook.

## What it does

```
client lists ─▶ clients enabled in both ─▶ load EDI files per line of business ─▶ compare member by member ─▶ report + likely causes
```

1. **Match clients.** Reads each environment's client list and keeps only clients enabled in both,
   so every comparison is like-for-like. Clients enabled in one environment only are listed as skipped.
2. **Load files.** Reads the client's files for the chosen line of business and splits them into member loops.
3. **Compare.** Matches members by id and classifies each difference:

   | Type | Meaning |
   |---|---|
   | `MISSING` | In the reference environment, not in the candidate |
   | `EXTRA` | In the candidate, not in the reference |
   | `DUPLICATE` | Same member id more than once in one environment |
   | `CHANGED` | Same member, different segment content |
   | `NO_FILES` | The candidate has no files at all for the client |

4. **Explain.** Attaches a likely cause to each difference, for example "only dates differ: check date mapping
   and cut-off rules".
5. **Triage.** Numbers the findings (F1, F2, ...) and writes the release decision, themes and next steps.
   With `--llm` a model writes it as JSON. `TriagePolicy` then checks it: one item per finding and no unknown ids.
   Lost or doubled records (MISSING, NO_FILES, DUPLICATE) force BLOCK and P1, and CHANGED and EXTRA are at least
   REVIEW and P2. The summary may only name members that appear in the findings.
   If the reply breaks any rule, the violations go back to the model once. If it breaks a rule again,
   the offline triage is used and the report says why.

## Run it

Requires JDK 17 or newer (or just Docker, see below). There are no runtime dependencies.

With Maven:

```bash
mvn test                 # unit tests + tests on the sample data
mvn compile exec:java    # compares the sample environments for 'medical'
```

Without Maven:

```bash
javac -d build $(find src/main/java -name '*.java')
java -cp build io.github.adit12t.edirecon.EdiReconciler
```

Output:

```
ALPHA    5 difference(s)
  DUPLICATE M1003  appears 2 times in env-b (identical copies)
  CHANGED   M1002  DTP: env-a `DTP*356*D8*20260101` vs env-b `DTP*356*D8*20260102`
  MISSING   M1004  in env-a (ALPHA-medical-20260105.edi) but not in env-b
  CHANGED   M1005  HD: env-a `HD*030**HLT*PLAN-A` vs env-b `HD*030**HLT*PLAN-B`
  EXTRA     M1099  in env-b (ALPHA-medical-20260105.edi) but not in env-a
BRAVO    1 difference(s)
  NO_FILES  (all)  env-b has no files; 3 member(s) in env-a could not be compared
DELTA    match
CHARLIE  skipped: enabled only in env-a
ECHO     skipped: 'medical' is not configured in both environments
Triage: BLOCK (rule-based (offline))
Report: out/report.md
```

The full report for the sample data is in [docs/sample-output/report.md](docs/sample-output/report.md).

### Model-written triage (`--llm`)

```bash
ANTHROPIC_API_KEY=sk-...  java -cp build io.github.adit12t.edirecon.EdiReconciler --llm          # Claude
LLM_PROVIDER=openai OPENAI_BASE_URL=http://localhost:11434/v1 LLM_MODEL=qwen3 \
  java -cp build io.github.adit12t.edirecon.EdiReconciler --llm                                # local Ollama
LLM_PROVIDER=openai OPENAI_BASE_URL=https://<resource>.openai.azure.com/openai/v1 OPENAI_API_KEY=... LLM_MODEL=<deployment> \
  java -cp build io.github.adit12t.edirecon.EdiReconciler --llm                                # Azure OpenAI
```

| Variable | Meaning |
|---|---|
| `LLM_PROVIDER` | `anthropic` or `openai` (OpenAI-compatible). If unset: `anthropic` when `ANTHROPIC_API_KEY` is set, else `openai` when `OPENAI_BASE_URL` or `OPENAI_API_KEY` is set |
| `LLM_MODEL` | Model or deployment name (defaults: `claude-sonnet-5-5`, `gpt-5-mini`) |
| `ANTHROPIC_API_KEY`, `OPENAI_BASE_URL`, `OPENAI_API_KEY` | Credentials and endpoint |

`--llm` is opt-in because the prompt contains member ids and record details. With real data, use it
only with a model endpoint your organisation has approved for that data.

### With Docker

No JDK or Maven needed. The image compiles the agent with the JDK alone and runs it as a non-root user.

```bash
docker compose run --rm agent                         # sample environments, 'medical', report in ./out
docker compose run --rm agent --lob dental --out /out
```

Your own environments (mounted read-only):

```bash
REFERENCE_DIR=/data/qa CANDIDATE_DIR=/data/uat docker compose run --rm agent \
  --reference /input/reference --candidate /input/candidate --lob medical --out /out
```

Without Compose: `docker build -t edi-reconciliation-agent . && docker run --rm -v "$PWD/out:/out" edi-reconciliation-agent`.
On Linux, add `AGENT_USER="$(id -u):$(id -g)"` before `docker compose` (or `--user` with `docker run`) so the files in `./out` belong to you.

### Options

| Option | Default | Meaning |
|---|---|---|
| `--reference` | `sample-data/env-a` | The environment treated as correct |
| `--candidate` | `sample-data/env-b` | The environment being checked |
| `--lob` | `medical` | Line of business to compare |
| `--out` | `out` | Where the report is written |
| `--llm` | off | Model-written triage (see above); offline triage otherwise |

With Maven, pass them as `-Dexec.args="--lob dental"`.

Each environment folder holds a `clients.json` and files under `edi/{client}/{lineOfBusiness}/*.edi`.

## Where the agent fits

This repository is the deterministic core: parsing, comparison and rule-based cause hints.

In the version I use at work, that core lives in a Spring Boot MCP server, which exposes it as tools.
A Claude agent connects over MCP, calls those tools, and explains the results to the developer,
drawing on internal documentation and known past cases. The model never does the comparison itself,
so every count and member id in a report comes from code, not from the model.

Here the comparison and triage run from the command line with no API key; `--llm` adds the model step. The same code is also exposed as the
`compare_edi_environments` MCP tool in [spring-boot-mcp-server](https://github.com/Adit12T/spring-boot-mcp-server).

## Design decisions

- **Only compare what is enabled in both environments.** Otherwise the report fills with noise from
  clients that were never meant to match.
- **Classify, don't just diff.** "Missing", "duplicate" and "changed" lead to different fixes,
  so the report names the type instead of dumping a text diff.
- **A missing file is one finding, not hundreds.** If a client has no files in the candidate,
  that is reported once instead of as one missing record per member.
- **Causes are hints.** The report says so. A developer confirms them.
- **The model ranks, code decides the floor.** A model may make a finding more urgent, never less, and it
  cannot remove one. A policy check in code is cheaper and more reliable than asking the model to behave.
- **One provider interface.** Claude and every OpenAI-compatible endpoint (hosted or local) sit behind
  `LlmClient`, so changing the model is a configuration change.

## Layout

```
src/main/java/.../edirecon          the reconciler (EdiReconciler is the entry point)
src/main/java/.../edirecon/triage   release triage: policy, offline triager, model triager
src/main/java/.../edirecon/llm      model clients: Anthropic, OpenAI-compatible
src/test/java/.../edirecon          JUnit 5 tests
sample-data/env-a, env-b            synthetic client lists and EDI files for two environments
docs/sample-output/report.md        example report for the sample data
Dockerfile, docker-compose.yml container build and one-shot run
```

## License

Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). Copyright © 2026 Aditya Tripathi. Security reports: see [SECURITY.md](SECURITY.md).
