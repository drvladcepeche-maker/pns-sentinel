# Autonomous daily-quest execution — implementation contract

Status: engineering work in progress; this document does not claim gameplay execution is complete.

## Owner authorization — 2026-12-03

The owner explicitly authorizes ordinary in-game resource expenditure required by supported daily-quest actions. No per-action confirmation is needed for an otherwise eligible, fully observed food/wood/steel/gas cost. This does not bypass the independent worker gate: exact fresh cost, complete current balance, unique target, verified queue/march capacity, bounded one-action dispatch and post-action verification remain mandatory. Unknown or incomplete costs remain blocked. Purchases, premium currency, rare materials, consumables, speedups, combat and unrelated actions remain outside this authorization.

## Required control flow

1. Orchestrator observes the quest catalogue and current quest progress.
2. Orchestrator sends a declarative plan of intents, not Android coordinates or a fixed click macro.
3. Worker captures a fresh game state and independently classifies the screen and target.
4. Worker maps the intent to a reviewed operation adapter.
5. Worker checks the action's exact ordinary-resource cost against a fresh, verified balance.
6. Worker blocks purchases, premium currency, rare resources, speedups, healing/teleport consumables, unknown costs, ambiguous targets and unknown screens.
7. Worker executes one bounded action, captures the resulting state and verifies the expected quest-progress delta.
8. Worker reports each intent as completed, skipped or blocked with reason and evidence.
9. Orchestrator decides the next intent from the updated state. Worker never invents the next task.

## Declarative operation vocabulary

Initial allowlist:
- `start_building`
- `upgrade_building`
- `research_technology`
- `train_troops`
- `gather_resources`
- `alliance_help`
- `claim_free_reward`
- `collect_production`

An allowlisted operation is not automatically executable. It still requires a verified adapter for the current game UI, unique target, known cost, fresh resource balance, allowed screen and post-action verification. Unsupported or ambiguous intents are reported blocked; no fallback coordinate taps.

## Independent worker safety gate

`DailyQuestActionPolicy` is the first implementation slice. It is deliberately a policy gate only, not a UI executor. It rejects unknown operations, purchases, premium/rare resource use, consumables, unverified costs/balances, insufficient resources, ambiguous targets and unknown screens. Passing the gate only authorizes a reviewed UI adapter to consider the action; it does not assert that the action occurred.

## Completion criteria

The product goal is not met until each listed operation has:
- live UI recognition on Redmi 10C;
- exact target selector and bounded interaction;
- pre-action resource verification;
- post-action state and quest-progress verification;
- idempotent action receipt so uncertainty never causes duplicate dispatch;
- completed/skipped/blocked report to Orchestrator;
- tests for positive, ambiguous, insufficient-resource, purchase and premium-resource cases.

A successful reward-claim-only run is not evidence that gameplay execution works.

## Live Redmi 10C observation — 2026-12-02

The currently installed game build was inspected without executing any quest action. The daily board OCR showed:
- building upgrade: 0/1;
- hero duel: 0/3;
- technology upgrade: 0/1;
- train four troop categories: each 0/250;
- use a resource item: 0/1;
- tavern recruitment: 0/5.

The Android OCR parser now distinguishes building upgrades, technology research and troop training, and recognizes gathering and alliance-help language. Hero duel, resource-item use and tavern recruitment remain unsupported/blocked until a reviewed safe adapter and cost policy exist. In particular, the resource-item quest is not permission to consume an item, and tavern recruitment is not permission to spend currency.

A read-only inspection opened the research/building detail screen and returned to the city. No upgrade, research, training, item use, recruitment, purchase or reward claim was triggered during this inspection.

## Orchestrator planner endpoint

The development branch now exposes owner-authenticated `action: "plan_daily_quests"` in `pns-orchestrator`. It accepts a bounded array of exact-schema quest observations, validates operation labels and progress fields, and returns declarative intents from the Orchestrator planner. It does not accept UI coordinates or arbitrary worker steps.

This is the first server-side planning interface, not yet the complete autonomous loop. The Android Worker is not yet submitting its observations to this endpoint, and the returned plan is not yet being dispatched as executable task commands. That integration remains a release blocker.

## Ordinary-resource observation parser

`DailyQuestResourceParser` now extracts only explicit, text-labelled food, wood, steel and gas amounts. It rejects icon-only counters, ambiguous multiple-number rows, missing labels and incomplete snapshots. Compact K/M/B suffixes are parsed with exact integer arithmetic. The service attaches the parsed snapshot and a completeness flag to each UI evidence record.

This is evidence collection, not yet authorization to spend resources. The action executor must still capture a fresh screen immediately before an action, identify the exact cost, compare all cost fields to the fresh balance, and fail closed if any value is missing or ambiguous. No resource-spending action is enabled by this parser alone.


## Continuation update — 2026-12-03

The autonomous quest engine source was merged into the canonical Orchestrator umbrella branch through PR #38 (merge commit `dcb90e778034442a95657e8e2158826d8fe4ff46`). The Android planner now binds exact OCR task-family matches to APK catalog IDs, with unknown/held rows kept non-executable and purchase-family IDs kept distinct.

The Worker client source now advertises full game-interface capability (`read_only=false`, `bounded_claims_only=false`). The live device registry has not yet received that source change; it still reflects the currently installed APK until a replacement is installed and a fresh authenticated heartbeat updates capabilities.

The remaining gap is unchanged in substance: `plan_daily_quests` returns declarative intents, but the Android Worker does not yet dispatch the building, technology, troop-training, gathering or alliance-help adapters. Implement these from the existing matrix and APK/OCR evidence; do not treat planner output as execution or invent selectors/costs. The known building-target mismatch (Recruitment Base level 6 versus the quest's Shooter Camp level 16) remains unresolved and must block that specific action.

The owner instructed that completed test stages not be repeated. No new tests were run for this continuation.


### 2026-12-03 parser follow-up

The Worker now assigns canonical APK IDs to exact recognized quest-family titles and keeps unresolved rows non-executable. Purchase families are kept distinct (crate ID 23, Ruins Shop ID 30, Alliance Shop ID 34). The free-reward screen guard was narrowed to inspect actual visible purchase/premium controls; purchase words in unrelated quest-row titles no longer suppress a separately verified free daily-point claim. Purchase objectives themselves remain blocked by their catalog classification.

This does not complete the gameplay adapters or deploy the Orchestrator planner endpoint.

## Worker plan-handshake integration — 2026-12-03

The Android Worker now recognizes the daily_quests_autonomous scenario in its pinned scenario safety policy and advertises it in capability metadata. The PnS task contract is checked against the exact task type (execute_daily_quests_autonomous) and safety class (quest_execution). The Worker captures the live daily board, parses complete OCR progress rows, submits observations through the worker-authenticated pns-worker action plan_daily_quests, and stores the returned intents with per-quest status.

**This is planning/dispatch plumbing, not gameplay completion.** Every proposed intent is currently returned as needs_observation with an explicit reviewed_ui_adapter_not_implemented:<operation> reason. No gameplay tap, resource spend, troop dispatch, purchase, or reward claim is issued by this new scenario. Already-complete rows and Orchestrator-blocked rows retain separate statuses.

The live production pns-worker v2 source does not yet include plan_daily_quests; the GitHub feature-branch source does. Production deployment is intentionally deferred until the reviewed UI adapters and scenario integration are complete. Do not queue this autonomous scenario against the current production Worker API.

The same source update corrected the Android task-type guard for the existing read-only Shooter Camp route to inspect_shooter_camp, matching the canonical PnS task contract.

No tests were run, no APK was built or installed, no Edge Function was deployed, and no game action was executed for this update.

## Resource preflight hardening — 2026-12-03

The Redmi 10C visual cost parser now fails closed when any OCR-recognized numeric cost row in the relevant panel region has confidence below 70, when a resource icon cannot be matched unambiguously to the same-screen HUD templates, or when duplicate resource rows appear. The training/research ratio parser is limited to explicit training/research panel terms; generic descriptive text such as “Тут обучаются стрелки” is not sufficient to classify a cost panel. Both visual cost parsers require the verified 720×1650 layout.

The Worker now gates both ordinary-resource balance and cost parsing on that exact display layout. The independent DailyQuestActionPolicy also requires explicit `observedCostSnapshotComplete` and `observedBalanceSnapshotComplete` evidence, and requires positive queue/march-capacity evidence for building, research, training and gathering operations. Unknown capacity or incomplete snapshots remain non-executable. These are preflight safety improvements only: no gameplay UI adapter is enabled by this change.

## APK-backed target identity resolution — 2026-12-03

Added `DailyQuestTargetResolver` to attach target metadata only when the APK catalog ID and exact quest title support it. The known troop IDs resolve to Fighter/Rider/Shooter/Transport using the client type mapping (IDs 3/4/5/6); gathering IDs 24/25/26 resolve only to food/wood/steel; alliance-help ID 20 resolves to the help operation. The building-upgrade resolver accepts only the exact live title naming “Лагерь Стрелков” and the requested level; generic building titles and all other unverified targets remain unresolved. Technology target identity remains unresolved until the live quest provides a specific technology name. This metadata does not dispatch actions.
The target resolver additionally cross-checks each resolved troop/resource/alliance identity against the exact quest-title markers before emitting metadata. A catalog ID alone is insufficient if the returned title does not match that family.

## Durable dispatch-ledger implementation slice — 2026-12-03

A durable persistence primitive has been added to the Android source branch:
- `DailyQuestDispatchLedgerStore` reloads the receipt snapshot before each transition and requires a synchronous successful write before returning a receipt/state transition to its caller.
- `AndroidDailyQuestLedgerBackend` stores the snapshot in app-private SharedPreferences and uses synchronous `commit()`, not asynchronous `apply()`.
- Strict restore rejects malformed JSON, malformed/duplicate receipt rows, invalid states, invalid digest IDs and oversized snapshots. Read/write failures, corruption and the 256-receipt safety cap fail closed; the store never silently replaces a damaged ledger with an empty one.
- Unit tests cover process/store recreation, write failure before prepare/dispatch, corrupted snapshots, malformed rows, bounded capacity and progress-based receipt state transitions.

This is an isolated persistence primitive only. It is not yet instantiated or called by `WorkerAccessibilityService`, and no gameplay adapter calls it. Receipts now require an explicit `scope_id` (daily-board/run scope) and include it in the digest with quest ID + operation + before-progress. A new scope permits the same quest to be attempted on a later daily reset while preventing same-board replay. The durable store is deliberately not wired until a reliable scope generator is implemented from a verified board/reset identity; a guessed local date or task ID is not acceptable. The current worker still records proposed intents as `needs_observation`; no gameplay taps or resource expenditure are enabled by this work.
### Daily-board scoped idempotency — 2026-12-03

The receipt identity now includes a required nonblank `scope_id` in addition to quest ID, operation and before-progress. Tests prove that an unchanged action cannot be replayed within one board scope, while the same quest/progress can be prepared under a distinct later-board scope. The permissive legacy restore path was removed; durable snapshots use strict restore only.

The scope generator is still intentionally unimplemented. Do not use task ID (task retries must share a scope), arbitrary local device date, or an unverified reset assumption. Derive scope only after the daily-board/reset identity is established from reliable game evidence. Until then, no adapter may call the ledger or dispatch gameplay.


## Daily-board scope identity — 2026-12-03

The Redmi 10C daily-quest tab exposes an explicit `Время Сброса: HH:MM:SS` countdown. Two read-only captures showed 21:14:46 and then 21:14:13. The Worker now uses this game-provided countdown as the board-generation signal through `DailyQuestBoardScopeTracker`.

Scope rules:
- A first valid observation creates and synchronously persists a random scope token in app-private SharedPreferences.
- Consistent countdown progression retains the scope across Worker process restarts.
- A large countdown increase is only a reset candidate; a second observation must confirm the new countdown is decreasing before a new scope is issued.
- Missing/malformed timer text, corrupted storage, read/write failure, inconsistent progression or unresolved reboot state returns no scope.
- No local date, task ID, client-supplied scope, assumed reset hour or inferred timezone is used.

The Worker includes the resulting scope ID/status in the autonomous planning result. This does not yet authorize dispatch: `DailyQuestDispatchLedgerStore` remains a separate persistence primitive and is not wired into the action path. Every gameplay adapter remains unavailable until independently reviewed and connected to fresh preflight, durable receipt, bounded dispatch and postcondition verification.
