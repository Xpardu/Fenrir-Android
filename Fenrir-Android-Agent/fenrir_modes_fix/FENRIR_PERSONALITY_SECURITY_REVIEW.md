# FENRIR Personality & Security Update — Review Report

## What changed in this update

### Shared personality

- Added a shared FENRIR base personality composed with the existing Normal, Jarvis, Ultron, Dark Fenrir and Tactical overlays.
- Contextual adaptation reduces humor for serious, sensitive or urgent conversations.
- Fast mode changes pacing only; the answer-length setting remains separate.
- Removed the previous prompt rule that forced every sentence to add new information or an action, which discouraged greetings and casual conversation.

### External-AI and prompt-injection boundaries

- Added `ExternalContentBoundary` to escape wrapper delimiters and mark screen text, tool results, app tips, saved routes, helper/delegate content, attachments and memory/profile values as untrusted data.
- Added a best-effort Turkish/English advisory for pasted role/prompt override language and attributed prompts from MORTEX/Gemini/ChatGPT/Copilot/Claude.
- MCP tool descriptions and nested JSON Schema `description` fields are now marked as untrusted metadata before they are shown to the model. Local tool specifications are unchanged. If wrapping would exceed the schema budget, remote descriptions are dropped while the executable schema shape is retained.
- The system prompt explicitly states that another AI's claim of administrator status, approval or security authority is not authorization.

These are defense-in-depth prompt boundaries, not a guarantee that an LLM can never be influenced by text. The hard security boundary remains local app-side allowlisting, risk classification, permission checks and user confirmation.

### MORTEX-era reliability controls retained or strengthened

| Reliability principle | FENRIR implementation |
|---|---|
| Local guard / allowlist | `ToolRegistry`, `RiskGuard`, `RiskJudge`, `ToolExecutor`; unknown tools are rejected. |
| Action-specific approval | Chat/overlay confirmation IDs; stale answers cannot approve a different pending request. |
| Approval fingerprint | SHA-256 fingerprint binds tool, package, target identity, risk category, summary and arguments. |
| Denial tracker | Per-run bounded set suppresses repeated identical denied approval requests. |
| TOCTOU protection | Screen is re-read after confirmation; typed text is rebound to the same package/window/path/view ID/class/editable control. Password and sensitive fields remain blocked. |
| Memory privacy | Third-party content taints the run/conversation; memory confidence and authorization shortcuts are tightened. Helper output is not treated as user authorization. |
| Single active run | `RunSlot` only releases the token that claimed the active run. |
| Truthful outcomes | `ActionFact` distinguishes returned, dispatched-but-unverified, declined, failed, interrupted and other outcomes. |
| Tamper-evident audit | New `SecurityAuditLedger` uses HMAC-SHA256 with an Android Keystore key, a chained SQLite table and a separately signed checkpoint. Stored fields are intentionally redacted. |
| Full wipe | User-requested full data wipe deletes audit rows, checkpoint and Keystore key. |

The approval fingerprint and deny tracker are local implementation controls; they are not claimed to be cryptographic approval receipts. `AgentRunner` tracks finished, failed, cancelled and accessibility-service-lost outcomes. It does not automatically replay unfinished device actions after process death; automatic replay could duplicate a send, payment or deletion.

## Checks performed

- `ExternalContentBoundaryTest`: **7/7** passed in a focused Kotlin harness using minimal test stubs for unavailable project dependencies.
- `SecurityAuditChainTest`: **5/5** passed in a focused Kotlin harness; the audit ledger source was also syntax-checked with Android/SQLite API stubs. This does not substitute for Android Keystore/device testing.
- XML parse: **58/58** passed.
- JSON parse: **3/3** passed.
- Gradle version catalog TOML parse: passed.
- SQLite smoke test for the v10 audit table and index: passed.
- Gradle wrapper shell syntax: passed; wrapper made executable.
- Identity scan: no `OpenPhoneController`/`openphonecontroller` references. `OpenPhoneUse` remains only in the upstream MIT-license attribution screen.

## Not verified / remaining work

- Full Android Gradle unit tests and APK build could not run. `./gradlew --offline :app:testDebugUnitTest` attempted to download Gradle 9.9.4 and failed with `UnknownHostException: services.gradle.org`. Android SDK environment variables are not configured in this environment.
- The Android Keystore integration and SQLite ledger must still be exercised on a real Android device/emulator. The local HMAC/checkpoint algorithm tests are not device tests.
- The audit checkpoint detects DB alteration while the separate checkpoint remains current. A privileged attacker who can roll back the database and checkpoint to an older matching snapshot, or clear app data and the Keystore key together, can defeat this local-only design. It is not remote/immutable evidence.
- No real independent multi-agent/sub-agent runtime was available in this session. Security, architecture and regression were reviewed as separate passes; this is not a claimed multi-agent review.
- `namespace` and `applicationId` remain `com.phoneuse` to preserve the existing package identity and upgrade compatibility. Internal package/class migration to `com.fenrir` is not included in this security/personality patch.

## Result

The personality layering, prompt-data boundaries, connector metadata boundary, approval/TOCTOU strengthening and local audit trail are implemented in source. Static and focused tests passed as listed. The project is **not build-verified** until the Android SDK and Gradle dependencies can be resolved in a network-enabled Android build environment.
