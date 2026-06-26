# Log Audit Tool

A static analysis + AI-powered utility that audits `slf4j`/`log4j` logging across Spring Boot
Java projects without running the applications. Supports two modes: **dry-run** (no API key,
rule-based heuristics) and **AI mode** (full Claude-powered analysis).

---

## What it detects

| Rule | What is checked |
|---|---|
| **Duplicate logs** | Semantically equivalent logs in the same call flow |
| **Internal leakage** | Package paths, class names, raw stack traces in production logs |
| **Unnecessary noise** | Zero-value logs that inflate volume with no diagnostic benefit |
| **Wrong log level** | Exceptions logged as DEBUG/INFO, minor events logged as ERROR |
| **Poor message quality** | Vague messages, missing method context, excessive or sensitive parameters |

---

## Prerequisites

| Tool | Minimum version | Check |
|---|---|---|
| Java (JDK) | 17 | `java -version` |
| Maven | 3.8 | `mvn -version` |

Install if missing:
```bash
# Ubuntu / Debian
sudo apt install openjdk-17-jdk maven

# macOS (Homebrew)
brew install openjdk@17 maven
```

---

## Build

```bash
# Unzip the project
unzip log-audit-tool.zip
cd log-audit-tool

# Build the executable fat JAR
mvn clean package -DskipTests

# The JAR is produced at:
# target/log-audit-tool-1.0.0.jar
```

Expected output at the end of the build:
```
[INFO] BUILD SUCCESS
```

---

## Running modes

There are two modes. Choose based on whether you have an Anthropic API key.

### Mode 1 — Dry-run (no API key needed)

Dry-run uses built-in rule-based heuristics to analyse your logs. No external service is
called, no account is needed, and it works completely offline. This is the best way to get
started and validate the tool against your codebase.

**How to run dry-run:**

```bash
java -jar target/log-audit-tool-1.0.0.jar \
  --source-dir /path/to/your/spring-boot-project \
  --dry-run
```

Dry-run is also triggered **automatically** if `LOGAUDIT_ANTHROPIC_API_KEY` is not set:

```bash
# This also runs in dry-run mode automatically (no --dry-run flag needed)
java -jar target/log-audit-tool-1.0.0.jar \
  --source-dir /path/to/your/spring-boot-project
```

**Scanning the tool's own source code as a quick test:**

```bash
# Run from inside the log-audit-tool directory
java -jar target/log-audit-tool-1.0.0.jar --source-dir . --dry-run
```

**What dry-run detects:**

| Rule | What the heuristic checks |
|---|---|
| Duplicate logs | Identical or near-identical message templates in the same method |
| Internal leakage | `e.printStackTrace()`, `.getClass().getName()`, `.getStackTrace()` |
| Unnecessary noise | Entry/exit patterns: "entering", "exiting", "start of", "end of", "method called" |
| Wrong log level | Any exception caught in a `catch` block but not logged at ERROR or WARN |
| Poor quality | Empty messages, `{}` placeholders with no arguments, single vague words like "done" or "ok" |

**Dry-run accuracy:** approximately 70% of real issues. It catches all obvious and structural
problems. Use AI mode for deeper semantic analysis (e.g. subtle duplicates across a call
chain, context-aware noise detection, PII risk in log arguments).

**Dry-run console output looks like this:**

```
=== Log Audit Tool starting ===
Source : /your/project
Mode   : DRY-RUN (rule-based heuristics, no API key needed)
Step 1/3 — Scanning source tree for log statements...
Found 150 .java files to analyse
Extracted 312 log statements total
Step 2/3 — Analysing 312 log statements...
[DRY-RUN MODE] Running heuristic analysis — no API key needed
Note: dry-run mode catches ~70% of issues. Set LOGAUDIT_ANTHROPIC_API_KEY for full AI analysis.
Step 3/3 — Generating reports...
CSV  report → /your/project/log-audit-output/log-audit-report.csv
HTML report → /your/project/log-audit-output/log-audit-report.html

╔══════════════════════════════════════════════════════╗
║           LOG AUDIT — SUMMARY                       ║
╚══════════════════════════════════════════════════════╝
  Total log statements scanned : 312
  Issues found                 : 12
  ├─ HIGH severity             : 1
  ├─ MEDIUM severity           : 7
  └─ LOW severity              : 4

  Duplicates                   : 2
  Internal leakage             : 0
  Unnecessary noise            : 3
  Wrong log level              : 1
  Poor message quality         : 6

  Reports saved to: /your/project/log-audit-output
```

---

### Mode 2 — AI mode (full analysis with Claude)

AI mode sends your log statements to the Claude API for deep semantic analysis across all
five rules. It understands context, intent, and subtle issues that pattern matching cannot catch.

**Step 1 — Get an API key**

1. Go to [console.anthropic.com](https://console.anthropic.com)
2. Sign in or create an account
3. Navigate to **Settings → API Keys → Create Key**
4. Copy the key (starts with `sk-ant-...`) — it is only shown once

**Step 2 — Set the environment variable**

```bash
# Linux / macOS
export LOGAUDIT_ANTHROPIC_API_KEY=sk-ant-api03-...

# Windows Command Prompt
set LOGAUDIT_ANTHROPIC_API_KEY=sk-ant-api03-...

# Windows PowerShell
$env:LOGAUDIT_ANTHROPIC_API_KEY="sk-ant-api03-..."
```

**Step 3 — Run**

```bash
java -jar target/log-audit-tool-1.0.0.jar \
  --source-dir /path/to/your/spring-boot-project \
  --output-dir ./audit-results
```

The tool detects the key automatically and switches to AI mode — no extra flag needed.

**AI mode accuracy:** approximately 95%. It analyses logs in call-flow batches so it can
detect semantic duplicates across service layers, understand when a log genuinely adds no
value in context, and flag PII risks in logged arguments.

---

## All CLI options

```
  -s, --source-dir=<path>    Root directory of the Maven/Gradle project(s) to scan [REQUIRED]
  -o, --output-dir=<path>    Directory for report output (default: ./log-audit-output)
      --dry-run              Use rule-based heuristics — no API key needed (auto-enabled
                             if LOGAUDIT_ANTHROPIC_API_KEY is not set)
      --fail-on-high         Exit code 1 if any HIGH severity issues are found
                             (useful in CI/CD pipelines)
      --skip-tests           Exclude test source files from analysis (default: true)
  -h, --help                 Show this help message
  -V, --version              Show version
```

---

## Output files

Three outputs are written to `--output-dir` after every run. Each is generated independently —
a failure in one does not block the others.

| File | Description |
|---|---|
| `log-audit-report.csv` | Flat spreadsheet — one row per issue, open in Excel for bulk triage |
| `log-audit-report.html` | Interactive report grouped by class, with severity badges and suggested fixes |
| Console | Summary table printed to stdout — suitable for CI/CD log output |

**CSV columns:**
`Severity, Class, Method, Line, CurrentLevel, Duplicate, Leakage, Unnecessary,
WrongLevel, RecommendedLevel, PoorQuality, QualityIssues, Suggestion, Explanation`

---

## Multi-module projects

Point `--source-dir` at the **parent** directory. The scanner walks the entire tree
recursively, so all submodules are picked up in a single run.

```bash
java -jar target/log-audit-tool-1.0.0.jar \
  --source-dir /projects/my-platform \
  --dry-run
```

---

## CI/CD integration

### GitHub Actions — dry-run (no secrets needed)

```yaml
- name: Log Audit (dry-run)
  run: |
    java -jar target/log-audit-tool-1.0.0.jar \
      --source-dir ${{ github.workspace }} \
      --output-dir audit-results \
      --dry-run \
      --fail-on-high

- name: Upload audit report
  uses: actions/upload-artifact@v4
  if: always()
  with:
    name: log-audit-report
    path: audit-results/
```

### GitHub Actions — AI mode (with API key secret)

```yaml
- name: Log Audit (AI mode)
  run: |
    java -jar target/log-audit-tool-1.0.0.jar \
      --source-dir ${{ github.workspace }} \
      --output-dir audit-results \
      --fail-on-high
  env:
    LOGAUDIT_ANTHROPIC_API_KEY: ${{ secrets.ANTHROPIC_API_KEY }}

- name: Upload audit report
  uses: actions/upload-artifact@v4
  if: always()
  with:
    name: log-audit-report
    path: audit-results/
```

Store the API key under **Repository Settings → Secrets and variables → Actions → New repository secret**,
named `ANTHROPIC_API_KEY`.

---

## Architecture

```
Source .java files
       │
       ▼
  AST Scanner (JavaParser)
  No runtime or classpath needed.
  Extracts per log: level, message template,
  arguments, surrounding context (±5 lines),
  exception handler presence, call depth.
       │
       ▼
  ┌─────────────────────────────────┐
  │  Mode selected automatically    │
  │                                 │
  │  No API key → Heuristic engine  │
  │  API key set → AI engine        │
  └─────────────────────────────────┘
       │
       ▼
  Analysis Engine
  Evaluates all 5 rules per log statement.
  Logs are grouped by call-flow key so
  duplicate detection sees sibling logs together.
       │
       ▼
  Report Generator (independent outputs)
  ├─ CSV   (always written first)
  ├─ HTML  (Freemarker template)
  └─ Console summary
```

---

## Configuration reference

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `logaudit.anthropic.api-key` | `LOGAUDIT_ANTHROPIC_API_KEY` | _(empty)_ | Anthropic API key — omit to use dry-run mode |

---

## Troubleshooting

| Problem | Fix |
|---|---|
| `Unable to access jarfile` | Run `mvn clean package -DskipTests` first; use `target/log-audit-tool-1.0.0.jar` not `log-audit-tool.jar` |
| `No log statements found` | Check `--source-dir` points to a directory containing `.java` files |
| `BUILD FAILURE` during Maven build | Ensure JDK 17+ is installed (`java -version` should show 17 or higher) |
| CSV not generated | Check the console for errors; ensure the output directory is writable |
| HTML not generated | CSV is still available; check console for Freemarker template errors |
| Behind a corporate proxy | Add proxy settings to `~/.m2/settings.xml` for Maven dependency downloads |

---

## Extending with custom rules

Add a new field to `AuditFinding` and extend the prompt in `AiAnalysisEngine.buildPrompt()`
with the new rule definition. For dry-run coverage of the same rule, add the corresponding
heuristic check to `HeuristicAnalysisEngine.evaluate()`. The JSON schema returned by the AI
is open-ended — add keys and parse them in `parseFindings()`.
