# PnS daily-quest scenario matrix and execution design

Date: 2026-12-02  
Status: research-backed design; UI adapters remain unimplemented unless explicitly marked verified.  
Target: Redmi 10C (220333QNY, Android 13), game package `com.global.ztmslg`.

## Owner authorization — 2026-12-03

The owner explicitly authorizes ordinary in-game resource expenditure required by supported daily-quest actions. This removes the need to request a separate approval for each otherwise eligible food/wood/steel/gas cost. It is not a blanket authorization to spend without bounds: every action still requires a fresh, complete, exact cost snapshot; a complete current balance; a unique target; verified queue/march capacity; one bounded dispatch; and post-action verification. Unknown, partial, ambiguous or unaffordable costs remain blocked. Purchases, premium currency, rare materials, consumables, speedups, combat and unrelated actions remain outside this authorization.

## Authority and evidence hierarchy

1. **Live Redmi 10C board and post-action progress** are authoritative for the quests currently issued to this account.
2. **APK-derived quest catalog** is a static pool of 35 quest types. It supplies IDs, goal values, guide IDs and minimum castle levels, but does not establish which quests the server issued today or their current progress.
3. **Extracted Unity TextAsset lexicon and OCR corpus** support text normalization and candidate matching. Fuzzy matches are not canonical mappings and do not authorize actions.
4. **Player guides/community sources** provide navigation and strategy hypotheses only. They do not prove current UI labels, prices or game mechanics.
5. **IL2CPP/Lua/JuFeng static research** is read-only reverse-engineering context. The recovered module/command pairs are not a supported game API. Do not dispatch reconstructed game commands, bypass game protections, or infer semantics from numeric IDs.

The current production Orchestrator v8 and Worker Edge Function v2 are deployed. Production `daily_quests` is still a fixed navigation + bounded free-reward-claim scenario. The feature-branch `plan_daily_quests` work is not deployed. The Android feature branch parses observations and records declarative plans, but does not yet dispatch gameplay adapters.

## APK quest-pool inventory

The following 35 quest types were recovered from the client configuration on 2026-11-29. The pool is filtered by server/account state, castle level and other conditions; it is not today's live task list.

| ID | Quest condition | Goal | Guide ID | Current policy / scenario class |
|---:|---|---:|---|---|
| 1 | Upgrade a building | 1 | `781_0` | Candidate: ordinary-resource upgrade only after exact target, queue, cost and balance checks |
| 2 | Upgrade technology | 1 | `31_0` | Candidate: ordinary-resource research only after exact cost and queue checks |
| 3 | Train troop type 1 | 250 | `33_1020` | Candidate: exact troop class/quantity and ordinary-resource cost required |
| 4 | Train troop type 3 | 250 | `33_1021` | Candidate: exact troop class/quantity and ordinary-resource cost required |
| 5 | Train troop type 2 | 250 | `33_1022` | Candidate: exact troop class/quantity and ordinary-resource cost required |
| 6 | Train troop type 4 | 250 | `33_1023` | Candidate: exact troop class/quantity and ordinary-resource cost required |
| 8 | Use speedups for 180 minutes | 180 | — | Block: speedup/consumable use is forbidden |
| 9 | Use one resource item | 1 | `32_1` | Block: consumable use is forbidden |
| 10 | Recruit in Noah's Tavern | 5 | `51_0` | Hold: inspect exact currency/items; do not recruit if paid, premium or rare-item cost is involved |
| 11 | Praise a player in Power Ranking | 1 | `35_0` | Candidate social action only after exact free control and no consequential side effect are verified |
| 12 | Upgrade a hero | 3 | `52_0` | Hold: item/rare-resource cost and exact upgrade semantics are unverified |
| 13 | Upgrade a chip | 1 | `105_0` | Hold: exact item/material cost is unverified |
| 14 | Participate in Ruins Trial | 1 | `38_0` | Block: combat/event participation is outside the approved action set |
| 15 | Defeat Zombie Lair | 1 | `7_0` | Block: combat and troop dispatch are not part of the approved safe loop |
| 17 | Use 20 stamina | 20 | `7_0` | Block: consumes action resource |
| 18 | Use 20 Action Points | 20 | `54_0` | Block: consumes action resource |
| 19 | Claim supplies from Supply Warehouse | 5 | `53_0` | Hold: verify that each claim is genuinely free and does not exchange currency/items |
| 20 | Help allies 10 times | 10 | `39_0` | Candidate: one visible help action at a time, after confirming no cost |
| 21 | Donate to Alliance Technology 10 times | 10 | `29_0` | Hold: donation resource and exact cost must be identified; no automatic donation yet |
| 23 | Buy one crate | 1 | `103_0` | Block: purchase |
| 24 | Gather resource type 1 | 30,000 | — | Candidate: food gathering; safe resource node and march state required |
| 25 | Gather resource type 2 | 30,000 | — | Candidate: wood gathering; safe resource node and march state required |
| 26 | Gather resource type 4 | 6,000 | — | Candidate: steel gathering; safe resource node and march state required |
| 27 | Gather resource type 5 | 1,500 | — | Hold: resource-type-to-HUD mapping is not confirmed; do not assume it is gas/fuel |
| 28 | Upgrade equipment | 1 | `104_0` | Hold: exact material/rare-resource cost is unverified |
| 29 | Stimulate resource-building production | 1 | `778_1017` | Hold/UNKNOWN: do not misclassify as collecting ready production; stimulation may consume an item |
| 30 | Buy in Ruins Shop | 1 | `91_0` | Block: shop purchase |
| 31 | Unresolved client description | — | `92_0` | Block: no target/goal in the client catalog; require live server description |
| 32 | Participate in Hero Duel | 3 | `24_0` | Block: combat/event participation |
| 33 | Upgrade a module | 1 | `106_0` | Hold: exact material/rare-resource cost is unverified |
| 34 | Buy in Alliance Shop | 1 | `107_0` | Block: shop purchase |
| 35 | Participate in Main Challenge | 1 | `108_0` | Block: challenge/combat semantics and costs are unverified |
| 36 | Biomodifier research | 1 | `122_0` | Hold: special materials and exact costs unverified |
| 37 | Create Nano Weapon | 1 | `121_0` | Hold: special materials and exact costs unverified |
| 38 | Training Simulation | 10 | `778_1028` | Hold: event/item cost and mechanics unverified |

### Live board observed on Redmi 10C (2026-12-02)

The account's current daily board showed:

- Building upgrade 0/1
- Hero Duel 0/3
- Technology upgrade 0/1
- Train Fighter 0/250
- Train Rider 0/250
- Train Shooter 0/250
- Train Transport 0/250
- Use resource item 0/1
- Noah's Tavern recruitment 0/5
- Buy crate 0/1
- Gather food 0/30,000
- Gather wood 0/30,000
- Stimulate resource-building production 0/1
- Purchases in Ruins / Rare-Earth / Alliance shops
- Participate in Main Challenge 0/1
- Use speedups for 180 minutes 0/180

The board showed 10 daily points at the time of inspection. HUD counters were icon-only (food 26.2K, wood 632K, steel 450K, gas 176K, diamonds 3,242); these are visual observations, not accepted complete resource evidence.

## Execution state machine

Every daily run must execute this loop, not merely collect currently completed rewards:

1. **Normalize and observe** — launch/reconnect safely, classify the current screen, return to city only through the reviewed `ensure_city` path, open Quests, select the Daily tab, and capture a fresh board.
2. **Extract all rows** — preserve exact OCR title, current/required progress, reward points, visible CTA and row position. Reject incomplete/ambiguous fractions and duplicate identities.
3. **Resolve identity** — match to a canonical quest ID only when text and numeric goal agree. Keep candidate/fuzzy matches as candidates; never let fuzzy similarity select an action.
4. **Orchestrator planning** — submit the complete observation set. Orchestrator returns declarative intents with operation, target, expected progress and disposition. The Worker never treats a proposed intent as authorization.
5. **Select one actionable quest** — prioritize supported low-risk operations and reuse ongoing queues/marches where verified. Keep forbidden/unknown rows visible in the report rather than silently dropping them.
6. **Preflight on device** — recapture the exact destination screen; identify one unique target; inspect exact action cost and queue state; parse fresh complete balances for food, wood, steel and gas; reject premium currency, rare resources, items, speedups, purchases, combat and ambiguous targets.
7. **Dispatch one action** — only through a reviewed UI adapter using fresh OCR/accessibility target geometry. No fixed coordinates copied across screens/resolutions. Record a unique dispatch receipt before proceeding.
8. **Verify** — capture a new screen and reparse the same quest. Require a progress delta or a clearly verified queue/march state. If the result is uncertain, do not replay the action.
9. **Replan** — send the new observations to Orchestrator and continue until no approved action remains, the quest board is complete, or a real blocker is reached.
10. **Claim rewards last** — only after the quest's progress is independently confirmed complete and the reward control is uniquely identified as free. Verify the row/reward disappears or points change.
11. **Report** — send per-quest status, before/after progress, action receipt, evidence references, block reason and final board snapshot.

A successful task status means the worker completed the orchestration protocol; it must not imply that all daily quests were completed. Report `completed`, `in_progress`, `blocked_by_policy`, `unsupported`, `needs_observation`, and `failed` per quest.

## Adapter requirements

### Building upgrade / construction
- Follow the quest's visible navigation CTA only after capturing the current board.
- Resolve the building by exact visible name and level; require one unique building target.
- Inspect prerequisite, queue availability and exact cost. Only ordinary food/wood/steel/gas are eligible.
- Start one upgrade/build action, do not use speedups, then verify the building queue and quest progress.
- A map waypoint is not the building control. Select the highlighted building, inspect its popup, and identify the separate upgrade/build action.

### Technology research
- Navigate to the technology interface using the live quest CTA.
- Resolve one exact technology target; inspect prerequisites, queue and cost.
- Start research only when cost is fully known and affordable from fresh complete ordinary-resource balances.
- Do not accelerate. Verify the research queue and quest progress.

### Troop training
- Preserve troop class identity: Fighter, Rider, Shooter, Transport. Generic `train` is not sufficient for dispatch.
- Follow the live CTA. On 2026-12-02 the Fighter CTA led to a map waypoint at a level-6 Recruitment Base; selecting it showed `Details` and `Upgrade`, not a training queue. Therefore the next adapter must discover the separate training control from fresh UI evidence.
- Confirm exact troop class, requested quantity, training capacity, queue state and full ordinary-resource cost.
- Start one training batch; never use speedups or training items. Verify queue and progress.

### Resource gathering
- Resolve resource type from quest title and the game's explicit tile label; type 5 remains unmapped.
- Use only a confirmed ordinary resource tile. Reject enemy/occupied/unknown tiles and any attack/rally UI.
- Verify free march slot, troop availability, exact tile quantity and march return state. No battle, rally, teleport, speedup or healing.
- Dispatch one gather march at a time. Verify it appears in the march list and later verify return/resource gain before counting completion.
- Do not create an unbounded repeat loop.

### Alliance help
- Open the alliance help request list and identify one visible help action.
- Confirm the action is free and does not open a shop/donation/payment panel.
- Tap one unique help control, recapture and verify the help counter increments. Repeat only after verification.

### Production collection versus stimulation
- **Collecting ready production** means taking already-produced ordinary resources from a building. It is a candidate only when the game shows an explicit free collect control and no boost/consume/payment panel.
- **Stimulating production** is a different operation. The APK catalog classifies it as a resource-spend action. Until its exact item/currency cost and live UI are understood, it remains UNKNOWN/BLOCKED. Never map the word “Стимулируйте” to a free collect adapter.

### Social and supply claims
- Power-ranking praise, alliance help and Supply Warehouse claims are not automatically free just because they sound social/reward-like. Verify exact control, currency and side effects before enabling.
- Do not infer that a claim is free from its label alone.


### Confirmed client UI mechanics from the extracted APK

The following is static client-source evidence used to design UI adapters. It is not a game API and does not authorize bypassing the UI.

- **Building upgrade:** the normal `btnUpgrade` handler calls the ordinary building-upgrade request. The separate `btnNowUpgrade` path calculates crystal cost and can open a crystal confirmation. The adapter must use only the normal upgrade control after fresh cost/queue checks; it must never use the instant-upgrade control.
- **Building cost panel:** the panel renders a `Требуемые материалы` section from the building-level cost table and separately checks resource sufficiency. A zero-cost row is not enough by itself to prove that all costs are known; the adapter must account for every visible resource row and reject unidentified icons.
- **Technology research:** the research panel has distinct normal research, instant research, free, and speed controls. Only the normal research control is eligible; instant/speed paths remain forbidden.
- **Troop training:** the normal `BtnTrain` path checks the selected quantity and resource sufficiency, then starts the normal recruitment queue. If resources are insufficient it opens a resource-shortage flow, which the Worker must not follow. `BtnTrainAtOnce` explicitly checks crystal cost and opens a purchase confirmation, so it is forbidden.
- **Training quantity:** the client initially selects the maximum trainable quantity (or a guide-provided quantity), not necessarily the quest's remaining requirement. The adapter must set the exact remaining quantity and verify it before dispatch.
- **Troop type mapping:** the client maps soldier type 1 to Fighter/Infantry, type 2 to Shooter, type 3 to Rider/Cavalry, and type 4 to Transport. Preserve this mapping; never assume the order shown in the daily quest list is the internal type order.
- **Training resource types:** the client cost calculation maps resource type 1 to food, 2 to wood, 4 to mine/steel, 5 to gold/gas, and 9 to an item. Any type 9 item cost is a consumable and blocks the action. Unknown resource types block the action.
- **Research and training queues:** if the relevant queue is already active, observe its exact target and remaining time. Do not start a second action or accelerate the existing one.

### Current live building-panel observation (Redmi 10C, 2026-12-02)

The building guide led to a highlighted Recruitment Base at level 6. Selecting it exposed a normal upgrade panel showing level 6 → 7, a required-materials section with a wood icon and value 0, and two distinct controls: a normal timed upgrade and a separate immediate-upgrade control with a diamond icon. The quest tracker simultaneously described upgrading the Shooter Camp to level 16. The target identity therefore did not match strongly enough to dispatch an upgrade. No upgrade confirmation was pressed and no resources were intentionally spent during this inspection.

## Identity, evidence and retry rules

- Prefer canonical APK quest IDs where exact task identity and numeric goal agree.
- For OCR-only rows, derive an identity from normalized title + required goal + row discriminator. The current row index prevents duplicate IDs within one snapshot only; it is not stable across reordered/filtered screenshots. Before cross-snapshot progress tracking, replace it with a stable visible row identifier or a verified geometry-plus-label identity.
- Persist the first observed progress and every verified progress delta.
- Never retry a dispatched action when the previous outcome is unknown. Reobserve the screen and quest progress first.
- Keep action receipts idempotent; one receipt may correspond to one UI dispatch only.
- Keep evidence bounded and redact account identifiers. Do not store tokens, credentials, private keys or raw unredacted network captures.
- Preserve the existing production Orchestrator v8 and installed Redmi APK until the feature branch passes CI and live device acceptance.

## Current implementation gaps

- Quest parsing covers only a subset of the 35-task pool. Hero Duel, Tavern recruitment, resource-item use, special research/upgrades, challenge/combat and type-5 gathering need explicit classifications.
- The current parser incorrectly maps “Стимулируйте Производство Ресурсного Здания” to `collect`. It must be changed to UNKNOWN until a separate stimulation adapter is reviewed.
- The server planner returns declarative intents only. The current Android Worker records the plan but does not dispatch gameplay adapters.
- No live adapters yet exist for building upgrade, technology research, troop training, resource gathering, alliance help or production collection.
- Exact per-action cost-panel OCR and a verified free-action proof are missing.
- No one-action dispatch receipts, post-action progress loop, per-quest outcome reporting or replan loop are wired.
- The production Orchestrator v8 and production Worker v2 do not contain the feature-branch `plan_daily_quests` contract. Do not claim production planning integration.
- Live Redmi 10C acceptance is mandatory for each adapter. A green unit-test/CI result is not device validation.


## Implementation update — 2026-12-03

- The scenario engine and matrix are now integrated into the canonical Orchestrator umbrella branch through PR #38, merge commit `dcb90e778034442a95657e8e2158826d8fe4ff46`.
- `DailyQuestPlanner.kt` now maps exact recognized task-family titles to APK catalog IDs (`apk_<id>`). Rows without an exact catalog match retain an OCR-derived identity and `unknown`/blocked operation status.
- Purchase families are separated by catalog identity: ID 23 is “buy one crate”, ID 30 is “buy in Ruins Shop”, and ID 34 is “buy in Alliance Shop”. Unresolved rare-earth-shop purchase text remains blocked without inventing a catalog ID.
- Resource type 5 remains UNKNOWN. Production stimulation remains UNKNOWN and is not mapped to free collection. Held tasks remain UNKNOWN; combat, consumable and purchase tasks remain FORBIDDEN.
- The Worker source capability declaration now advertises `read_only=false` and `bounded_claims_only=false`. The live Worker registry still reports the previously installed client capability until a new APK is installed and sends an authenticated heartbeat.
- The existing OCR/resource/target resolvers, action policy and dispatch ledger are present. The Orchestrator plan is still declarative; wiring it to the Worker executor and implementing the documented UI adapters remains the next development work.
- Per the owner’s instruction, the completed test stage was not rerun in this continuation.


### 2026-12-03 parser and claim-screen correction

- Exact recognized quest families now use APK catalog identities `apk_<id>`; unresolved rows keep OCR-derived identities and are not promoted to actions.
- Purchase IDs are distinct: 23 = crate, 30 = Ruins Shop, 34 = Alliance Shop. Unresolved rare-earth-shop purchase text remains blocked without a fabricated catalog ID.
- The quest board may display purchase objectives alongside free daily-point rewards. The free-claim screen guard now checks actual visible purchase/premium controls rather than treating purchase words in unrelated quest-row titles as proof that the entire board is a shop. Each purchase quest row remains individually FORBIDDEN.
- Source commits: parser catalog mapping `65dbfd594ba0b766e610c14d0fa4b6927a848499`; free-claim context correction `31e194d0a26a22230a920d6d30fc620bb0435f68`.


## Live Shooter Camp target resolution — 2026-12-03

A manual read-only inspection on the paired Redmi 10C (model 220333QNY, Android 13; game 7.0.301; display 720×1650) resolved the earlier building identity ambiguity. The city quest tracker explicitly says “Улучшите Лагерь Стрелков до 16-го ур.” and the Shooter Camp building badge shows current level 13. Tapping the building at (300, 970), then “Детали” at (255, 1060), opened a panel with “Лагерь Стрелков”, “Данные здания” and “Тут обучаются Стрелки”. This confirms the target is Shooter Camp, not the level-6 Recruitment Base reached by the earlier guide waypoint.

The PnS-owned read-only `inspect_shooter_camp` route and Android `ScenarioSafetyPolicy` are now pinned to that live-observed 13-step sequence and exact 720×1650 display guard. One Back returns to the city. This route has been manually observed but the PnS Worker task has not yet been executed end-to-end.

The target identity is resolved; the upgrade action is not. Exact level-13→14 cost, current balance snapshot, construction queue availability, prerequisite state, confirmation screen and postcondition remain unobserved. Therefore the building-upgrade intent remains `NEEDS_OBSERVATION`; no upgrade adapter or dispatch is enabled. No upgrade was tapped and no resources were spent.

### Shooter Camp selector revalidation — 2026-12-03 (later live check)

A later read-only check through the existing Debian ADB host (port 5038; Redmi 10C serial `b1c59069`) found the game on the city screen with the same daily objective. Replaying the previously recorded first tap at (300, 970) did **not** reproduce the expected Shooter Camp action menu/details route. The resulting OCR instead showed “Базовые Атрибуты”, “Скорость Марша +10%” and a free directed-movement attribute; this is not the expected Shooter Camp title/details evidence. Android Back returned to the city. No “Details” tap was attempted after the mismatch; no upgrade, resource spend or gameplay task occurred.

This supersedes the earlier assumption that the coordinate route is currently stable. The quest text still identifies Shooter Camp as the intended target, but the current building selector is not validated. Android `ScenarioSafetyPolicy` now rejects `shooter_camp_roundtrip` with `Shooter Camp selector requires fresh live revalidation`; the stale coordinate macro cannot run. The route must be remapped from a fresh city screenshot and target-specific evidence before any further panel navigation. Exact level-13→14 cost, balance, construction queue, prerequisites, confirmation and postcondition remain unobserved; upgrade remains blocked.

## Worker planner integration checkpoint — 2026-12-03

The Android source now accepts the pinned daily_quests_autonomous scenario and performs the authenticated Orchestrator planner handshake via the PnS Worker API. It records the returned declarative intents and per-quest dispositions. Proposed actions are deliberately marked needs_observation because the reviewed building, technology, troop-training, gathering and alliance-help UI adapters are not yet implemented. This scenario therefore does not perform gameplay actions and must not be reported as quest completion.

The current production pns-worker v2 does not expose plan_daily_quests; the GitHub feature-branch source does. Deployment remains deferred until the Worker executor and all required scenario adapters are ready. The current live Worker must not be sent this scenario.

The Android Worker task-type guard for shooter_camp_roundtrip now matches the canonical inspect_shooter_camp type. The scenario remains read-only and has not been run as part of this source change. No tests were run and no production or device changes were made.

## Resource evidence and preflight guard update — 2026-12-03

The cost OCR path was hardened against partial recognition: low-confidence numeric rows in the material panel, unknown/ambiguous resource icons and duplicate resource rows invalidate the entire cost snapshot. Training/research ratio parsing now requires explicit panel terminology instead of broad substring matches that could misclassify the building description “Тут обучаются стрелки”. Fixed-layout visual resource parsing is enabled only on the verified Redmi 10C 720×1650 display.

`DailyQuestActionPolicy` now requires explicit complete-cost and complete-balance flags and positive action-capacity evidence for building, research, troop training and gathering. A missing queue/march-capacity observation is not treated as an available slot. This does not enable a gameplay adapter or authorize dispatch; live target selectors and action-specific queue/cost observations remain required.

## Target identity resolver — 2026-12-03

Android Worker now attaches APK-backed target identity metadata to each proposed intent. The resolver preserves the client mapping of troop quest IDs 3/4/5/6 to Fighter/Rider/Shooter/Transport and gathering IDs 24/25/26 to food/wood/steel; ID 20 is alliance help. It resolves building ID 1 only when the exact quest title names “Лагерь Стрелков” with a numeric target level. Generic building targets and technology quests without a specific technology name remain unresolved. The resolver does not infer a target from a guide waypoint and does not execute UI actions.
The target resolver additionally cross-checks each resolved troop/resource/alliance identity against the exact quest-title markers before emitting metadata. A catalog ID alone is insufficient if the returned title does not match that family.


## Daily-board reset scope — 2026-12-03

A fresh read-only capture of the Redmi 10C daily-quest tab exposed the explicit game label `Время Сброса` with countdown `21:14:46`. A later capture showed `21:14:13`; the countdown decreased between observations. This is direct in-board reset evidence, not a guessed local date or assumed reset hour.

Added `DailyQuestBoardScopeTracker`:
- Parses only the explicit `Время Сброса: HH:MM:SS` OCR label and validates the range.
- Creates a random durable board-scope token in app-private SharedPreferences on first verified observation.
- Preserves the same scope across Worker process recreation while the countdown progresses consistently.
- Treats a large countdown increase as a reset candidate and requires a second consistent decreasing sample before rotating the scope.
- Uses monotonic elapsed time; after device reboot, ambiguous progression remains fail-closed. A lower countdown conservatively retains the old scope rather than risking a false new scope.
- Corrupt storage, read/write failure, missing timer, malformed timer or inconsistent countdown never returns a usable scope.
- Does not use task ID, local calendar date or a guessed reset hour.

The Worker now attaches `daily_quest_board_scope_id` and `daily_quest_board_scope_status` to the autonomous-plan result. This is scope-observation plumbing only: the durable dispatch ledger is still not wired, no gameplay adapter is enabled, and no gameplay action can be dispatched by this change.


## Dynamic building-label selector primitive — 2026-12-03

Added `DailyQuestBuildingTargetResolver` as a pure OCR-backed selector primitive for the city screen. It returns the normalized center of the exact building label only when one unique high-confidence label and the expected numeric level are both visible in the same fresh frame. Level evidence may be on the same OCR line or a unique nearby numeric word. It rejects non-city screens, wrong dimensions, stale/future-dated captures (default maximum age 3 seconds on the monotonic clock), missing/wrong level, weak OCR, malformed/out-of-bounds boxes, partial-name matches and ambiguous duplicate labels/badges. It does not use remembered map coordinates and does not dispatch a gesture.

Unit tests cover unique resolution, same-line level evidence, wrong screen/level, missing level, duplicate labels/badges, low confidence, invalid bounds, stale/future capture timestamps and partial-name rejection. This is not yet wired into `WorkerAccessibilityService` or a gameplay adapter. The live city viewport currently shows no OCR-readable Shooter Camp label in the latest capture; the earlier successful manual mapping was viewport-specific. Therefore no live selector acceptance is claimed and all gameplay actions remain disabled. A caller must obtain a fresh city capture, resolve the label and level, and revalidate the same evidence immediately before any gesture; any ambiguity must stop.


### Read-only Worker observation path — 2026-12-03

Added the built-in scenario `shooter_camp_selector_observation` using the existing read-only task type `inspect_shooter_camp`. It launches the selected game, waits, asserts the city screen, then captures a fresh OCR frame and resolves only the allow-listed Shooter Camp label at expected current level 13. It performs no building tap, no menu navigation, no upgrade and no resource action. The Worker returns the selector observation (resolved/unresolved, normalized point and evidence) in task result metadata; screenshot/OCR evidence is retained under the existing bounded UI evidence path.

The scenario is pinned to Redmi 10C's 720×1650 display and exact target name/level. The former coordinate-based `shooter_camp_roundtrip` remains blocked. This new path has not been enqueued or run on the live device; it is a read-only capability awaiting source/CI and later controlled device acceptance. An unresolved OCR target is a normal safe result, not permission to fall back to coordinates.
