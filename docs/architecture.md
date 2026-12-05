# Trace Architecture

Trace is a local-first, single-application version-control tool. Its backend is a Spring Boot REST application, metadata is stored in H2 through Spring Data JPA, and project workspaces and immutable snapshot contents are stored on the local filesystem. The browser dashboard is served from Spring Boot's static resources.

The application has no authentication or authorization, so it is hard-bound to `127.0.0.1` and is strictly for local use. Do not expose it through another interface, proxy, tunnel, or public deployment. Any person or process able to access the local server can read and modify all project data.

## System architecture

```text
Browser
  ├── static HTML, CSS, vanilla JavaScript
  └── JSON requests
        ↓
Spring MVC controllers (com.versionx.controller)
        ↓
Services (com.versionx.service)
  ├── project and workspace operations
  ├── commit and graph operations
  ├── branch and merge operations
  ├── optional AI context/orchestration and OpenAI-compatible provider
  └── filesystem snapshot operations
        ├── Spring Data JPA repositories → H2 metadata
        └── Workspace/snapshot storage → local filesystem

When AI is enabled, the orchestration service also sends bounded context to the operator-configured chat-completions endpoint. That outbound provider is optional and is not part of the version-control data path.
```

The application entry point explicitly scans the `com.versionx` package tree, which is retained as the existing Java namespace. Controllers accept and return DTOs rather than exposing JPA entities. Services coordinate validation, persistence, filesystem operations, and project-scoped operation locking. `GlobalExceptionHandler` maps known validation, not-found, conflict, and storage exceptions to structured API errors.

## Main components

| Package | Responsibility |
|---|---|
| `com.versionx.controller` | REST routes for health, projects, files, commits, branches, merges, and conflicts |
| `com.versionx.config` | Trace settings and optional AI provider configuration |
| `com.versionx.dto` | Validated request records and API response records |
| `com.versionx.entity` | JPA entities for projects, branches, commits, snapshot manifests, and pending merge state |
| `com.versionx.repository` | Spring Data JPA data access |
| `com.versionx.service` | Business logic, commit graph traversal, merge logic, workspace/snapshot storage, AI context building and provider orchestration |
| `com.versionx.exception` | Domain exceptions and consistent API error handling |
| `com.versionx.util` | Relative path validation and SHA-256 helpers |
| `src/main/resources/static` | Served dashboard assets |

`ProjectOperationLock` uses a fixed set of 64 in-process lock stripes keyed by project ID. This coordinates overlapping operations within one application process; it is not a distributed lock.

The commit graph endpoint (`GET /api/projects/{projectId}/commits/graph`) combines branch HEAD references with the commits reachable through both parent links. Graph records expose commit UUIDs, optional author attribution, timestamps, snapshot hashes, and parent IDs. The dashboard positions reachable commits on branch-colored lanes and draws first- and second-parent connections. A commit's author is user-supplied; existing records without an author display as “Not recorded”.

## Request lifecycle

1. The browser makes an HTTP request to a Spring MVC controller.
2. Controllers use request DTO validation where applicable and delegate to a service.
3. Services enforce project and resource scope and call repositories or storage services.
4. Repository changes are persisted to H2; filesystem operations are performed under the project operation lock on state-changing paths.
5. Controllers serialize DTO responses. Known errors are mapped to structured JSON by `GlobalExceptionHandler`.

## Optional AI request lifecycle

AI support is disabled by default (`TRACE_AI_ENABLED=false`). Core project, file, commit, branch, checkout, and merge operations do not depend on AI provider availability. When enabled with a base URL, key, and model, `/api/ai/status` reports readiness without returning credentials.

1. The dashboard submits an explicit AI action to `AIController`. AI actions are never part of ordinary commit or merge requests.
2. `AIOrchestrationService` checks the enabled/configured state, then requests scoped context from `AIContextBuilder`.
3. The context builder reads only the selected project's workspace, commit/branch metadata, immutable snapshot manifests, real comparisons, or persisted pending-conflict data through existing Trace services. Project file paths are normalized and file-count, per-file, and total context limits are applied.
4. The orchestration service sends the bounded prompt through `AIProvider`; `OpenAICompatibleProvider` makes one timed chat-completions request to the configured endpoint. The API key is server-side only. Prompts are not logged.
5. `AIResponseValidator` rejects malformed outputs and filters review findings unless the cited path, source excerpt, and optional 1-based line can be checked against the exact source sent to the model. This does not turn model output into verified static analysis.
6. Usage totals are held in memory for the current process. Provider failures return a structured API error and do not affect version-control data.

### AI action safety

- Commit-message generation only returns an editable suggestion; it never creates a commit.
- Review results are labeled as AI-generated and are not represented as scanner findings.
- Commit explanations use recorded metadata and actual parent comparisons.
- Merge assistance is limited to a real unresolved UTF-8 text conflict. Proposed content is displayed as a suggestion. The dashboard requires explicit user approval before submitting it through the existing `resolve-conflict` API; the provider never writes workspace or snapshot files.
- The project assistant includes project structure and commit metadata, plus only the source files selected by the user.
- The operator is responsible for configuring a provider and deciding whether sending the bounded repository context to that service is acceptable. Trace has no built-in provider credentials or retention controls.

## Commit creation lifecycle

1. The commit service acquires the operation lock for the project and reads the active branch and its HEAD.
2. The snapshot service inspects workspace files and copies their bytes into a newly created per-commit directory. Files are created with `CREATE_NEW`; existing snapshot directories/files are not intentionally overwritten.
3. SHA-256 is calculated for each file. The snapshot hash is calculated from path-sorted relative paths and file content hashes.
4. The service persists a `VersionCommit`, its `SnapshotFile` manifest rows, and its first-parent reference to the current branch HEAD in an H2 transaction.
5. The branch HEAD is advanced to the new commit.
6. If the metadata transaction fails, the service attempts to remove the newly captured snapshot and attaches cleanup failures to the original exception.

Snapshot layout (with the default storage root):

```text
storage/
  projects/{projectId}/
    commits/{commitId}/
      files/{relativePath}
```

The database stores each manifest's relative path, content hash, byte size, and storage path. Snapshot reads verify bytes against the recorded SHA-256 hash. The snapshot hash represents the sorted manifest; it is separate from individual file hashes.

## Branch checkout lifecycle

1. Trace resolves the project, active branch, and requested destination branch.
2. Checkout is rejected if the current or destination branch has a pending merge, or if the current workspace differs from its branch HEAD snapshot.
3. The destination branch's snapshot manifest is read. The snapshot storage service stages the new workspace contents before replacing the workspace directory.
4. The project active-branch pointer is updated in H2.
5. If updating the active branch pointer fails, Trace attempts to restore the previous workspace.

Creating a branch points it at the active branch's current HEAD. Deleting the default branch, checked-out branch, or a branch involved in a pending merge is rejected. Commits on other branches remain addressable through the commit graph even when their branch is later removed, unless the project itself is deleted.

## Three-way merge lifecycle

1. The requested target branch must be active, and the workspace must match its HEAD.
2. If the source HEAD is already an ancestor of the target, the merge reports `ALREADY_UP_TO_DATE`. If the target HEAD is an ancestor of the source HEAD, Trace restores the source snapshot and advances the target pointer (`FAST_FORWARD`); this does not create a new merge commit.
3. Otherwise, the commit graph service finds a best common ancestor by traversing first and second parents.
4. Trace compares each path in the base, source, and target manifests. Identical results and changes present on only one side are carried through. Divergent file additions, deletion/modification, binary content changes, and overlapping text edits become conflicts.
5. UTF-8 text files are merged using line-oriented LCS edit sequences. Disjoint edits are combined; equal edits are accepted once; overlapping edits are conservatively reported as conflicts. The LCS matrix is bounded to one million cells per comparison; larger changed files use a conservative whole-file edit and may conflict rather than being merged.
6. A conflict-free result is captured as a new immutable snapshot and persisted as a merge commit whose first parent is the target HEAD and second parent is the source HEAD. Only the target branch HEAD advances.

An unrelated pair of histories cannot be auto-merged and returns a conflict error. Rename detection is not implemented; merge decisions are path-based.

## Conflict resolution lifecycle

1. If a merge finds conflicts, the pending merge and per-path merge state are stored in H2. It includes the source and target branch IDs, relevant heads, base commit, requested message, conflict type, and any automatically merged file bytes.
2. The dashboard fetches pending conflict details from the conflicts endpoint. The state survives application restarts because it is persisted in the database.
3. A client submits a resolution for one conflict path using `SOURCE`, `TARGET`, or `MANUAL`. Manual content is UTF-8 text. Selecting a source/target version for a deleted file records deletion.
4. When all conflict paths are resolved, Trace verifies the branch heads and clean target workspace again, captures the final snapshot, persists a two-parent merge commit, advances the target branch, and removes the pending merge.
5. If final commit persistence fails, Trace attempts to restore the workspace to the prior target HEAD and remove the incomplete snapshot.

There is no endpoint to abort a pending merge; resolve its conflicts before checking out another branch or creating a new branch.
