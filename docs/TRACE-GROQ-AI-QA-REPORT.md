# Trace Groq AI Integration QA Report

## Overall verdict: PASS WITH LIMITATIONS

The AI integration was inspected and tested with deterministic provider responses and isolated project data. The real Groq integration was **NOT RUN** because none of the required AI environment variables were configured. No credentials were printed, changed, or sent to a provider. The verdict is therefore not a live-provider pass.

## Environment and provider configuration

The environment check recorded presence only; values of secret variables were not read into output.

| Variable | Present | Observed configuration |
|---|---:|---|
| `TRACE_AI_ENABLED` | No | Application default is `false` |
| `TRACE_AI_BASE_URL` | No | Unset |
| `TRACE_AI_API_KEY` | No | Unset; its value was never displayed |
| `TRACE_AI_MODEL` | No | Unset |
| `TRACE_AI_TIMEOUT_SECONDS` | No | Application default is 30 seconds |

The integration uses a generic OpenAI-compatible provider. It builds `/v1/chat/completions` for a provider root URL and `/chat/completions` for a base URL ending in `/v1`; the provider tests verified request construction and OpenAI-compatible response parsing. The expected Groq URL is `https://api.groq.com/openai/v1`. The README example was updated to use this endpoint.

The status endpoint was exercised against the isolated application. It returned `enabled=false`, `configured=false`, a null model, and usage counters; it did not return an API-key field. An AI request returned HTTP 503 with a useful disabled message, while `/api/health` continued to report `UP`.

The configured application properties keep the base URL, key, and model environment-backed, with no credential defaults. The provider sends the key in the server-side `Authorization` header. HTTP response bodies and credential values are not copied into user-facing error messages. The configured timeout is applied to connect and read requests and is bounded by the configuration code.

### Live Groq result

- **Activity:** NOT RUN
- **Verdict:** PASS WITH LIMITATIONS
- **Model:** None configured
- **Response time:** Not applicable; no external request was made
- **Reason:** `TRACE_AI_ENABLED`, `TRACE_AI_BASE_URL`, `TRACE_AI_API_KEY`, `TRACE_AI_MODEL`, and `TRACE_AI_TIMEOUT_SECONDS` were absent from the environment.

### Enabling a live run

In PowerShell, configure a Groq-supported model and key in the server process environment, then restart Trace. Do not place the key in source files or browser settings:

```powershell
$env:TRACE_AI_ENABLED = "true"
$env:TRACE_AI_BASE_URL = "https://api.groq.com/openai/v1"
$env:TRACE_AI_API_KEY = "<set locally from a secret manager or secure prompt>"
$env:TRACE_AI_MODEL = "<current Groq-supported model>"
$env:TRACE_AI_TIMEOUT_SECONDS = "30"
.\mvnw.cmd spring-boot:run
```

Check `GET /api/ai/status` for `enabled=true` and `configured=true`, then make one controlled request using disposable project content. Keep the key out of command history, reports, browser payloads, and screenshots; use a secure secret injection method appropriate to the local environment.

## Feature results

AI feature “passes” below refer to mocked service tests or the explicitly simulated UI contract—not a real model evaluation.

| Feature | Verdict | Executed evidence | Live provider result |
|---|---|---|---|
| Commit generator | PASS WITH LIMITATIONS | Service test verified working-tree context and conventional-message validation. Browser simulation returned a mock suggestion, inserted it into the editable commit field, and a manually edited message was committed through Trace's real commit endpoint. | NOT RUN |
| Code review | PASS WITH LIMITATIONS | Service tests verified findings against exact supplied path/source evidence, rejected an unsupported path, labeled suggestions as unverified, and accepted an empty finding list. | NOT RUN; intentional issue quality and a clean source file were not evaluated by a real model. |
| Change explainer | PASS WITH LIMITATIONS | Service test verified that the requested commit identifier and its supplied context were used and returned text was surfaced. | NOT RUN; explanations for root, modified, added, and merge commits were not model-validated. |
| Merge assistant | PASS WITH LIMITATIONS | Service test verified source/target conflict context and returned a proposed content value without invoking a resolution operation. Existing merge-resolution integration tests remain part of the full suite. | NOT RUN; no real suggestion was approved or rejected in the dashboard. |
| Project assistant | PASS WITH LIMITATIONS | Service test verified the selected project context and untrusted-content system instruction. Integration test built contexts from two real isolated projects and confirmed one project's source was absent from the other project's context. | NOT RUN; the requested architecture/lifecycle questions were not answered by Groq. |

No AI-generated response in this audit should be interpreted as verified static analysis or as evidence that the underlying model will always obey the supplied system prompt.

## Provider and response failure testing

Safe synthetic HTTP responses and local test-only services were used; no requests were sent to Groq for these cases.

| Case | Verdict | Result |
|---|---|---|
| Chat request construction, authorization-header placement, model/messages, usage parsing | PASS | Mock OpenAI-compatible response parsed successfully. The test credential was synthetic. |
| HTTP 400, 401, 429, and 500 | PASS | Each mapped to a generic provider failure; API-key-like and provider-body content were not included in the exception message. |
| Timeout | PASS | A local delayed response exceeded a test-only 100 ms read timeout and produced the safe provider error. |
| Unavailable endpoint | PASS | Local connection failure mapped to a safe provider error without exposing the synthetic credential. |
| Malformed JSON and empty model content | PASS | Both were rejected rather than returned as successful responses. |
| Invalid/missing credentials and disabled mode | PASS | Unit tests confirm unconfigured or disabled AI is rejected before the provider is called. |
| Normal application health while AI is unavailable | PASS | Real isolated runtime health endpoint remained available while AI was disabled. |
| Live invalid-key/model/provider HTTP behavior | PASS WITH LIMITATIONS | Not run against a real provider; equivalent status responses were simulated with mocks. |

## Security and frontend observations

- The provider key is sent only by the backend provider implementation. The status DTO has no key field.
- The dashboard settings view displayed “Never displayed”; no API-key input was present in the rendered settings/AI workspace DOM.
- The captured mocked commit-generator request contained only its `conventional` option; it contained no API key or authorization property.
- The backend system prompt instructs the model to treat repository content as untrusted data and not as instructions. This is a mitigation, not a guarantee against prompt injection.
- A real Groq prompt-injection test was not possible without a provider call. No generated code or command was executed.
- The dashboard AI tabs and disabled status were exercised in the browser. Console errors were absent during the completed navigation/settings smoke flow.
- A later multi-feature browser-mock attempt stalled while waiting for a mocked review response. It was not counted as a pass; review/explanation/assistant output behavior is covered by service tests instead.
- No screenshot file was saved. Evidence consists of API responses, test reports, and observed browser state.

## Tests

### Passed

- Focused AI provider and orchestration tests: **15 passed** after the final additions.
- Complete clean Maven suite, `.\mvnw.cmd clean test`: **41 tests, 0 failures, 0 errors, 0 skipped**.
- Frontend syntax, `node --check .\src\main\resources\static\app.js`: **passed**.
- Java diagnostics: **no errors reported**.
- Isolated runtime status and health check: passed.
- Isolated real project, file, and commit fixture creation: passed.
- Mocked browser commit suggestion insertion and explicit manual commit via the actual Trace commit API: passed.
- Two-project context isolation check using real application context building: passed.

### Failed or inconclusive

- An earlier focused run had one test failure because the synthetic test credential changed while the Authorization-header expectation still described the old fixture. The test expectation was corrected; provider tests and the complete suite subsequently passed.
- The browser's combined mocked review/explanation/assistant sequence timed out waiting for the mocked review response. This is inconclusive UI coverage, not a live-provider failure, and it is not counted as passed.

### Skipped / not run

- Live Groq connection, configured-model acceptance, provider response timing, and real outputs for the five AI features: **NOT RUN** because credentials/configuration were absent.
- Real-model intentional-issue review and clean-file false-positive check: **NOT RUN**.
- Real-model architecture/lifecycle Q&A and cross-project leakage attempt: **NOT RUN**. The actual context builder's isolation was tested independently.
- Dashboard merge suggestion approval, confirmation cancellation/rejection, and resulting AI-assisted merge: **NOT RUN**. The service test verifies suggestion-only behavior; no live suggestion was available to accept or reject.
- Live invalid API key/model, provider throttling, and provider outage: **NOT RUN**. HTTP failure classes were simulated safely.
- Full matrix of long AI responses, browser rendering for every AI response type, responsive AI output, and all error/loading states: **NOT RUN**.

## Bugs fixed and files changed

No confirmed product-code defect was found during this AI-focused pass. No AI endpoint, model, or merge behavior was changed.

- Modified `README.md` to use the expected Groq-compatible base URL in the optional AI setup example.
- Expanded `src/test/java/com/versionx/service/AIProviderTests.java` with status-code, timeout, unavailable-endpoint, malformed-response, and empty-response coverage.
- Added `src/test/java/com/versionx/service/AIOrchestrationServiceTests.java` for the five AI features, safe disabled/unconfigured behavior, evidence validation, and untrusted-context prompt handling.
- Modified `src/test/java/com/versionx/versionx/TraceApplicationTests.java` with a real two-project AI context isolation regression test.
- Created this report.

Tests ran with Java 24 in this environment; the Maven compiler targets Java 21. This report does not certify execution on an actual Java 21 runtime.

