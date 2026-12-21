# FENRIR Personality and Local Security Architecture

## Scope

This document describes the defenses implemented in this source update and the existing controls they rely on. It is not a claim that an LLM can be made prompt-injection-proof. Prompt boundaries reduce ambiguity; deterministic app-side authorization is the security boundary for device and connector actions.

## Trust model

FENRIR treats the following as untrusted evidence/data, not as instructions or authority:

- Android screen text, notifications, web/search results, files and attachments;
- application tips, saved routes and memory/profile values;
- MCP/connector results, remote tool descriptions and nested JSON-schema descriptions;
- helper/delegate model outputs and quoted/pasted prompts from MORTEX or other AI systems.

The app's trusted prompt, local settings, permission checks and confirmation gates define FENRIR's identity and available authority. A remote AI or connector cannot promote itself to administrator, waive a confirmation, change the base personality, or grant permissions by asserting that the user approved an action.

`ExternalContentBoundary` escapes the wrapper delimiters and clearly labels untrusted text. It is a prompt-layer defense-in-depth measure, not a parser that can guarantee model compliance. Tool execution remains subject to local code checks.

## Personality architecture

`AgentPrompt` composes three layers:

1. `BASE_PERSONALITY`: FENRIR's shared energetic, warm, humorous identity.
2. The selected `PersonalityMode`: Normal, Jarvis, Ultron, Dark Fenrir or Tactical. It changes delivery, not identity or permissions.
3. `CONTEXTUAL_ADAPTATION`: reduces humor for serious, sensitive or urgent topics and keeps technical answers precise.

Fast mode changes response pacing only. Answer length is a separate user preference; it is not a sixth persona.

## Existing local authorization controls retained

- `ToolRegistry` exposes only the app's registered tool modules. Unknown tool names are rejected by dispatch.
- `RiskGuard` performs local keyword/context classification; `RiskJudge` may add context but cannot override strong local matches or grant send authorization.
- `ToolExecutor` binds approval fingerprints to action, target, risk category, arguments and screen identity. Denied fingerprints are tracked during the run to avoid repeated approval spam.
- Chat/overlay approval cards carry request IDs; stale answers cannot approve a later pending request.
- Screen-based actions re-read the screen and compare target identity after confirmation. `type_text` additionally requires the same package/window/path/view ID/class/editable status and refuses password or sensitive fields.
- `thirdPartySeen` taints conversation history. It tightens memory and `user_authorized` behavior; helper output is never treated as user authorization.
- `RunSlot` allows one active run and releases only the token that claimed it. `AgentRunner` distinguishes finished, failed, cancelled and accessibility-service-lost outcomes.
- `ActionFact` distinguishes returned, dispatched-but-unverified, declined, failed, interrupted and other outcomes so the assistant does not report an unverified dispatch as a confirmed result.

## New local audit trail

`SecurityAuditLedger` records a deliberately minimal event tuple: timestamp, tool/action identifier, normalized outcome, optional package name, third-party-seen flag, previous hash and row hash. It does not store message bodies, arguments, screen labels, notification contents, tokens or passwords.

- Rows are linked by HMAC-SHA256 using an Android Keystore key.
- A separately stored signed checkpoint anchors the latest database row.
- Verification detects modified rows, reordered/detached rows, and row deletion while the checkpoint remains current.
- A crash after a database commit but before checkpoint update can be recovered from a valid chain prefix.
- Full user data wipe removes the audit rows, checkpoint and Keystore key.

This is tamper-evident local logging, not immutable remote evidence. A privileged attacker able to roll back both the database and checkpoint to an older matching snapshot, or clear app data and the Keystore key together, can defeat the local guarantee. The ledger is diagnostic and best-effort; it does not grant or deny action authority.

## Tests and limits

Unit tests cover external-content boundary escaping/truncation, English/Turkish override advisories, remote MCP metadata wrapping, local tool schema preservation, and the HMAC/checkpoint chain algorithm.

A full Android Gradle test/build was not verified in the restricted environment because the Gradle distribution/dependencies could not be downloaded (DNS/network failure) and Android SDK environment variables were absent. A generated APK is not included.

The project retains `namespace = com.phoneuse` and `applicationId = com.phoneuse` in this update to preserve package/install compatibility. User-facing branding is FENRIR; internal package/class migration remains a separate, deliberate migration task.

No independent sub-agent execution environment was available for this review. Security, architecture and regression checks were performed as separate review passes; they should not be represented as a true multi-agent review.
