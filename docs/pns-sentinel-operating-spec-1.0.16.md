# PNS Sentinel / PNS Worker — Operating Specification 1.0.16

**Status:** project operating specification, 2026-12-06  
**Applies to:** PNS Sentinel, PNS Worker, the dedicated Supabase `psurvival` schema, and the PNS Sentinel project records in Osiris Memory.  
**Device in scope:** Redmi 10C only. Do not operate other devices or unrelated Osiris projects.

## 1. Mission

Build a repeatable research and field-testing system for Puzzles & Survival that can inspect the installed game package, observe the live game, perform explicitly configured in-game UI tasks, verify outcomes, and correlate those outcomes with network observations.

The system must distinguish observed facts from hypotheses. A task marked completed means the Worker executed its configured steps; it does not, by itself, prove that the intended game outcome occurred.

## 2. System architecture

- **PNS Sentinel:** central task planning, decision-making, orchestration, analysis, and reporting.
- **PNS Worker (Redmi 10C):** device-side game launch, Accessibility interaction, screen/OCR observation, local diagnostics, and evidence production.
- **Supabase `psurvival`:** task queue, worker/device state, heartbeats, events, evidence metadata, and analytics.
- **Osiris Memory:** durable project specifications, decisions, checkpoints, and change history.
- **`pns-orchestrator`:** legacy compatibility endpoint/name only; not a separate product or architectural component.

Canonical control loop:

`Observe → Normalize → Decide → Act → Verify → Report`

Each action must be grounded in a fresh observation. The system must capture a post-action observation and report whether the intended state transition was actually confirmed.

## 3. Three research channels

### Channel A — APK intelligence

Inspect all installed game APK components/splits and their metadata, hashes, manifests, DEX/IL2CPP metadata, resources, and relevant bundled assets. Maintain a versioned inventory and distinguish:
- confirmed package/component facts;
- decoded strings, symbols, and static call-site evidence;
- inferred protocol or feature hypotheses;
- items requiring runtime confirmation.

Do not treat a string, domain, symbol, or static call site as proof that a feature or endpoint is active at runtime. Compare findings across game versions and retain reproducible hashes and source references.

### Channel B — Live game observation

Observe the actual game state using:
- Android Accessibility tree and content descriptions;
- OCR with PaddleOCR as the primary engine and Tesseract as a complementary fallback/fusion source;
- OpenCV/image-derived signals where implemented;
- screen classification and state assertions;
- timestamps and post-action verification.

OCR fusion must preserve source engine, confidence, bounding boxes, and provenance. PaddleOCR remains primary; Tesseract supplements missing word boxes/lines rather than silently replacing Paddle output. Confidence scales must be normalized before action selection.

Unknown, ambiguous, stale, or contradictory observations must fail closed: do not guess coordinates or proceed on an unverified screen. Coordinates must be derived from the current observation, not reused as fixed screen coordinates across sessions.

### Channel C — Network intelligence

Correlate game-UID network activity with observed game actions and screen transitions. The current Worker implementation uses Android `NetworkStatsManager` historical per-UID counters where Usage Access is granted. These counters provide aggregate byte/packet deltas; they are not packet capture and do not expose payloads.

Future network research may add separately designed, consented, read-only metadata capture and correlation. Any capture method must document routing effects, Android VPN consent where applicable, privacy handling, and whether payloads are actually readable. TLS-encrypted payloads must remain classified as encrypted unless legitimately available in readable form.

No packet injection, replay, TLS interception/decryption bypass, credential extraction, or modification of game-server traffic is part of this specification. Never claim packet-level visibility when only aggregate counters or socket metadata are available.

## 4. Active field-testing scope

The field-testing objective is to validate real, low-risk gameplay UI actions and collect corresponding observations. The first configured activities are:

1. **Resource march:** observe the city, open the world map, inspect a currently visible resource tile, select it, send one march, then verify the march/state change and record network-counter deltas.
2. **Daily quest:** open the daily-quest interface, inspect available tasks, choose one currently available non-premium task, perform its in-game action (resource gathering is the first candidate), verify visible progress, and claim a reward only after the interface visibly confirms completion.

The Worker profiles `resource_march` and `daily_quest_action` are scenario-policy profiles for observed UI action sequences. They are not yet autonomous game-specific planners and do not contain a universal resource-tile/quest detector. Live UI geometry and labels must first be observed and validated.

The existing completed-quest reward-claim flow remains separate from performing the underlying quest. Never infer quest completion from successful execution of UI steps alone.

## 5. Action execution contract

- Only launch/interact with the explicitly selected Puzzles & Survival package.
- Every tap, swipe, or Back action must be preceded by a fresh observation of the relevant screen.
- Use only targets supported by current Accessibility/OCR/image evidence.
- Keep the configured sequence cap at 30 steps; long tasks must be split into independently observable stages.
- Verify after each meaningful transition and at task completion.
- Preserve evidence provenance and report failures, timeouts, confidence, and skipped actions.
- Do not silently retry actions that may spend resources or create duplicate marches.
- Stop on purchase/paywall screens, unexpected dialogs, ambiguous targets, unexpected account/server state, or any action with unclear cost/consequence.
- No purchases, premium task selection, intentional resource spending outside the specifically selected single resource march, or irreversible account changes.

## 6. Evidence and analytics

For each field task, retain structured records sufficient to reconstruct:
- task ID, scenario/profile, Worker/device identity, app/game versions, and timestamps;
- pre-action and post-action screen observations;
- OCR engine/source, confidence, recognized text, and bounding boxes when available;
- Accessibility labels/nodes used for target selection;
- action type and target provenance;
- screen/state assertions and verification outcome;
- network counter baseline/delta and Usage Access availability;
- errors, stop reasons, and uncertainty.

Do not equate task status `completed` with game success. Report separate fields for execution status and outcome verification. Avoid retaining raw screenshots or personal/account data unless a separately approved evidence policy explicitly requires them.

## 7. Current implementation baseline — 2026-12-06

The active development branch is `feat/field-testing-ocr-fusion-2026-12-06`, associated with PR #49.

The latest branch change recorded for this specification is Worker version `1.0.16-pns-sentinel`, versionCode `17`. It includes:
- observed interactive UI sequence support with a 30-step cap;
- `resource_march` and `daily_quest_action` scenario profiles;
- PaddleOCR/Tesseract complementary word-box/line fallback;
- `NetworkStatsManager` per-game UID historical counters and Usage Access handling;
- policy tests and CI workflow updates.

**Not yet confirmed at the time this specification was written:** successful completion of the latest CI runs, availability and signature verification of the new APK artifact, installation of version 1.0.16 on Redmi 10C, successful live resource march, successful daily quest progress, or packet-level capture. These must be verified before being reported as complete.

Known baseline limitations:
- PaddleOCR previously produced recognized lines but no word boxes; fusion is intended to address this and requires runtime validation.
- NetworkStatsManager is aggregate historical accounting, not packet inspection.
- No packet-capture VPN is included or activated by this build.
- The ADB transport was previously offline; Worker/Supabase task execution remains the available device-control path until ADB is independently restored.
- Static APK analysis and live network correlation are separate evidence streams and must not be conflated.

## 8. Execution roadmap

### Stage 1 — Build qualification
1. Check all Actions runs for the exact PR head commit.
2. Confirm unit/policy tests and OCR validation.
3. Download the signed APK artifact, verify its SHA-256 and signing certificate.
4. Install only on the designated Redmi 10C; verify package, versionCode, signature, Accessibility binding, heartbeat, and required Usage Access state.

### Stage 2 — Observation qualification
1. Launch the selected game package.
2. Capture a fresh city observation.
3. Validate OCR fusion, word boxes, coordinate mapping, and screen classification against the live screen.
4. Confirm that ambiguous or stale observations stop the scenario.

### Stage 3 — First active field tests
1. Execute one resource march, with a fresh observation before every action.
2. Verify the march is visibly active; collect pre/post network counter deltas.
3. Execute one non-premium daily quest candidate.
4. Verify visible quest progress and claim only a visibly completed reward.
5. Compare the UI timeline, task evidence, and network observations; label correlations as confirmed, probable, or inconclusive.

### Stage 4 — Expand capability based on evidence
1. Fix OCR, classification, target-selection, and verification failures found in field tests.
2. Add game-specific state detectors and reusable action planners only after live evidence establishes their screen semantics.
3. Extend APK-to-screen-to-network correlation with confidence and provenance.
4. Design any deeper network metadata capture as a separate, documented component; do not silently change device routing.

### Stage 5 — Checkpoint and release
Publish a checkpoint containing the specification revision, branch/commit, build version, APK hash/signature, test results, device verification, field-task IDs, evidence references, known limitations, and next actions.

## 9. Change control and scope

Project work is limited to PNS Sentinel, PNS Worker, the dedicated `psurvival` Supabase resources, and PNS Sentinel records in Osiris Memory. Do not modify unrelated projects/devices.

Implementation changes within this agreed specification may proceed on the project branch and through reviewable PRs. Production Supabase schema/function changes, deployment changes, migrations/RLS changes, device routing/VPN changes, and any change that broadens the approved scope require an explicit, separately recorded decision.

## 10. Definition of done for the first field-test milestone

The milestone is complete only when:
- the signed Worker 1.0.16 build is verified and installed on Redmi 10C;
- live OCR fusion and current-screen target selection are validated;
- one resource march is visibly confirmed;
- one non-premium daily quest produces visibly confirmed progress;
- reward claim, if performed, is visibly confirmed;
- network deltas are recorded with their limitations stated;
- UI, task, and network timelines are correlated in a reproducible report;
- unresolved issues and artifact hashes are included in the checkpoint.
