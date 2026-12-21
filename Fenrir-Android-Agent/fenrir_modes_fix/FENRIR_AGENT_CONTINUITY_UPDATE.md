# FENRIR — Chat/Agent Voice, Long-Run Agent and Notification Controls

## Implemented in this source update

### 1. One conversational voice in Chat and Agent
- `AgentPrompt.build(...)` is the shared prompt builder used by the `AgentRunner` for normal messages and phone-agent work. The shared personality now explicitly requires the same voice, vocabulary, warmth and conversational depth in both contexts.
- Agent mode is told not to become robotic, overly plain or artificially terse just because it is operating the phone.
- Detailed explanations, discussions, teaching, planning and multi-part answers may be long when useful. No fixed sentence limit is imposed by Normal mode.
- Default `AnswerLength.NORMAL` now asks the model provider for `high` verbosity. The explicit Short setting still requests low verbosity; Detailed remains high.
- Fast mode changes pace, not answer completeness or safety requirements.

### 2. No 15/150-step user-facing cutoff
- The default main agent loop uses `Int.MAX_VALUE` as an effectively unreachable integer overflow guard rather than a 150-step work budget.
- The helper behind `delegate` uses the same effectively unreachable guard. The `max_steps` parameter was removed from the exposed tool schema, and legacy model-generated `max_steps` values are ignored.
- A helper stops when it reports, the model/tool fails, the user sends a new steering instruction, or the run is cancelled/stopped. A steering instruction hands the existing run back to the main agent; it does not spawn a competing run.
- Regression tests were added for more than 150 main-agent calls and more than 15 helper tool calls. A helper interruption test now models a real steering message rather than an artificial step limit.
- The 15-step limit in `RouteRecorder` is intentionally retained: it limits the size of a stored replay route, not the number of actions a live agent can perform.

### 3. Persistent foreground notification for user-started runs
- Added `AgentForegroundService` with a persistent, ongoing notification shared with the progress notifier. It starts for user-started non-routine requests, stays visible while the run is active even when the app is in front, and is stopped on completion/cancellation.
- Notification actions: **Stop** (first), **Speak** (microphone), and **Message** (Android RemoteInput quick reply). The voice and text paths steer the active conversation/run. They only start a new follow-up if the old run has already finished.
- Stop, message and voice controls target the active conversation. The runner's single-run lock and existing tool authorization/confirmation paths remain in place.
- The foreground service is non-sticky: after process death Android will not silently restart the agent and repeat prior phone actions.

## Existing security/personality work retained in this combined archive

This package is built from the previously updated FENRIR source tree, not from the unmodified upstream baseline. It retains the earlier shared FENRIR persona/mode layering, external-content prompt boundary (including remote MCP descriptions), app-side risk/approval and screen recheck controls, single-run lock, truthful action outcome handling, and the local HMAC/Android Keystore audit ledger. The continuity changes above are layered on top; they do not replace those authorization checks.

## Platform and behavior limits

- A foreground service improves process priority and makes a user-visible, stoppable task explicit; it does **not** guarantee Android can never kill the app process. This is not a permanent daemon that remains active after a task has completed.
- Android 14+ requires the `specialUse` type, `FOREGROUND_SERVICE_SPECIAL_USE` permission and a service-level subtype property. This project declares those. Google Play reviews the declared special-use case; Play distribution still needs an appropriate declaration and approval. See Android's [foreground-service type documentation](https://developer.android.com/develop/background-work/services/foreground-services/service-types).
- Android can reject foreground-service starts from a background state outside its exemptions. The runner catches such failures and retains the normal task path, but the enhanced foreground guarantee/controls may not be available in that case. See [background-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).
- The user must allow notifications to see the persistent controls in the notification shade on Android 13+. The system may still show foreground-service status in system task controls when notification permission is denied, but the in-shade actions cannot be relied on.
- All three notification controls may be displayed differently by OEM Android skins; Stop is added first so it is prioritized when actions are collapsed. Expand the notification to see the full action set.

## Validation performed

- Parsed **58 XML files** successfully; no XML parser errors.
- Verified manifest foreground-service permissions, `specialUse` service declaration and subtype property.
- Verified microphone vector resource exists.
- Verified shared voice / long-answer prompt rules, default verbosity, default main/helper step values, removed `max_steps` schema property, and text/voice/stop wiring with source assertions.
- Added regression-test source for 151 main calls and 16 helper tool calls; updated helper steering test to stop on an actual incoming instruction.
- `bash -n gradlew` passed.

## Not verified in this environment

- `./gradlew --offline :app:testDebugUnitTest` could not begin compilation: the wrapper tried to obtain Gradle 9.9.4 from `services.gradle.org`, but DNS/network access was unavailable (`UnknownHostException`). No Android SDK environment was present. Therefore the modified Android/Kotlin test suite was **not run**, no APK was built, and no physical-device notification/service test was performed.
- No independent multi-agent runtime was available. The source was checked in separate prompt/loop, notification/lifecycle, Android manifest/platform-policy, and regression-test review passes; this is not represented as an independent multi-agent audit.
