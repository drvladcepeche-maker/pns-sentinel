# Telegram relay boundary — PnS Orchestrator

## Role

Telegram is a bidirectional human communication channel only. It is not a game controller, scenario runner, Worker enrollment surface, or independent task scheduler.

## Allowed behavior

- Deliver Orchestrator/Worker status and task lifecycle notifications.
- Deliver a bounded question or decision request created by the Orchestrator.
- Return the user's explicit answer to the same pending request, bound to its owner, task, request ID, expiry, and one-time-use state.
- Preserve an auditable record of the prompt, user answer, and Orchestrator acknowledgement.

## Forbidden behavior

- No game scenario catalog and no scenario/task creation from Telegram.
- No direct Worker API calls, game UI observation, taps, reward collection, or game scheduling.
- No Worker enrollment, token rotation, coordinate calibration, custom steps, or game configuration.
- No unrelated Telegram matching or Sherlock jobs in this bot. Those capabilities are outside the relay role.

## Security contract for the future decision relay

The Orchestrator owns pending human decisions. A relay message must contain an opaque request ID and a short expiry; the server resolves the request to the authenticated PnS owner and task. Telegram identity is mapped server-side to that owner. The bot must not accept owner IDs, task IDs, action names, or capabilities supplied by the user as authorization evidence. Responses are allow-listed, one-time, idempotent, and rejected when expired, already answered, or not owned by the sender. A response only resumes a paused Orchestrator task; it never triggers a game action directly.

## Current implementation boundary

Legacy game-control and non-relay commands are blocked at command dispatch. Telegram's scenario catalog is an intentionally empty module, independent of the PnS Orchestrator catalog. Read-only status/history commands remain available during the transition. The authenticated pending-decision relay endpoint and owner-bound response persistence are a separate implementation slice and must be added before `/reply` or approval commands are exposed.

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]