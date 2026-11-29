# Telegram live acceptance sequence — Puzzles & Survival

This is a prepared checklist, not permission to deploy or execute. Do not run these commands against the live bot until the user explicitly authorizes the live test.

## Preflight

1. Confirm the existing bot identity is `@PnsSurvival_bot`; do not create a second bot.
2. In the bot's private chat, run `/status`. This checks the Telegram webhook only.
3. Run `/worker_status`. Continue only if the expected Android Worker is enabled and its last contact is fresh (reported active, within 60 seconds). A stale connection is a stop condition.
4. Run `/scenarios` and confirm the three expected built-in presets are listed.
5. The phone must be in an active unlocked session with the Worker service healthy. Do not change lock settings or accessibility permissions as part of this test.

## Staged checks

### Stage A — city inspection (no taps)

- Send `/scenario city_check`.
- Confirm the bot says the job was queued; this is not a completion signal.
- Poll `/tasks` until the job is terminal.
- Accept only `succeeded` with a city screen assertion and UI capture. If it fails, stop; do not proceed to navigation.

### Stage B — screen snapshot (no gestures)

- Send `/scenario screen_snapshot`.
- Confirm `/tasks` reports `succeeded` and a UI snapshot.
- This preset launches the selected game and captures the interface; it does not tap, swipe, or invoke Back.

### Stage C — read-only section inspections

After Stage A and B succeed, run each of these separately and inspect `/tasks` after each terminal result:

- `/scenario quests_overview` — quests and daily progress.
- `/scenario events_overview` — event stages and points.
- `/scenario heroes_overview` — hero roster.
- `/scenario world_map_overview` — visible world map data.

Each task must assert the expected screen, capture OCR, return to city, and assert city again. Stop immediately on any mismatch or ambiguous OCR match.

## Stage D — verified Shooter Camp round trip

Run only if the game is visibly on the city screen with no blocking modal.

- Send `/scenario shooter_camp_roundtrip`.
- Confirm `/tasks` reports `succeeded`, 16 executed steps, and the final city snapshot.
- Expected screen path: city → building details → city.
- Stop on any screen-guard failure. Do not retry automatically or change coordinates.

## Safety boundary

These built-in scenarios are limited to navigation and observation. They must not upgrade buildings, train troops, spend resources or premium currency, purchase items, start battles, or move units. No game-state mutation is part of acceptance.

## Stop conditions

Stop if the Worker is disabled or stale, the selected game package differs, the city assertion fails, a modal blocks classification, a scenario reports a guard failure, or the job does not reach a terminal state. Do not use `/daily`, `/set`, `/point`, or custom routines during this acceptance sequence.

## Current release boundary

This checklist does not authorize actions by itself. Deployment and device execution require explicit user authorization in the conversation.
