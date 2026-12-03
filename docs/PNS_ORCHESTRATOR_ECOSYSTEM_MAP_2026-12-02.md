---
title: Puzzles & Survival Orchestrator — Ecosystem Map
status: consolidated-reference
as_of: 2026-12-02
scope: Puzzles & Survival ecosystem only
canonical_repository: drvladcepeche-maker/psurvival-bot
umbrella_branch: feat/pns-survival-orchestrator-0.1
---

# Puzzles & Survival Orchestrator — Ecosystem Map

**Purpose:** one navigation and reconciliation document for the Puzzles & Survival codebases, runtime, research projects, devices, historical archives and open engineering work.

This document is a source map and current-state reconciliation. It does not merge source branches, migrate data, change production services or authorize game automation. Every claim is labelled by its evidence class:

- **LIVE** — read-only production read-back performed on 2026-12-02.
- **GITHUB** — repository, branch, commit, PR or source-file inspection.
- **MEMORY** — Osiris Memory project record or recovered archive.
- **HISTORICAL** — dated checkpoint/archive; valid for its original date, not necessarily current.
- **UNVERIFIED** — conflict or missing proof; do not promote to fact.

## 1. Project identity and boundaries

PnS Orchestrator is the independent Puzzles & Survival project control plane. It owns PnS-specific task contracts, owner/Worker identity, schedules, task lifecycle, game-domain scenarios, evidence, verification, operator UI and recovery.

### Hard independence rule

PnS is independent of **Osiris Orchestrator**. It must not call, poll, import, embed or depend on Osiris Orchestrator APIs, workers, agents, queues, task tables, schemas, credentials, schedulers, runtimes or services. No shared database, queue, auth principal, signing key or execution process.

**Osiris Memory is a documentation and continuity source only.** It is not a PnS runtime dependency, task transport, command channel or identity provider. The PnS runtime remains in its own Supabase project, `moi-kontakty` (`xevqbgjtxuveeqaiacvm`), under the dedicated `psurvival` schema.

Do not confuse:
- Osiris Memory project `osiris-memory` (`tscsenfbbogsnipqgrfm`) — documentation/memory.
- PnS runtime project `moi-kontakty` (`xevqbgjtxuveeqaiacvm`) — production PnS and unrelated existing services.
- Osiris Orchestrator — a separate execution system, explicitly excluded from PnS dependencies.

## 2. Source-of-truth hierarchy

When sources disagree, use this order:

1. Current read-only production state and deployed source/function read-back.
2. Latest dated PnS Orchestrator checkpoint and accepted architecture document.
3. Exact GitHub branch/commit source and test evidence.
4. Osiris Memory current project records.
5. Recovered Basic Memory offline snapshot and other historical archives.
6. Old README statements, unmerged PR descriptions and unverified assumptions.

A successful Worker task transport status is not equivalent to a verified game objective. A branch or APK existing is not proof that it is deployed or installed. A migration file name is not proof of which SQL bytes were applied; provenance must be reconciled.

## 3. Ecosystem repositories and knowledge projects

### 3.1 Code repositories

| Repository | Role | Current interpretation |
|---|---|---|
| [psurvival-bot](https://github.com/drvladcepeche-maker/psurvival-bot) | Main PnS Orchestrator/API/Operator/Android Worker/Telegram/Supabase codebase | Primary repository for the unified PnS project |
| [psurvival-engine](https://github.com/drvladcepeche-maker/psurvival-engine) | Earlier Python engine, local Worker/Orchestrator, Windows + LDPlayer + ADB, OCR/classifier, action policy, tools and tests | Separate implementation lineage; useful source and policy reference, not yet merged into the PnS Orchestrator codebase |

These are not mirrors. The Python engine and the Supabase/Android PnS Orchestrator have different runtimes, queues and implementation histories. Consolidation means one architecture and source map, not copying files blindly or mixing their runtime credentials.

### 3.2 Osiris Memory projects

| Memory project | Role in the unified PnS picture |
|---|---|
| `psurvival-bot` | Runtime, Telegram, Supabase, Android Worker and PnS Orchestrator checkpoints |
| `paurvivals-research` | Completed independent research of the public paurvivals product; canonical observed-behavior specification v2.0 |
| `psurvival-server-research` | Server-only companion research: Telegram, Supabase, Hostless, public service/competitor research and game-service constraints |
| `basic-memory-offline-snapshot` | Immutable historical snapshot of Pasha's ZIP export, including the Puzzles_and_Survival folder |
| `osiris-memory` | Memory infrastructure and continuity; never a PnS execution dependency |

The paurvivals research is about a third-party service and its publicly observable behavior. It is not the source code of PnS Orchestrator and must not be represented as such. The server-research project describes a companion approach without a game API; it is not a deployed game executor.

## 4. GitHub branch and PR map

### 4.1 PnS Orchestrator branches

Branch heads below were read from GitHub on 2026-12-02.

| Branch | HEAD | Purpose / status |
|---|---|---|
| `feat/pns-survival-orchestrator-0.1` | `06d7eab7` | Umbrella architecture 0.1 and live-baseline audit; PR #30 draft |
| `feat/pns-survival-orchestrator-core-0.1` | `48150a40` | Shared game-domain contract and strict task contract; PR #31 draft |
| `feat/pns-orchestrator-api-0.1` | `45646597` | Independent operator API and Worker API; PR #32 draft |
| `feat/pns-orchestrator-psurvival-schema-0.1` | `5e327700` | Dedicated `psurvival` schema migration/API hardening; PR #33 draft |
| `feat/pns-operator-ui-0.1` | `18656ac3` | Static Operator UI, owner authentication, pairing and status controls; PR #34 draft |
| `integration/pns-worker-client-0.1` | `8871745f` | Android client for the new PnS Worker API; PR #36 draft |
| `integration/pns-daily-quests-ready-0.1` | `df4f4056` | Repeat-safe daily-quest integration baseline |
| `feat/pns-autonomous-daily-quest-engine-0.1` | `83173556` | New daily-quest planning/execution development; not merged |
| `feat/pns-daily-quests-worker-0.1` | `cb02af66` | Additional daily-quest Worker fixes; duplicate-target detection |
| `checkpoint/pns-task-01d75c93-2026-12-02` | `121083f5` | Immutable checkpoint for one completed read-only screen observation |
| `release/worker-1.0.6-quests` | `0a7b4ec1` | Legacy Android Worker baseline |

The daily-quest feature branches are not the same as the operator/API branches. The current architecture map must retain links to all of them until a deliberate integration branch/PR reconciles the source trees.

### 4.2 Pull requests

| PR | State | Scope |
|---|---|---|
| [#30](https://github.com/drvladcepeche-maker/psurvival-bot/pull/30) | Open / Draft | Independent PnS Orchestrator architecture and live baseline |
| [#31](https://github.com/drvladcepeche-maker/psurvival-bot/pull/31) | Open / Draft | Core game-domain and task contract |
| [#32](https://github.com/drvladcepeche-maker/psurvival-bot/pull/32) | Open / Draft | Independent operator and Worker APIs |
| [#33](https://github.com/drvladcepeche-maker/psurvival-bot/pull/33) | Open / Draft | Dedicated `psurvival` schema |
| [#34](https://github.com/drvladcepeche-maker/psurvival-bot/pull/34) | Open / Draft | Owner Operator UI and Worker pairing |
| [#35](https://github.com/drvladcepeche-maker/psurvival-bot/pull/35) | Merged 2026-12-01 | Password recovery into the Operator UI branch |
| [#36](https://github.com/drvladcepeche-maker/psurvival-bot/pull/36) | Open / Draft | Android Worker integration with PnS API |
| [#37](https://github.com/drvladcepeche-maker/psurvival-bot/pull/37) | Merged 2026-12-01 into Operator UI branch | Guarded read-only screen snapshot control |

Important: production work has progressed beyond some still-draft PR descriptions. A PR's draft/unmerged state and the deployed production state are separate facts. Do not merge these PRs as a batch or infer that every feature branch is deployed.

### 4.3 Python engine branches

Repository: [psurvival-engine](https://github.com/drvladcepeche-maker/psurvival-engine)

- `main`: current default source branch.
- `recovery/2026-11-27-runtime-preflight`: recovered source/runtime preflight baseline.
- `security/runtime-policy-hardening-20261111`: security hardening; PR #2 was merged.
- `migration/clean-source-20261111`: source staging and migration cleanup.
- `feature/linux-usb-adb-android-platform`: Linux/USB/ADB experiment; PR #3 is a separate, unmerged workstream.

PR #1 and PR #2 were merged. PR #3 remains separate. The Python source-staging review recorded 259 passing tests, successful compile checks, zero secret-audit findings and zero source-staging errors/warnings at that review point. These are dated results, not proof of the current branch's complete live acceptance.

The Python engine's current documented runtime policy is `observer`; its registered game handler is read-only `inspect_state`. No resource-consuming handler is registered. The local Orchestrator is loopback development infrastructure, not a public service.

## 5. PnS production architecture — verified read-only 2026-12-02

### 5.1 Database

Supabase project: `moi-kontakty` / `xevqbgjtxuveeqaiacvm`.

Dedicated schema: `psurvival`.

Live table inventory (read-only metadata):
- `pns_owners`: 1 row.
- `pns_workers`: 1 row.
- `pns_pairing_codes`: 3 rows.
- `pns_tasks`: 13 rows.
- `pns_task_events`: 108 rows.
- `pns_task_evidence`: 29 rows.
- `pns_schedules`: 0 rows.

RLS is enabled on all seven tables. The architecture read-back recorded 17 indexes and service-role-only access; `anon` and `authenticated` have no schema usage. The new PnS schema is logically isolated inside the existing Supabase project, not a separate physical database.

The legacy public tables remain in place and must not be repurposed or deleted during migration:
- `psurvival_bot_profiles`
- `psurvival_bot_devices`
- `psurvival_bot_jobs`
- `psurvival_bot_job_events`

### 5.2 Deployed Edge Functions

Read-only function inventory on 2026-12-02:

| Function | Version | JWT gateway | Role |
|---|---:|---|---|
| `pns-orchestrator` | 8 | Required | Authenticated owner/operator API |
| `pns-worker` | 2 | Disabled; custom PnS token auth in handler | Worker enrollment/heartbeat/claim/report |
| `pns-operator-ui` | 2 | Disabled; redirect-only | Redirect to static Operator page |
| `telegram-bot` | 54 | Disabled; Telegram webhook auth | Legacy Telegram interface |
| `psurvival-worker` | 27 | Disabled; legacy device-token auth | Legacy Worker API |

The static Operator page is published from the `feat/pns-operator-ui-0.1` branch:
https://drvladcepeche-maker.github.io/psurvival-bot/operator/

The new API and legacy Telegram/Worker APIs coexist. Do not disable legacy functions or cron until a documented cutover and rollback plan has passed acceptance.

### 5.3 Current PnS Worker

LIVE: one enabled PnS Worker is registered with label `Redmi 10C Worker`. Latest recorded heartbeat at inspection: `2026-12-02 15:09:51 UTC`.

Its advertised capabilities include Android platform, protocol `pns-worker-v0.1`, scenarios `screen_snapshot`, `city_check`, `quests_overview`, `daily_quests`, `events_overview`, `heroes_overview`, `world_map_overview`, `shooter_camp_roundtrip`, and `bounded_claims_only=true`. The live capability object reports `read_only=false`.

**Policy drift requiring reconciliation:** Architecture 0.2 describes initial read-only observation/navigation, while the live Worker advertises `read_only=false` and bounded claims. Do not assume the read-only architecture text and deployed capability policy are equivalent. Resolve this explicitly before extending the action surface.

### 5.4 Schedulers

Two distinct cron paths are currently active:

1. Legacy job `pns-daily-00-moscow`, cron job id 3, schedule `0 21 * * *` UTC (00:00 Europe/Moscow). It enqueues legacy `daily_routine` jobs in `public.psurvival_bot_jobs` for the Telegram-linked profile/device.
2. PnS job `pns-daily-quests-redmi10c-0315-moscow`, cron job id 5, schedule `15 0 * * *` UTC (03:15 Europe/Moscow). It creates `execute_daily_quests` tasks through the PnS schema for the active PnS owner and enabled Worker.

The `psurvival.pns_schedules` table is empty. The live daily schedule is currently implemented as a pg_cron job, not as a populated PnS schedule row. These are two independent queues and must not be conflated. Both are active; any cutover must account for possible duplicate daily routines and preserve rollback.

### 5.5 Latest daily-quest task result

LIVE: latest task `a9e3cefe-2740-45e3-acb7-f6bf2cbb7cbd`:
- `task_type=execute_daily_quests`
- transport status `succeeded`
- scenario `daily_quests`
- 11 steps executed
- 8 UI snapshots captured
- `daily_claims_completed=0`
- stop reason: `no_verified_completed_daily_point_reward`

This is a successful bounded task execution, **not** proof that daily quests were completed or rewards claimed. Earlier tasks include screen-guard mismatches, scenario step mismatches and lease/timeout failures. Preserve those failures as regression cases.

### 5.6 Evidence limitation

The current evidence table stores bounded JSON payloads (maximum 131,072 bytes) with OCR/classification/UI metadata and SHA-256. The 2026-12-02 screen-snapshot checkpoint records one capture/OCR pass but no `image_base64` or `image_url`; the actual bitmap was transient and not retained.

A proper image-evidence path remains a separate engineering task: private scoped object storage, strict size/dimension limits, owner/task/worker scoping, checksums and short-lived authenticated retrieval. Do not describe the current JSON evidence as a saved screenshot.

## 6. Android and device context

The canonical device register is **Osiris Memory → «Таблица устройств 1.0»**, snapshot 2026-12-02. Use it for current device mapping; do not copy the whole LAN inventory or MAC addresses into this repository.

PnS target device:
- Xiaomi Redmi 10C, model `220333QNY`, Android 13.
- PnS Worker label: `Redmi 10C Worker`.
- Debian IRBIS NB250 is the verified USB ADB host in the historical route.
- The user-designated PnS phone is not the Xiaomi Redmi Note 14 Pro+ used by the separate Osiris Phone Worker 3.x project.
- Do not confuse the Redmi 10C with the separately observed second Redmi 10C candidate; the device register marks that identity as unconfirmed.

The 2026-12-02 live PnS Worker heartbeat supersedes older historical notes that the PnS registry was empty or that the device was registered only in the legacy registry. Keep those older notes as dated history, not current status.

## 7. Daily quests — code and product boundary

The daily-quest work is split across:
- `integration/pns-daily-quests-ready-0.1`: repeat-safe integration baseline.
- `feat/pns-autonomous-daily-quest-engine-0.1`: autonomous planning/quest engine development.
- `feat/pns-daily-quests-worker-0.1`: Worker-side duplicate-target correction.
- Production pg_cron task: currently fixed `daily_quests` scenario with bounded claims, not the full planner from the feature branch.

The current feature branch contains a full quest catalog review and scenario matrix. It distinguishes:
- verified completed daily-point rewards;
- completed but unclaimed rewards;
- incomplete objectives;
- unknown or ambiguous rows;
- tasks that require a game-state change or a resource cost.

Do not treat all quest rows as claimable. The planner must not turn unknown rows, resource costs, purchases, troop actions or irreversible operations into executable tasks by inference. A task must have a versioned catalog reference, bounded action count, explicit stop conditions and evidence-backed postconditions.

## 8. Earlier Python engine — reusable knowledge and limits

The `psurvival-engine` codebase contains:
- Windows + LDPlayer + ADB local runtime;
- Python Worker and local Orchestrator;
- SQLite Worker registry/task queue/leases/audit;
- screen registry and cropped visual anchors;
- OCR and screen-classifier modules;
- game-action registry and resource authorization;
- march/resource scheduling research;
- test runners, source-staging verification and secret audit tools.

Security hardening documented:
- exact account/purpose/task-type authorization before any resource audit or action;
- global blocks for gathering, reward claims, PvP/event HQ attacks, rare items, attacks on other HQs, real-money purchases and irreversible actions;
- exact loopback-only HTTP validation;
- serialized SQLite access to prevent duplicate task leases;
- no public Orchestrator exposure without TLS and per-Worker authentication.

At the last documented review, the live Python Worker was `observer`, with only read-only `inspect_state` registered. The `minigame_testing` permission was narrowly scoped to account `Кот` and Worker-bound task type `minigame_test`; it did not mean general game automation was enabled.

The Python engine's source staging and the PnS Supabase runtime remain separate. Reuse reviewed concepts and tests, not local credentials, databases, tokens or machine-specific state.

## 9. Game-mechanics and third-party research

### 9.1 paurvivals research

Osiris Memory project `paurvivals-research` was marked research-complete on 2026-11-12. Its canonical observed-behavior specification v2.0 is a 345-line document, backed by public documentation, public provider messages, user-visible Mini App observations and read-only local diagnostics.

It covers product topology, 19 settings groups, 26 ignore mechanics, resource/march dependencies, evidence classes and unresolved questions. It explicitly does not describe paurvivals private source code, private API or hidden cloud implementation. It records unresolved mechanics as UNKNOWN and requires deny-by-default for ambiguous or cost-bearing actions.

Use it as research context only. Do not copy proprietary code or infer undocumented internal paurvivals behavior.

### 9.2 Server-only companion research

Osiris Memory project `psurvival-server-research` records a server-only companion option: Telegram interface/webhook or polling, durable Supabase queue, scheduled jobs and informational/planning features without a game API. This is a separate product/architecture option, not the deployed PnS Worker path.

It also records competitor research and the 37Games game-service restrictions. The memory project explicitly warns not to repurpose the Osiris Memory database as the PnS runtime.

## 10. Historical archive register

The Basic Memory Offline Snapshot contains a Puzzles & Survival folder with 14 unique source files recovered from Pasha's ZIP. File and archive SHA-256 values were verified on import. Main archive SHA-256:

`fa17f981450e57423707b3a3f6dbb4ee5c5e13b8c48bb98854bfe07652e234a8`

The recovered source set is grouped into:

- `Puzzles_and_Survival/Autonomous_Operations/`
  - `Checkpoint_2026-11-27.md` (3 parts)
  - `Device_Route_Telegram_Supabase_Debian_Redmi10C_2026-11-28.md` (3 parts)
  - `USB_ADB_Verification_2026-11-27.md`
  - `index.md`, `log.md`
- `Puzzles_and_Survival/Reverse_Engineering/`
  - `Checkpoint_2026-11-29.md`
  - `IL2CPP_JuFeng_Protocol_Map_2026-11-29.md`
  - `index.md`, `log.md`
- `Puzzles_and_Survival/Specification/`
  - `Project_Authorization_and_Autonomous_Execution.md`
  - `index.md`, `log.md`
- Root `index.md`, `log.md`.

These are historical evidence and provenance. They are not current operational authority. In particular:
- The 2026-11-27 checkpoint contains a historical user authorization for bounded testing and in-game resource use; that is not a blanket authorization for every later task, purchase, or production rollout.
- The 2026-11-28 route records Debian IRBIS as the USB ADB host and Redmi 10C as the target; current device identity must still be read from the 2026-12-02 device register.
- The 2026-11-29 reverse-engineering files are quarantined historical research references, not permission to continue reverse engineering or to use private APIs.

## 11. Terms and compliance gate — must be resolved before game automation

The current official [37Games Terms of Use](https://gpassport.37games.com/center/servicePrivacy/service) includes a prohibition in section 6(18) on using, developing or distributing bots, unauthorized scripts/scrapers and unauthorized third-party software that provides automated access to or use of the Services.

This language is broad enough that automated screen capture, OCR-driven navigation and bounded in-game claims may still fall within the automated-access restriction. A read-only label does not automatically make an automated client compliant.

A historical 2026-11-27 checkpoint records the user's statement that support had agreed to personal research. The inspected project records do not contain the original written authorization, its exact scope, expiry or permitted technical methods. Therefore it cannot currently be used as proof that the present Orchestrator/Worker automation is authorized.

**Compliance status: UNVERIFIED / STOP for expanding automated game access.** Before adding or enabling automated interaction with the live game, attach and review written 37Games authorization that explicitly covers the actual system, methods, account(s), read-only capture/navigation, claims and any state-changing operations. Do not promise that an account is ban-proof. This gate does not prevent documentation, source consolidation, synthetic tests, offline analysis or a manual-input companion that does not automate access to the game.

## 12. Conflicts and reconciliation backlog

| Topic | Conflicting records | Current resolution |
|---|---|---|
| PnS Worker registration | 2026-12-01 memory says legacy-only / new registry empty; 2026-12-02 live schema has one enabled PnS Worker | New live read-back supersedes the older checkpoint |
| PnS task queue | Earlier checkpoint says queue empty; live schema now has 13 tasks and 108 events | Use current live counts; preserve earlier checkpoint as history |
| Operator owner | Architecture checkpoint initially said no owner; later live checkpoint records owner bootstrap | Owner is present; do not expose Auth identifiers in this map |
| Worker capability | Architecture 0.2 says read-only; live capability says `read_only=false`, `bounded_claims_only=true` | Policy drift; reconcile before new automation |
| Schedule model | Architecture defines `pns_schedules`; live table empty, pg_cron job 5 active | Document actual cron implementation; do not assume schedule rows exist |
| Legacy/new schedules | Legacy daily routine at 00:00 Moscow and PnS daily quests at 03:15 Moscow are both active | Separate queues; design an explicit cutover/deduplication plan |
| Daily task result | Task status succeeded, but `daily_claims_completed=0` | Transport success only; objective not completed |
| Screenshot evidence | Snapshot/OCR pass captured, bitmap absent from stored JSON | Real image evidence storage remains unimplemented |
| Python engine | Source tests passed in November; live Worker was observer and offline | Do not infer current runtime availability from old CI |
| Research/automation | Historical personal research approval vs current 37Games Terms | Written authorization scope not present in inspected records; compliance gate remains open |

## 13. Recommended continuation sequence

This is a documentation and engineering sequence, not authorization to operate the game.

1. **Freeze this source map as the navigation point.** Keep the source branch, commit SHA and date beside every future checkpoint.
2. **Reconcile the architecture contract.** Decide whether the product is a compliant informational companion or whether written game-publisher authorization exists for automated game access. Until then, no expansion of live game automation.
3. **Reconcile policy drift.** Compare Architecture 0.2, task contracts, Android `ScenarioSafetyPolicy`, live Worker capabilities and daily-quest scenario payloads. Make the same safety model explicit in all layers.
4. **Unify the Git integration path.** Compare the Orchestrator core/API/schema/UI branches with the daily-quest branches. Produce one integration plan and tests; do not merge the current draft PR stack blindly.
5. **Separate task transport from objective verification.** Ensure a successful Worker report cannot mark a quest objective verified without independent postcondition evidence.
6. **Finish evidence architecture.** Decide whether image evidence is necessary and, if permitted, design private bounded storage and authenticated retrieval separately from the existing JSON evidence.
7. **Reconcile schedules.** Document legacy job 3 and PnS job 5, idempotency, duplicate-run prevention, pause controls and rollback before any cutover.
8. **Keep the Python engine as a separate source lineage** until an explicit port/reuse decision is made. Do not import its runtime database, .env, tokens or local machine state.
9. **Preserve historical archives unchanged.** Link them with hashes and provenance; do not overwrite old checkpoints with current status.

## 14. Canonical source links

### PnS code and architecture
- [psurvival-bot repository](https://github.com/drvladcepeche-maker/psurvival-bot)
- [Umbrella architecture branch](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-survival-orchestrator-0.1)
- [Core branch](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-survival-orchestrator-core-0.1)
- [Operator API branch](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-orchestrator-api-0.1)
- [Schema branch](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-orchestrator-psurvival-schema-0.1)
- [Operator UI branch](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-operator-ui-0.1)
- [Android PnS Worker branch](https://github.com/drvladcepeche-maker/psurvival-bot/tree/integration/pns-worker-client-0.1)
- [Daily quests integration baseline](https://github.com/drvladcepeche-maker/psurvival-bot/tree/integration/pns-daily-quests-ready-0.1)
- [Autonomous daily quest engine](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-autonomous-daily-quest-engine-0.1)
- [Daily quests Worker fixes](https://github.com/drvladcepeche-maker/psurvival-bot/tree/feat/pns-daily-quests-worker-0.1)
- [2026-12-02 task checkpoint](https://github.com/drvladcepeche-maker/psurvival-bot/blob/checkpoint/pns-task-01d75c93-2026-12-02/docs/checkpoints/2026-12-02-pns-task-01d75c93.md)
- [Live Operator page](https://drvladcepeche-maker.github.io/psurvival-bot/operator/)

### Python engine and research
- [psurvival-engine repository](https://github.com/drvladcepeche-maker/psurvival-engine)
- [Recovery/preflight branch](https://github.com/drvladcepeche-maker/psurvival-engine/tree/recovery/2026-11-27-runtime-preflight)
- [Linux USB/ADB branch](https://github.com/drvladcepeche-maker/psurvival-engine/tree/feature/linux-usb-adb-android-platform)
- [Official 37Games Terms of Use](https://gpassport.37games.com/center/servicePrivacy/service)

---

**Update rule:** any future project checkpoint must update this document or link a new dated addendum, identify the exact source branch/commit, and distinguish LIVE, GITHUB, MEMORY, HISTORICAL and UNVERIFIED facts. Never silently replace historical evidence or treat a planned feature as deployed.


---

## Continuation addendum — 2026-12-03

This addendum supersedes the earlier current-status conclusions in §§4, 5.3–5.4, 7, 11–13 where they conflict with the later project decisions and live changes below. The dated 2026-12-02 observations remain preserved as historical evidence.

### Authorization and operating basis

Osiris Memory project `psurvival-bot` contains the recovered source record `Project_Authorization_and_Autonomous_Execution.md` (memory entry `f4cc1650-dbe6-40e4-ab64-b9b2cec5c3bd`). It records the user's statement that they contacted 37Games support, disclosed the personal research/development purpose and received permission to continue. The record explicitly accepts that statement as the project's working basis, says not to repeatedly request the lost correspondence or re-open the question during ordinary technical work, and records the user's permission to use in-game resources and diamonds as necessary for personal testing.

The user reconfirmed on 2026-12-03 that the support-permission question is closed positively. Continue within the recorded personal-use and testing scope. Do not make independent-verification claims about a written support document; the source records the user's report and the accepted working assumption. Do not treat the absence of the lost correspondence as a development blocker. Real-money purchases and actions outside the project/test scope remain excluded by the authorization record.

### Worker access model

The user clarified on 2026-12-03 that the Android Worker requires full game-interface interaction; the completed read-only test phase is not the target runtime mode. The PnS Worker client capability declaration has been updated to `read_only=false` and `bounded_claims_only=false` in commit `01212d7758542332f2160cb3426562f0a9e2155f`.

This is a Worker capability declaration, not a claim that every daily-quest adapter is already implemented. Quest/action eligibility remains governed by the APK-derived catalog and the existing daily-quest scenario matrix. The Worker must not invent targets, costs, quest types or postconditions.

### Git integration completed

PR [#38](https://github.com/drvladcepeche-maker/psurvival-bot/pull/38), “Integrate autonomous daily-quest engine into PnS Orchestrator”, was merged into `feat/pns-survival-orchestrator-0.1` on 2026-12-03.

- Merge commit: `dcb90e778034442a95657e8e2158826d8fe4ff46`.
- The umbrella branch now contains the autonomous daily-quest planning code, APK-catalog quest identity mapping, action-policy and dispatch-ledger components, target/resource parsers, scenario matrix, and the canonical Orchestrator README/architecture/live-baseline documents.
- The branch also preserves the historical source map and audit files.
- The separate PR stack #30–#37 remains distinct; do not claim that those PRs were individually merged or that this source merge deployed production functions or installed a new APK.

The owner directed that the previously completed test stages not be repeated in this continuation. No new test run is claimed here.

### Production scheduler reconciliation

Live pg_cron read-back after the change:

| Job | Schedule | State |
|---|---|---|
| `pns-daily-00-moscow` (job 3, legacy Telegram queue) | 00:00 Europe/Moscow | Disabled |
| `pns-daily-quests-redmi10c-0315-moscow` (job 5, PnS queue) | 03:15 Europe/Moscow | Active |

Job 3 was disabled with `cron.alter_job(3, active := false)`; its definition, queue history and records were preserved. Job 5 remains the sole active daily PnS scheduler. The `psurvival.pns_schedules` table remains empty; production scheduling is still implemented by the active pg_cron job, not by a schedule-table row.

### Evidence method and daily-quest implementation status

For scenario development, the user directed that the extracted game APK, on-device OCR output/bounds and existing checkpoints/evidence are sufficient in combination; a separately persisted screenshot bitmap is not a prerequisite for this work.

The merged source includes the APK-derived quest catalog mapping and the existing OCR/resource/target-resolution components. The remaining engineering work is to connect the Orchestrator's declarative intents to the Worker execution path and implement the reviewed UI adapters from `docs/daily-quest-scenario-matrix.md`. The current code still does not establish that all gameplay adapters are implemented or that a quest objective was completed. Preserve the matrix's exact Candidate/Hold/Block classifications and its target, cost, queue, dispatch-ledger and postcondition requirements. Do not add scenario families from inference.

### Next continuation

1. Wire `daily_quests_autonomous` and the Orchestrator plan into the PnS Worker execution path.
2. Implement the existing matrix adapters in its documented order, beginning with building upgrade, technology research and troop training; use only the APK catalog, current OCR geometry and the recorded live checkpoint.
3. Preserve strict target identity, exact ordinary-resource cost/balance checks, queue checks, one-action dispatch receipts and post-action verification. The known Recruitment Base level 6 versus Shooter Camp level 16 mismatch remains a hard stop for that particular building target until the exact target is resolved.
4. Keep gathering, alliance help, held quest types and blocked quest types at their existing matrix classifications; do not infer missing selectors or costs.
5. Update the live worker registry only after the updated client is installed and its authenticated heartbeat reports the new capability declaration. Source changes alone do not change the live Worker.


### Scenario catalog reconciliation — 2026-12-03

The existing `shooter_camp_roundtrip` route was consolidated from the legacy Telegram scenario catalog into the PnS-owned scenario catalog as `inspect_shooter_camp`. The PnS task contract and Android `ScenarioSafetyPolicy` now agree on the exact read-only 16-step route. Because it uses physical coordinates, the Worker rejects execution unless the display is exactly 720×1650 (Redmi 10C). The route opens the Shooter Camp card and returns to city; it does not upgrade or spend resources.

The PnS task-contract source also had three literal escaped-newline artifacts corrected. This is source-only; the production Orchestrator v8 has not been redeployed.
