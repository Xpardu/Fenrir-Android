# FENRIR automatic mode routing and Multi-Agent admission

## Automatic mode routing

When the saved `TaskMode` is `AUTO`, `AutomaticTaskModeSelector` classifies the current user request for the current run only. It does not persistently change Settings.

- A task-specific match selects exactly one work mode and uses `PersonalityMode.NORMAL` for that run.
- If no task-specific match exists, intent phrases can select Jarvis, Ultron, Dark Fenrir or Tactical; otherwise the saved personality remains active.
- If the user manually selects a work mode, that mode remains pinned and automatic routing does not override it.
- Safety, confirmation, permissions and privacy policy are outside mode selection and cannot be relaxed by a mode.

## Automatic Multi-Agent admission

`MultiAgentAutoPolicy` is a conservative gate for a future planner/worker integration. It only returns a positive decision when:

1. An isolated workspace runtime is available.
2. The planner estimates at least two independent workstreams.
3. The per-run task cap is not exceeded.
4. The request provides a large-task signal, unless at least three independent workstreams exist.

The existing `MultiAgentCoordinator` enforces conflict-free file ownership and bounded parallelism once supplied with a real worker. This Android project does not yet have an isolated model-backed file-editing worker connected to that coordinator; therefore the policy and coordinator must not be represented as live autonomous multi-agent execution until that integration is completed and tested.
