# Trace Live Demo Guide

This guide covers two real Trace projects created through the running application's project, file, commit, branch, checkout, merge, and conflict-resolution APIs. The projects are stored in a dedicated demo database and roots so existing Trace data is not changed.

## Demo environment

The demo instance uses:

- Smart Calculator: project ID **1**
- TaskFlow: project ID **2**
- Database: `data/trace-demo/trace-demo-db`
- Workspace: `workspace/trace-demo/projects`
- Immutable snapshots: `storage/trace-demo`
- Local URL: `http://127.0.0.1:18088/`

The current demo instance is running on port `18088`. Its AI provider is disabled and unconfigured. The standard application database could not be opened for this demo because another Trace process already held its H2 file lock. The separate roots and `DB_URL` were supplied as process environment overrides; no application configuration file or existing project was changed. Do not start the demo without these same overrides or it will use the default Trace data locations.

To start or restart the isolated demo instance from the repository root:

```powershell
$env:DB_URL = "jdbc:h2:file:./data/trace-demo/trace-demo-db;DB_CLOSE_ON_EXIT=FALSE"
$env:TRACE_WORKSPACE_ROOT = ".\workspace\trace-demo\projects"
$env:TRACE_SNAPSHOT_ROOT = ".\storage\trace-demo"
$env:TRACE_AI_ENABLED = "false"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=18088"
```

Keep the process and environment unchanged for the presentation. Reusing the same database and root paths preserves the projects and pending merge across restarts.

## Demo 1: Smart Calculator

**Purpose:** Demonstrate ordinary Java development alongside Trace's snapshots, commit history, graph, diff, branches, checkout, and restore.

**Project:** `Smart Calculator` (ID `1`)  
**Description:** A Java command-line calculator demonstrating core version-control workflows, validation, and feature branching.  
**Files:** 5  
**Commits on the advanced feature branch:** 6  
**Branches:** `main`, `feature/advanced-calculator`  
**Current branch:** `feature/advanced-calculator`

### Contents and behavior

- `src/main/java/Calculator.java`: addition, subtraction, multiplication, division with division-by-zero handling, finite-number checks, parsing, and advanced-branch exponentiation.
- `src/main/java/Main.java`: simple command-line entry point and input validation demonstration.
- `src/main/java/History.java`: immutable history view with record and clear operations.
- `tests/CalculatorTest.java`: self-contained Java test runner for arithmetic, error conditions, input validation, history, and exponentiation.
- `README.md`: build and usage notes.

The advanced branch adds `power` with overflow/non-finite-result handling. Its HEAD is independent from `main`; the main branch remains at the history feature commit.

### Presentation sequence

| Step | Presenter action | Suggested narration | Trace feature | Expected result |
|---|---|---|---|---|
| 1 | Open `Smart Calculator` from Projects or the global project selector. | “This is a real project in Trace, not a sample card. Its files, history, and snapshots are persisted in the isolated demo instance.” | Project selection and Overview | Overview shows 5 files and 6 commits on the selected branch. |
| 2 | Open Explorer and expand `src/main/java` and `tests`. Open `Calculator.java`. | “The code is a small Java application, while Trace stores each committed version as an immutable snapshot.” | Explorer and file preview | The calculator source and test are readable in the actual workspace. |
| 3 | Open Commit History. Walk from initial setup through the core, arithmetic, validation, history, and advanced feature commits. | “Each entry has a meaningful message and points to a recorded version.” | Commit history | Six commits appear on the advanced branch. |
| 4 | Open Visual Commit Graph. Select the exponentiation commit and inspect its parents and details. | “The feature branch advances its own HEAD without moving `main`.” | Commit graph and commit details | The graph shows the feature commit and its parent relationship. |
| 5 | Open Branches and select `main`, then select `feature/advanced-calculator`. | “Checkout switches the project workspace between two independent branch heads.” | Branch checkout | `main` points to `feat: record and display calculation history`; the advanced branch points to `feat: add guarded exponentiation on advanced branch`. |
| 6 | Open Compare & Diff and select the history commit and advanced branch HEAD. | “Trace compares snapshots, rather than asking Git to calculate the diff.” | Compare and diff | Changed files include the calculator and its test with the exponentiation changes. |
| 7 | Open an earlier commit from history and use Restore after confirming the selected snapshot. | “Restore copies a selected snapshot into the working directory. It does not create a commit or rewrite history.” | Snapshot restore | The workspace reflects the chosen historical snapshot. |
| 8 | To return the workspace to the demo's latest feature snapshot, restore the advanced branch HEAD commit. | “We can restore the branch's latest saved state without disturbing the commit graph.” | Restore and immutable history | The full advanced implementation is back in the workspace; history remains six commits. |

### Smart Calculator build and tests

Run from the repository root:

```powershell
$root = "workspace\trace-demo\projects\1"
$out = "target\trace-demo-classes\smart-calculator"
New-Item -ItemType Directory -Force -Path $out | Out-Null
$sources = (Get-ChildItem "$root\src\main\java\*.java").FullName
javac -d $out $sources "$root\tests\CalculatorTest.java"
if ($LASTEXITCODE -ne 0) { throw "Smart Calculator compilation failed" }
java -cp $out CalculatorTest
if ($LASTEXITCODE -ne 0) { throw "Smart Calculator tests failed" }
```

Observed result during preparation: compilation succeeded and printed `Calculator tests passed.`

## Demo 2: TaskFlow

**Purpose:** Demonstrate multiple feature branches, divergent history, a persisted real merge conflict, and explicit resolution.

**Project:** `TaskFlow` (ID `2`)  
**Description:** A lightweight Java task-management service demonstrating independent feature branches, real merge conflicts, and explicit resolution.  
**Files visible from current `main`:** 12  
**Commits reachable from current `main`:** 10  
**Branches:** `main`, `feature/task-priority`, `feature/task-validation`  
**Current target branch:** `main`  
**Current source branch with pending merge:** `feature/task-priority`  
**Pending conflict:** one unresolved `TEXT_OVERLAP` in `src/main/java/TaskService.java`

### Contents and behavior

- `Task.java`, `TaskStatus.java`, and `Priority.java`: immutable task data and lifecycle/priority enums.
- `TaskRepository.java` and `InMemoryTaskRepository.java`: repository contract and synchronized in-memory implementation.
- `TaskValidator.java`: title and description validation; the validation feature also normalizes repeated whitespace and rejects control characters.
- `TaskService.java`: create, update, delete, list, status change, and priority assignment.
- `TaskController.java`: a framework-free facade over the service.
- `tests/TaskServiceTest.java` and `tests/TaskValidationFeatureTest.java`: self-contained executable tests.
- `docs/architecture.md` and `README.md`: architecture and setup notes.

The repository is deliberately in-memory because this is a compact business-logic sample, not a production persistence layer. The Trace database/workspace/snapshot storage persists the demo project and its versions.

### Branch and merge state

1. The initial main history establishes the project, model/repository, service/controller, tests, and validated create input.
2. `feature/task-priority` changes the default priority to `MEDIUM` and adds a focused feature test.
3. `feature/task-validation` normalizes whitespace and rejects unsafe control characters on task creation.
4. `main` independently changes the default priority to `HIGH` for launch triage.
5. The validation branch was merged into main once using a manual integrated resolution. The result is a two-parent merge commit.
6. To leave a fresh presentation-ready conflict, Trace started a second merge from `feature/task-priority` into `main`. The single unresolved conflict is the competing `MEDIUM` versus `HIGH` default in `TaskService.java`.

The pending conflict was confirmed after stopping and restarting the application with the same demo database, workspace, and snapshot paths. No merge state was inserted or edited directly in the database.

### Presentation sequence

| Step | Presenter action | Suggested narration | Trace feature | Expected result |
|---|---|---|---|---|
| 1 | Select TaskFlow and open Explorer. Inspect `TaskService.java`, `TaskValidator.java`, and `Task.java`. | “This is a lightweight Java task service. Its code is real; the sample intentionally avoids Spring, databases, and extra dependencies.” | Project explorer | The current `main` workspace displays all 12 tracked files. |
| 2 | Open Commit History, then Visual Commit Graph. | “The graph retains the merged validation history and the separate priority branch.” | History and visual graph | The graph shows the two-parent validation merge and the separate priority commit. |
| 3 | Open Branches and inspect all three branch names and HEAD indicators. | “Each feature branch was created from the shared baseline and advanced independently.” | Branch HEAD pointers | `main`, `feature/task-priority`, and `feature/task-validation` are listed with distinct heads. |
| 4 | Open Compare & Diff to compare main with a feature commit. | “The priority branch changes the default to MEDIUM; main changed it to HIGH. The validation branch also changes the create path.” | Diff and changed-file summary | `TaskService.java` is listed with the actual divergent source. |
| 5 | Open Merge Center. Inspect the source and target names and conflict sides. | “Trace detected overlapping edits to the same statement. The pending conflict is persisted; neither side has been silently selected.” | Three-way merge and conflict review | Source is `feature/task-priority`, target is checked-out `main`, and `TaskService.java` shows source and target contents. |
| 6 | If Groq is configured for the presentation, use **Ask AI for suggestion** and inspect the explanation and proposed content. Do not treat it as verified code. | “The AI receives the conflict context and proposes text; it cannot edit the file by itself.” | Optional AI Merge Assistant | A suggestion appears without applying it. In this prepared environment this action is disabled because AI is not configured. |
| 7 | For an AI suggestion, choose **Use suggestion in editor** to inspect/edit it, then use **Approve & apply** and confirm. Without AI, use the manual-resolution editor or choose **Use target** to keep main's `HIGH` default. | “Applying a resolution is a separate, explicit action sent through Trace's merge-resolution workflow.” | Explicit conflict resolution | The conflict is resolved only after user action. The manual API path was exercised successfully during preparation. |
| 8 | Return to the graph/history and inspect the latest merge commit. | “The completed merge preserves both branch heads as parents; it does not rewrite either feature branch.” | Merge commit graph | The resulting commit has a first parent from main and a second parent from the source branch. |

### TaskFlow build and tests

Run from the repository root:

```powershell
$root = "workspace\trace-demo\projects\2"
$out = "target\trace-demo-classes\taskflow"
New-Item -ItemType Directory -Force -Path $out | Out-Null
$sources = (Get-ChildItem "$root\src\main\java\*.java").FullName
$tests = (Get-ChildItem "$root\tests\*.java").FullName
javac -d $out $sources $tests
if ($LASTEXITCODE -ne 0) { throw "TaskFlow compilation failed" }
java -cp $out TaskServiceTest
if ($LASTEXITCODE -ne 0) { throw "TaskFlow service tests failed" }
java -cp $out TaskValidationFeatureTest
if ($LASTEXITCODE -ne 0) { throw "TaskFlow validation tests failed" }
```

Observed result during preparation: compilation succeeded; both test runners passed. The separate priority-branch test also passed while that branch was checked out.

## Optional Groq AI setup

At preparation time, `/api/ai/status` returned `enabled=false` and `configured=false`; no live Groq request was made. To demonstrate AI tomorrow, set the provider configuration in the server process environment before starting the same isolated demo instance:

```powershell
$env:TRACE_AI_ENABLED = "true"
$env:TRACE_AI_BASE_URL = "https://api.groq.com/openai/v1"
$env:TRACE_AI_API_KEY = "<set securely from a local secret manager or secure prompt>"
$env:TRACE_AI_MODEL = "<current Groq-supported model>"
$env:TRACE_AI_TIMEOUT_SECONDS = "30"
```

Keep the key out of source, browser requests, screenshots, and presentation notes. Restart the application with the same database/workspace/snapshot variables above. Check **Settings** or `GET /api/ai/status` for readiness; the endpoint does not return the key. If AI remains disabled, skip the AI actions and narrate the manual resolution path—do not claim a model response.

AI actions available in the dashboard include commit-message generation, code review, commit explanation, merge assistance, and the project assistant. Suggestions are not static-analysis results and must be reviewed.

## Troubleshooting

- **The projects are not listed:** confirm the process uses `data/trace-demo/trace-demo-db`, `workspace/trace-demo/projects`, and `storage/trace-demo`; the default Trace database is intentionally separate.
- **H2 says the database is locked:** only one process should use this demo database at a time. Stop duplicate demo instances and restart with the same paths.
- **The merge conflict is missing:** inspect `main` and the pending conflicts endpoint. Do not checkout another branch while the merge is pending. If someone already resolved it, create a fresh demo instance rather than editing the persisted history by hand.
- **AI controls are disabled:** check provider status and required environment variables. No live AI is available in the prepared environment.
- **Java tests fail:** compile against the checked-out branch. `feature/task-priority` has its own `PriorityFeatureTest`; current main includes `TaskValidationFeatureTest`.
- **Port 18088 is occupied:** use another local port consistently and update the browser URL; keep the same DB/workspace/snapshot overrides.

## Reset and cleanup

The two projects can be deleted independently using the Trace API while the demo server is running:

```powershell
Invoke-RestMethod -Method Delete -Uri "http://127.0.0.1:18088/api/projects/1" # Smart Calculator
Invoke-RestMethod -Method Delete -Uri "http://127.0.0.1:18088/api/projects/2" # TaskFlow
```

Only run the command for a demo project you intend to delete. To remove the entire isolated demo installation after both projects are no longer needed, stop the demo server first, then remove only these exact demo-only paths:

```powershell
Remove-Item -LiteralPath "data\trace-demo" -Recurse
Remove-Item -LiteralPath "workspace\trace-demo" -Recurse
Remove-Item -LiteralPath "storage\trace-demo" -Recurse
```

Do not delete `data/`, `workspace/`, or `storage/` themselves; they may contain other Trace data.

