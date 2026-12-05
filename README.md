# Trace

> A local-first version-control workspace for understanding and managing project history.

Trace is a lightweight version-control application for college software-engineering projects. It provides a browser dashboard and a custom Java versioning engine for tracking project files, saving immutable snapshots, exploring commit history, creating branches, comparing revisions, restoring work, and merging branch histories.

## Product vision

Trace aims to make core version-control concepts visible and approachable: working files become immutable snapshots, branches point to commit histories, and a visual graph makes parent relationships and merges easier to inspect. The application is intended for local development and learning. It implements its own versioning engine and does not invoke Git, JGit, or another Git implementation.

## Problem statement

Small projects often need a straightforward way to preserve working versions and experiment on separate lines of development without setting up a remote hosting service. Trace provides project-scoped workspaces and a visual interface for common version-control tasks. Its engine is implemented in this application; it does **not** invoke Git, JGit, or another Git implementation.

Trace is intended as a learning and local-development tool, not a hosted collaboration platform or a replacement for mature distributed version-control tools.

> **Local-only:** Trace has no authentication or authorization. Anyone who can access the running application can read and modify its projects, files, history, and APIs. It is hard-bound to loopback and must not be exposed through a network interface, reverse proxy, tunnel, or public deployment.

## Features

- Create, list, update, and delete projects.
- Create, list, read, edit, and delete files in a project workspace.
- Create commits with a user-supplied message.
- Optionally record a user-supplied author name on commits and merge commits; old commits without attribution remain marked as unrecorded.
- Calculate SHA-256 hashes for file contents and deterministic hashes for file manifests.
- Store commit file snapshots in project-specific, newly created directories.
- Browse branch-reachable commit history and commit manifests.
- Explore all branch-reachable commits in an interactive visual graph with branch refs, parent/merge edges, commit details, file changes, and checkout controls.
- Compare two commits and inspect added, modified, deleted, and unchanged paths; text changes include a basic line diff.
- Restore a commit snapshot into the working workspace without creating another commit.
- Create and list branches, checkout branches, and delete eligible branches.
- Fast-forward and three-way merge branches with two-parent merge commits when needed.
- Persist merge conflicts in H2 and resolve them by choosing the source version, target version, or manual UTF-8 content.
- Optionally connect an OpenAI-compatible chat-completions provider for commit-message suggestions, change explanations, evidence-checked AI review suggestions, merge-conflict assistance, and project questions.
- Use a dark browser dashboard served by the Spring Boot application.
- Check service availability at `GET /api/health`.

## Technology stack

| Area | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.5.7, Spring Web, Spring Data JPA, Bean Validation |
| Build | Maven through the checked-in Maven Wrapper |
| Database | H2 file database by default; in-memory H2 for tests |
| Snapshot/workspace storage | Local filesystem |
| Frontend | HTML5, CSS3, vanilla JavaScript |
| Tests | JUnit 5 and Spring Boot Test |
| CI | GitHub Actions on Windows with Java 21 |

## Architecture

The backend uses a layered package structure:

- `controller`: Spring MVC API controllers.
- `dto`: validated request and response records.
- `entity`: JPA persistence entities.
- `repository`: Spring Data JPA repositories.
- `service`: project, workspace, commit, branch, merge, graph, and storage logic.
- `config`: optional AI provider configuration and environment-bound settings.
- `exception`: domain exceptions and API error mapping.
- `util`: SHA-256 and relative-path helpers.

Static browser files are under `src/main/resources/static/`. H2 stores project, branch, commit, manifest, and pending-merge metadata. Workspace files and commit contents are stored locally on disk. The application uses a fixed set of in-process project lock stripes for state-changing file/version operations; this is not a distributed lock.

See [docs/architecture.md](docs/architecture.md) for request and operation lifecycles.

## Optional AI assistance

AI is disabled by default and is not required for project creation, file management, commits, branches, or merges. When enabled, Trace sends only the bounded context needed for the requested action to the OpenAI-compatible endpoint configured by the operator. Do not enable a third-party provider for sensitive source code unless its data-handling terms are acceptable to you. The API key stays on the server and is never returned to the dashboard.

Configure these environment variables before starting Trace:

```powershell
$env:TRACE_AI_ENABLED = "true"
$env:TRACE_AI_BASE_URL = "https://api.groq.com/openai/v1"
$env:TRACE_AI_API_KEY = "<your-provider-key>"
$env:TRACE_AI_MODEL = "<Groq-supported-model-name>"
$env:TRACE_AI_TIMEOUT_SECONDS = "30"
.\mvnw.cmd spring-boot:run
```

`TRACE_AI_BASE_URL` accepts a provider root URL or an OpenAI-compatible `/v1` base URL. The example uses Groq's OpenAI-compatible endpoint; compatible providers can be configured through the same settings. The base URL, key, and model are read from server environment variables; no API credential is hardcoded. Keep credentials in the environment or a local secret manager; do not commit them.

The dashboard offers:

- A suggested commit message based on actual workspace-versus-HEAD changes. The developer can edit it; Trace never creates a commit from a suggestion.
- A commit explanation based on commit metadata, first-parent comparison, and affected files.
- AI review suggestions for changed code. Findings are labeled as AI-generated and are returned only when the file path and cited source evidence can be checked against the supplied source. This is not static analysis or a verified security audit.
- Merge-conflict summaries and proposed text content for a real pending conflict. The proposal is never written automatically; the user must explicitly approve it, and Trace applies it through the existing merge-resolution API.
- A project assistant grounded in the actual workspace file list, branch/commit metadata, and only the files explicitly selected by the user.

AI routes:

| Method | Route | Purpose |
|---|---|---|
| `GET` | `/api/ai/status` | Reports enabled/configured state and in-memory usage totals; never returns the API key |
| `POST` | `/api/projects/{projectId}/ai/commit-message` | Suggests a message from working-tree changes; body: `{"conventional":true}` |
| `POST` | `/api/projects/{projectId}/ai/review` | Reviews working changes, or a commit when `commitId` is supplied |
| `POST` | `/api/projects/{projectId}/ai/explain` | Explains a selected commit; body: `{"commitId":"..."}` |
| `POST` | `/api/projects/{projectId}/ai/merge-assist` | Suggests a resolution for a real pending text conflict; body: `{"branchId":"...","path":"src/App.java"}` |
| `POST` | `/api/projects/{projectId}/ai/ask` | Answers a question using project metadata and selected files; body: `{"question":"What does this module do?","filePaths":["src/App.java"]}` |

When AI is disabled, AI action routes return `503`; provider failures return `502`; oversized context returns `413`. Usage counters are process-local and reset when Trace restarts. AI outputs are suggestions, can be incorrect, and must be reviewed by a developer.

Example requests:

```powershell
$base = "http://localhost:8080/api/projects/1/ai"
Invoke-RestMethod -Method Post -Uri "$base/commit-message" -ContentType "application/json" -Body '{"conventional":true}'
Invoke-RestMethod -Method Post -Uri "$base/review" -ContentType "application/json" -Body '{"commitId":null}'
Invoke-RestMethod -Method Post -Uri "$base/explain" -ContentType "application/json" -Body '{"commitId":"<commit-id>"}'
Invoke-RestMethod -Method Post -Uri "$base/merge-assist" -ContentType "application/json" -Body '{"branchId":"<target-branch-id>","path":"src/App.java"}'
Invoke-RestMethod -Method Post -Uri "$base/ask" -ContentType "application/json" -Body '{"question":"What is in this file?","filePaths":["src/App.java"]}'
```

The merge-assist response contains `proposedContent`, but does not apply it. Approving a suggestion in the dashboard submits a normal `MANUAL` resolution to the existing branch conflict-resolution route.

## How the version-control engine works

### Commits, hashes, and snapshots

When creating a commit, Trace inspects the current project workspace, copies each file into a new commit-specific snapshot directory, computes the file's SHA-256 content hash, and persists the commit and manifest metadata in H2. A manifest hash is computed deterministically from the path-sorted relative paths and their content hashes.

Default snapshot layout:

```text
storage/
└── projects/
    └── {projectId}/
        └── commits/
            └── {commitId}/
                └── files/
                    └── {relativePath}
```

Commit metadata includes the snapshot hash and parent commit IDs. Manifest entries store the relative file path, content hash, byte size, and storage path. Snapshot file creation uses `CREATE_NEW`; snapshot reads validate the bytes against the recorded content hash. No content-addressed deduplication layer is currently implemented.

### Commit graph

Each ordinary commit has a first parent pointing to the active branch's previous HEAD. A merge commit has two parents: first the target branch HEAD, then the source branch HEAD. Branches point to commits; history returned by the commits endpoint is restricted to commits reachable from the active branch's HEAD.

### Branching and checkout

Every project has a default `main` branch. New branches start at the active branch's current HEAD. Checkout is permitted only when the working tree matches the current HEAD snapshot and neither the current nor destination branch has a pending merge. The workspace is staged from the destination snapshot before replacement, then the project's active branch is updated.

The default branch and checked-out branch cannot be deleted. Branches participating in a pending merge cannot be deleted. Deleting a branch does not delete commits or snapshots that remain in storage.

### Three-way merge

When the source is already reachable from the target, Trace reports `ALREADY_UP_TO_DATE`. When the target is an ancestor of the source, it performs a `FAST_FORWARD`: the workspace is restored to the source snapshot and the target pointer advances without creating a merge commit.

For divergent histories, Trace finds a common ancestor, then compares each path in the base, source, and target snapshots. Changes made on only one side and identical results are carried through. UTF-8 text files use a line-based LCS edit comparison. Disjoint edits can be combined; overlapping changes are reported as conflicts. The LCS matrix is limited to one million cells; larger changed files are treated conservatively as whole-file changes.

Add/add, delete/modify, binary-content, and overlapping-text cases may require explicit resolution. Paths are compared literally; rename detection is not supported. Histories without a common commit are rejected.

### Conflict resolution

Conflicted merge state and per-path resolutions are stored in H2. Pending conflict data includes branch/commit references, merge message, conflict details, and automatically merged contents. Use `SOURCE` or `TARGET` to select a snapshot version, or `MANUAL` with UTF-8 content. Choosing a side where the file is absent records a deletion. When all conflicts are resolved, Trace creates the final snapshot and two-parent commit, advances the target branch, and removes the pending merge. The target workspace must still match its original HEAD.

There is no merge-abort endpoint. Pending conflicts must be resolved before another branch can be checked out or a new branch created.

## API

All API routes use JSON unless noted otherwise. `{projectId}`, `{branchId}`, and `{commitId}` are path parameters. Application error responses include `timestamp`, `status`, `error`, `message`, and `path`. Every API is unauthenticated and is intended for use only through the loopback-bound local application.

### Health and projects

| Method | Route | Success |
|---|---|---|
| `GET` | `/api/health` | `200` health object, e.g. `{"status":"UP"}` |
| `GET` | `/api/projects` | `200` array of projects |
| `POST` | `/api/projects` | `201` created project |
| `GET` | `/api/projects/{projectId}` | `200` project |
| `PUT` | `/api/projects/{projectId}` | `200` updated project |
| `DELETE` | `/api/projects/{projectId}` | `204` |

Create/update project body:

```json
{
  "name": "Campus Portal",
  "description": "Student services application"
}
```

Project response fields: `id`, `name`, `description`, `createdAt`. Project name is required and limited to 120 characters; description is limited to 2000 characters.

### Workspace files

| Method | Route | Success |
|---|---|---|
| `GET` | `/api/projects/{projectId}/files` | `200` file metadata array |
| `POST` | `/api/projects/{projectId}/files` | `201` created file metadata |
| `GET` | `/api/projects/{projectId}/files/content?path=README.md` | `200` path and UTF-8 content |
| `PUT` | `/api/projects/{projectId}/files` | `200` updated file metadata |
| `DELETE` | `/api/projects/{projectId}/files?path=README.md` | `204` |

Create/update body:

```json
{
  "path": "src/README.md",
  "content": "# Notes\n"
}
```

File metadata includes `path`, `size`, and `contentHash`; file reads include `path` and `content`. Paths are project-relative and validated; unsafe, absolute, or traversal paths are rejected.

### Commits

| Method | Route | Success |
|---|---|---|
| `POST` | `/api/projects/{projectId}/commits` | `201` commit detail |
| `GET` | `/api/projects/{projectId}/commits` | `200` active-branch-reachable history |
| `GET` | `/api/projects/{projectId}/commits/graph` | `200` all branch refs and commits reachable from any branch |
| `GET` | `/api/projects/{projectId}/commits/{commitId}` | `200` commit detail and file manifest |
| `GET` | `/api/projects/{projectId}/commits/compare?from={commitId}&to={commitId}` | `200` file differences |
| `POST` | `/api/projects/{projectId}/commits/{commitId}/restore` | `200` restore result |

Create commit:

```json
{
  "message": "Add project overview",
  "author": "Alex Developer"
}
```

`author` is optional and limited to 120 characters. History items include `commitId`, `message`, `author` (nullable for older/unattributed commits), `createdAt`, `snapshotHash`, `fileCount`, `firstParentCommitId`, and `secondParentCommitId`. Commit detail includes the same identifying metadata (except `fileCount`) plus `files`, each with `path`, `contentHash`, and `size`.

The graph response contains `activeBranchId`, branch references (`branchId`, `name`, `headCommitId`, `defaultBranch`, `active`), and the commits reachable from any branch HEAD. Its commit records include both parent IDs and author attribution. It does not expose commits that are no longer reachable from any branch.

Comparison returns `fromCommitId`, `toCommitId`, and `files`. Each file difference has `path`, `changeType` (`ADDED`, `MODIFIED`, `DELETED`, or `UNCHANGED`), `fromHash`, `toHash`, and `diff`. For modified UTF-8 text files, `diff` is a list of basic `- ` and `+ ` line entries; for binary or invalid UTF-8 files it is empty.

Restore example:

```powershell
Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/projects/1/commits/{commitId}/restore"
```

Restore changes the working workspace and does not create a commit.

### Branches, merges, and conflicts

| Method | Route | Success |
|---|---|---|
| `GET` | `/api/projects/{projectId}/branches` | `200` branch array |
| `POST` | `/api/projects/{projectId}/branches` | `201` branch |
| `GET` | `/api/projects/{projectId}/branches/{branchId}` | `200` branch |
| `DELETE` | `/api/projects/{projectId}/branches/{branchId}` | `204` |
| `POST` | `/api/projects/{projectId}/branches/{branchId}/checkout` | `200` checkout result |
| `POST` | `/api/projects/{projectId}/branches/{targetBranchId}/merge` | `200` merge result |
| `GET` | `/api/projects/{projectId}/branches/{branchId}/conflicts` | `200` pending conflict state |
| `POST` | `/api/projects/{projectId}/branches/{branchId}/resolve-conflict` | `200` resolution/merge result |

Create branch:

```json
{
  "name": "feature/dashboard"
}
```

Branch response fields: `branchId`, `name`, `headCommitId`, `defaultBranch`, `active`, `createdAt`, and `updatedAt`.

Checkout takes no request body. Merge request:

```json
{
  "sourceBranchId": "source-branch-uuid",
  "message": "Merge dashboard feature",
  "author": "Alex Developer"
}
```

Merge `author` is optional and uses the same limit as commit author. For a merge requiring conflict resolution, the author is retained in pending merge metadata and applied to the completed merge commit. Merge result `status` is `FAST_FORWARD`, `ALREADY_UP_TO_DATE`, `MERGED`, or `CONFLICTS`. Responses may include `pendingMergeId`, `sourceBranchId`, `targetBranchId`, `baseCommitId`, `mergeCommitId`, and `conflicts`.

Read pending conflicts from the conflicts route. Resolve one path using:

```json
{
  "path": "src/App.java",
  "strategy": "MANUAL",
  "content": "Complete resolved UTF-8 file content"
}
```

For `SOURCE` or `TARGET`, `content` can be omitted:

```json
{
  "path": "src/App.java",
  "strategy": "SOURCE"
}
```

Conflict response fields include `path`, `conflictType`, `baseContent`, `sourceContent`, `targetContent`, `binary`, `resolved`, and `resolutionStrategy`. Manual resolution is text input; choose a side for binary snapshots.

### Optional AI

See [Optional AI assistance](#optional-ai-assistance) for configuration, endpoint request shapes, data-sharing notes, and response semantics. AI requests use the same project-scoped context and existing commit, graph, workspace, and pending-conflict services; AI does not replace the version-control engine.

### Errors and status codes

The API uses standard success codes shown above. Common error statuses include `400` for invalid input/path or malformed JSON, `404` for missing projects/files/commits/branches, `409` for duplicate names and state conflicts (such as dirty checkout or unrelated histories), `413` for an oversized AI context, `500` for storage failures, `502` for AI provider failures, and `503` when optional AI is disabled or not configured.

## Windows installation and setup

### Prerequisites

- Windows 10/11 or Windows Server with PowerShell.
- A Java 21 JDK installed and available on `PATH` (`java -version` should report version 21).
- Node.js installed if you want to run the frontend syntax check locally.

The Maven Wrapper is included, so a separate Maven installation is not required.

### Run the application

From the project directory in PowerShell:

```powershell
.\mvnw.cmd spring-boot:run
```

Open `http://127.0.0.1:8080/`; the dashboard loads directly without an account. Check the health route at `http://127.0.0.1:8080/api/health`. Bootstrap username/password variables are not used. Trace binds to loopback even if a server address override is supplied; it is not suitable for network or public deployment.

The default configuration stores persistent H2 data under `./data/`, workspace files under `./workspace/projects/`, and immutable snapshots under `./storage/`. These runtime directories are excluded from Git. Configure alternate locations before starting:

```powershell
$env:DB_URL = "jdbc:h2:file:./data/versionx-db;DB_CLOSE_ON_EXIT=FALSE"
$env:TRACE_WORKSPACE_ROOT = ".\workspace\projects"
$env:TRACE_SNAPSHOT_ROOT = ".\storage"
.\mvnw.cmd spring-boot:run
```

H2 console access is disabled by default. It can be enabled for local development with `$env:TRACE_H2_CONSOLE_ENABLED = "true"`. Keep it disabled unless you specifically need local development access; the application is unauthenticated.

The `TRACE_*` variables are preferred. Existing `VERSIONX_*` variables and `versionx.*` storage property keys remain accepted for compatibility. The default database remains `./data/versionx-db`, and the default workspace/snapshot directories remain unchanged. Existing project and history data are reused; Trace does not reset or recreate the database. Legacy account tables and project ownership columns, if present, are left unused rather than migrated or deleted.

### Run verification

Run the backend tests:

```powershell
.\mvnw.cmd clean test
```

Check the browser JavaScript syntax (requires Node.js):

```powershell
node --check .\src\main\resources\static\app.js
```

GitHub Actions runs both checks on pushes and pull requests using Java 21.

## Screenshots

No screenshots are included yet. Add genuine captures of the running application in `docs/screenshots/` and replace these explicitly marked placeholders:

- **[Screenshot placeholder — Dashboard and project explorer]** `docs/screenshots/dashboard.png`
- **[Screenshot placeholder — Commit history and comparison]** `docs/screenshots/history-diff.png`
- **[Screenshot placeholder — Branch merge conflict resolution]** `docs/screenshots/merge-conflicts.png`

## Known limitations

- Trace has no login, user accounts, owner scoping, sessions, or CSRF protection. Anyone who can access the server can access and modify all project data. The embedded server is hard-bound to loopback; do not place it behind a network proxy or expose it to other devices.
- Trace is local-first and does not provide remote hosting or real-time multi-user collaboration.
- Project operation locking is process-local and does not coordinate multiple application instances.
- Merge matching is path-based; rename detection is not implemented.
- Three-way text merge is line-oriented and conservative, with an LCS matrix limit of one million cells; some large or ambiguous changes are reported as conflicts.
- Manual conflict content is UTF-8 text. Binary conflicts can be resolved by selecting a source or target version.
- There is no merge-abort API; pending merge conflicts must be resolved before branch checkout or creation.
- H2 is configured for a local persistent database by default, and Hibernate schema management is set to `update`; database migration tooling is not included.
- Filesystem and database changes cannot be committed as one atomic transaction. The application uses compensating cleanup/restore attempts, but this is not a substitute for backups.
- Snapshot content deduplication is not implemented.
- AI suggestions require an operator-configured OpenAI-compatible service and network access. Context is bounded by file-count and size limits; oversized user-selected context is rejected. AI usage totals are in-memory only, and the model's conclusions are not guaranteed to be correct.

## Roadmap

These are possible future directions, not implemented features:

- Add a safe merge-abort and pending-merge recovery workflow.
- Add database migration tooling and stronger recovery across database/filesystem failures.
- Evaluate scalable snapshot deduplication and large-history graph rendering.
- Consider collaboration and identity features only if the product scope expands beyond local use.

There is no delivery schedule or guarantee for these roadmap items.

## GitHub repository metadata

The GitHub repository settings are managed outside this source tree. Suggested repository description:

> Trace is a local-first version-control learning workspace with immutable snapshots, branches, merges, and a visual commit graph.

Suggested topics: `version-control`, `java`, `spring-boot`, `maven`, `h2`, `developer-tools`, `commit-graph`, `college-project`.

No project website URL is currently configured. Add one only if an actual project site becomes available.

## Repository structure

```text
.github/workflows/ci.yml        GitHub Actions verification
docs/architecture.md            Component and lifecycle documentation
mvnw, mvnw.cmd, .mvn/           Maven Wrapper
pom.xml                         Maven project configuration
src/main/java/com/versionx/     Spring Boot backend
src/main/resources/static/      Dashboard HTML, CSS, and JavaScript
src/test/java/com/versionx/     Integration and unit tests
src/test/resources/             Test-specific configuration
```
