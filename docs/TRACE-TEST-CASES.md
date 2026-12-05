# Trace QA Test Cases

This matrix records checks actually executed during the Trace QA audit. “Passed” means the check was run and its stated result was observed; “Not run” and “Partially exercised” are not passes.

## Automated checks

| ID | Scope | Execution | Expected result | Observed result |
|---|---|---|---|---|
| AUTO-01 | Backend regression suite | `.\mvnw.cmd clean test` | Tests complete without failures or errors | Passed: 28 tests, 0 failures, 0 errors, 0 skipped |
| AUTO-02 | JavaScript syntax | `node --check .\src\main\resources\static\app.js` | JavaScript parses successfully | Passed |
| AUTO-03 | Project, request validation, and response behavior | Spring Boot integration tests | Project operations and invalid requests follow the API contract | Passed in the integration suite |
| AUTO-04 | File content and hashing | Spring Boot integration tests | Empty, Unicode, and large UTF-8 content is preserved; content hashes and sizes match | Passed, including added regression coverage |
| AUTO-05 | Concurrent commits | Spring Boot integration tests | Concurrent commits have unique IDs and valid parent references | Passed, including added regression coverage |
| AUTO-06 | Snapshot integrity and historical operations | Spring Boot integration tests | Snapshot hashing/immutability, restore, compare, and history behavior remain consistent | Passed |
| AUTO-07 | Branches, graph, and merge engine | Spring Boot integration tests | Branch isolation, parent links, merge results, and supported conflict cases are correct | Passed |
| AUTO-08 | AI provider behavior without credentials | Isolated provider tests and runtime status request | AI-disabled operation remains available without exposing an API-key field | Passed; provider tests used mocks, and runtime status omitted `apiKey` |

The final automated suite consisted of 3 AI provider tests, 4 merger tests, and 21 application integration tests.

## Isolated runtime and browser checks

All runtime checks used disposable project data, a dedicated H2 database under `target/trace-qa-persistence/`, and dedicated workspace and snapshot directories under `target/`. Existing repository `data/` and `workspace/` contents were not used or modified.

| ID | Scope | Execution | Expected result | Observed result |
|---|---|---|---|---|
| RUN-01 | Application startup and static frontend | Started Spring Boot on an isolated port; opened the local app in a browser | Server starts and serves the dashboard | Passed |
| RUN-02 | Default network binding | Inspected the running server socket | Unauthenticated local application listens on loopback by default | Passed after setting `server.address=127.0.0.1`; socket was bound to `127.0.0.1` |
| RUN-03 | Project, file, commit, and branch workflow | Browser and real API requests | Create a project and Unicode file, commit it, create a branch, and observe branch state | Passed |
| RUN-04 | Branch isolation and dirty-editor checkout protection | Browser workflow at a compact viewport | Divergent branch contents remain separate; cancelling a discard prompt preserves the current branch/editor state | Passed |
| RUN-05 | Merge conflict and resolution | Browser workflow using actual merge APIs | An overlapping edit is reported as a conflict and can be resolved manually | Passed; resulting merge had two parents |
| RUN-06 | Pending merge recovery | Created a real pending conflict, stopped and restarted the application against the same isolated H2/workspace/storage, then queried and resolved through the API | Conflict metadata survives process restart and can complete through the normal resolution flow | Passed; one unresolved conflict recovered, manual resolution completed, merge commit created, and final content matched |
| RUN-07 | Commit graph and comparison view | Browser workflow | Graph shows commit/merge relationships; compare view shows expected file change and textual diff | Passed for the exercised scenario |
| RUN-08 | Persistent database and filesystem state | Created isolated project/file/commit, restarted app, and read the records/content | Project, history, and file content remain available after restart | Passed |
| RUN-09 | Responsive navigation | Browser at a 748×376 viewport | Navigation remains usable on a compact viewport | Passed for the tested drawer/navigation flow |
| RUN-10 | API-key response shape | Runtime AI status request with AI disabled | Status response does not return an API-key property | Passed |

## Not run or only partially exercised

| ID | Scope | Reason / limitation |
|---|---|---|
| LIMIT-01 | Runtime on Java 21 | The available runtime was Java 24. Maven compilation targets Java 21 with `--release 21`, but execution on an actual JDK 21 was not available. |
| LIMIT-02 | Live Groq/OpenAI-compatible provider call | Not run: AI was disabled and provider credentials/configuration were not present. No credentials were requested or exposed. |
| LIMIT-03 | Symlink attacks and filesystem fault injection | Not directly fault-injected. Path protections and cleanup/rollback code were inspected, but this is not equivalent to executing those failure scenarios. |
| LIMIT-04 | Every frontend interaction and every endpoint in every error condition | The automated suite, browser workflows, and code review cover the principal flows, but this audit did not execute an exhaustive combinatorial matrix of all UI and API error states. |
| LIMIT-05 | Access through a network proxy or tunnel | Not exercised. The embedded server is hard-bound to loopback, but a separately configured proxy or tunnel could expose the unauthenticated APIs and is unsupported. |

