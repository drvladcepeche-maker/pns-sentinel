# Daily quests worker — implementation checkpoint

Branch: `feat/pns-daily-quests-worker-0.1`

## Verified baseline

- Android worker polls the PnS queue and executes only fixed, named, read-only scenarios.
- Server task contract accepts only `safety_class: read_only` and exact catalog presets.
- Quest screen classifier exists, but it only classifies the screen; it does not parse quest rows or progress.
- OCR evidence is currently text/labels metadata; no retained screenshot is uploaded.
- Therefore the current system is an observation worker, not an autonomous daily-quest executor.

## Work in this branch

- Added a conservative, pure Kotlin daily-quest decision layer.
- The layer is advisory only. It cannot dispatch taps or claim completion.
- It refuses ambiguous targets, purchase/monetization context, and potential premium/rare-resource context.
- Unit tests cover positive candidate detection and fail-closed cases.
- CI must run on `feat/**` branches so this feature is actually validated.

## Required before gameplay execution

1. Define a separate action safety class and server-side allowlist. Do not weaken read-only v1.
2. Add task types and a reviewed daily-quest scenario to the orchestrator contract.
3. Parse quest rows, completion state, exact target bounds, and free-vs-paid reward semantics.
4. Implement idempotent action receipts and post-action verification. Unknown state must stop, not retry.
5. Capture durable, privacy-minimized evidence sufficient to verify screen transitions and claims.
6. Run unit, integration, CI, APK and real Redmi 10C tests.
7. Only after all gates pass, enable the daily-quest action route. Never deploy schema or functions from this branch directly to production.

## Current status

Not production-ready. No gameplay action is authorized by this advisory planner.
