---
title: PnS Survival Orchestrator — Architecture 0.1
status: draft
scope: Puzzles & Survival only
baseline_branch: release/worker-1.0.6-quests
---

# PnS Survival Orchestrator — Architecture 0.1

## 1. Purpose and hard boundary

PnS Survival Orchestrator is the independent control plane for Puzzles & Survival. It owns game-specific observation, quest interpretation, planning, scheduling, task creation, Worker dispatch, result validation, evidence retention and recovery decisions.

It is completely independent of Osiris Orchestrator. This is a hard architecture constraint.

PnS MUST NOT call, poll, import, embed or depend on Osiris Orchestrator APIs, workers, agents, queues, task tables, schemas, credentials, tokens, runtimes or services. It MUST NOT use Osiris as transport, broker, scheduler, identity provider or fallback. It MUST NOT share a database, queue, auth principal, credential, signing key, runtime process or execution dependency with Osiris Orchestrator. PnS must continue to operate when Osiris is unavailable.

The existing PnS Supabase project ref xevqbgjtxuveeqaiacvm (moi-kontakty) is distinct from the Osiris Memory project ref tscsenfbbogsnipqgrfm. PnS stays in its own project boundary; no new paid infrastructure is assumed. Basic Memory may store documentation/checkpoints only; it is not a runtime dependency or task channel.

## 2. Verified starting point

Repository: drvladcepeche-maker/psurvival-bot.
Baseline: release/worker-1.0.6-quests.

Verified existing components:
- Telegram Edge Function receives commands and creates PnS jobs.
- psurvival-worker Edge Function authenticates a device bearer token by SHA-256 hash and implements claim, heartbeat, complete and fail.
- Android AccessibilityService Worker polls that API, validates named scenarios against ScenarioSafetyPolicy, executes UI steps and reports results.
- Existing tables: psurvival_bot_profiles, psurvival_bot_devices, psurvival_bot_jobs, psurvival_bot_job_events.
- The queue has leases, retry limits, idempotency keys and an append-only event table. However, task ownership is coupled to telegram_user_id and chat_id.
- Android settings tell the operator to obtain Worker ID/token from Telegram; the client is pinned to the existing worker endpoint and token prefix psw_.
- Edge Functions are request-scoped; the Android Worker is the execution endpoint and polls independently.
- PnS scenario catalog, OCR, screen classifier, quest extractor and Android safety policy are game-domain components to preserve.

Read-only live metadata at inspection time: profiles 3 rows, devices 1, jobs 131, job events 313. No row payloads or secrets are included here.

## 3. Target architecture

### PnS domain/control plane
Owns the versioned quest/scenario catalog, game observations, OCR and screen-classifier normalization, quest extraction, planning policy, task lifecycle, scheduling, bounded retry/recovery and result verification.

Reuse existing Supabase Edge Functions and PostgreSQL facilities where they are adequate. Do not add a persistent server, agent framework, external broker or hosting service unless a measured blocker proves it necessary.

### PnS task API
The new PnS-specific API is the only command/task ingress. It is not Telegram.

It must authenticate a PnS operator; validate task type, target game package, scenario/catalog version, safety class, payload schema, idempotency key and execution limits; create a task and event; expose task status/history and evidence metadata; and support race-safe cancellation before execution.

Operator UI/CLI is a presentation layer, separate from the task engine. Telegram is not a required UI or command transport.

### PnS Worker API
Android Worker communicates directly with the PnS Worker API over HTTPS. It authenticates with its own PnS device token, heartbeats, advertises bounded capabilities/version, claims only tasks in its owner/device scope, renews leases, submits progress/evidence and reports structured completion/failure.

The Worker must not know about Telegram, Osiris or generic orchestration frameworks. No cross-project credentials are accepted.

### PnS persistence
Proposed logical entities (not applied migrations):
- pns_owners: PnS operator principal, independent of Telegram IDs;
- pns_workers: device identity, token hash, enabled state, capabilities and heartbeat;
- pns_tasks: owner, payload, priority, schedule, status, idempotency key, lease, attempts and result;
- pns_task_events: append-only lifecycle/progress events;
- pns_schedules: PnS-only schedules and next-run state;
- pns_scenarios: reviewed, versioned templates and safety class;
- pns_evidence: bounded references, hashes and metadata for OCR/classifier/UI snapshots.

Do not repurpose Telegram-coupled tables in place. Keep legacy tables intact during migration. Validate physical schema, PostgREST exposure, RLS, grants, migrations and data baseline before implementation. A PnS-prefixed namespace in the existing PnS project is preferred for coexistence; it is not an Osiris shared database.

## 4. Identity and trust

Telegram identity is not the PnS system identity.

Introduce a stable PnS owner/principal identifier unrelated to Telegram numeric IDs. Bind every Worker to that principal and a unique Worker ID. Store only token hashes; display a newly issued token once. Use short-lived, single-use enrollment codes issued through an authenticated PnS control plane. Enforce owner/device/task binding on every claim, heartbeat, progress, completion and failure. Reject mismatched, disabled, revoked, expired and cross-owner requests. Use PnS-only secrets and keys; never reuse Osiris credentials or Telegram bot secrets.

The operator authentication UX (existing Supabase Auth account versus another PnS-only mechanism) remains an implementation gate. Validate the existing Auth setup before issuing credentials; do not assume Telegram login.

## 5. Task lifecycle and delivery

Minimum lifecycle: created → queued → leased/running → succeeded | failed | cancelled; game objective verification is a separate state.

Required controls:
- transactional claim with row locking; concurrent Workers cannot claim one task twice;
- lease expiry and bounded recovery;
- idempotent task creation, claim retry and terminal reports;
- no blind re-execution after ambiguous/partial execution;
- append-only events for every state transition;
- strict owner/device scope on all operations;
- versioned payload schema and maximum sizes;
- bounded attempts/backoff and terminal failure;
- distinguish ACCEPTED, QUEUED, RUNNING, SUCCEEDED, FAILED and VERIFIED.

Worker-reported completion is not proof that the game objective was achieved. The Orchestrator validates postconditions/evidence before marking VERIFIED.

## 6. Game domain and safety

Preserve the PnS-specific cycle:
1. Observe the actual game screen.
2. Classify screen and confidence.
3. Extract OCR, quest rows, progress and evidence.
4. Normalize observations against the versioned quest catalog.
5. Evaluate task eligibility under policy.
6. Build a reviewed, bounded scenario.
7. Dispatch one task to Worker.
8. Validate result and game-state evidence.
9. Decide whether another task is safe and useful.

Initial acceptance scope remains read-only observation/navigation. Do not add reward claims, purchases, resource spending, troop training, building upgrades, battles, marches or other state-changing gameplay. Named scenarios remain pinned by Android safety policy; unknown/altered steps fail closed. Never bypass screen guards when OCR/classification is uncertain.

Preserve bounded failure evidence: OCR text, classifier output, expected/actual screen, selector match count/confidence/bounds, tap coordinates and failing step. Redact secrets and enforce payload/retention limits.

[10013] is an expected transient VPN interruption: reconnect the existing VPN, restore the game session, and resume only after the actual screen is verified. Do not spend disproportionate effort diagnosing this code or alter router/VPN/Xray configuration because of it.

## 7. Scheduling

Use existing Supabase/Postgres scheduling facilities if available and configured for this project. Scheduler creates PnS tasks; it never performs game UI actions itself. Each run needs a deterministic idempotency key, owner/Worker/task/policy version, eligibility checks, bounded one-run/one-task semantics, an event and a recorded outcome. Pause/disable controls are PnS-owned. No Osiris scheduler, cron, agent, queue or monitor is involved.

## 8. Migration and coexistence

No big-bang cutover:
1. Inventory and baseline live migrations, deployed Edge Function versions, Worker package/version, RLS/grants, schedules and current jobs.
2. Implement PnS-only schema/API alongside legacy tables. No destructive migration or rewriting Telegram history.
3. Add PnS Worker API and enrollment protocol; preserve the old API during canary.
4. Update Android Worker to support the PnS endpoint and token type. Do not remove the old endpoint until the new Worker is verified.
5. Prove auth isolation, owner scoping, duplicate protection, leases, evidence limits, recovery and terminal reconciliation with synthetic tests and read-only observations.
6. Run a controlled PnS-only canary. No state-changing gameplay.
7. Cut over command ingress only after acceptance criteria pass.
8. Telegram may remain temporarily as a non-authoritative notification/legacy interface. It is not a task ingress in the target architecture. Remove/disable its command path only after replacement acceptance and user-facing behavior verification.

Rollback pauses new PnS task creation and returns to the preserved legacy path. Never automatically replay ambiguous in-flight tasks.

## 9. Acceptance criteria

- No runtime, identity, database, queue, credential, network or deployment dependency on Osiris Orchestrator.
- Tasks can be created without Telegram.
- Android Worker authenticates and claims PnS tasks directly.
- Telegram identity/secrets are absent from new task ownership and Worker-auth.
- Cross-owner/Worker access is rejected.
- Duplicate create/claim/report requests are safe and idempotent.
- Lease expiry and partial execution are tested.
- Evidence is retained on success and failure within strict bounds.
- Actual game postconditions are verified; HTTP 200 and Worker self-report alone are insufficient.
- Legacy jobs/history and old Worker path remain intact until cutover gates pass.
- Exact candidate commit passes tests, migration dry-run, RLS/grant review and read-back.

## 10. Open implementation gates

1. Preserve the reconciled migration provenance and verify exact schema/function state before each new DDL change.
2. Inspect RLS/grants, pg_cron jobs and PnS Worker enrollment metadata without exposing tokens or unrelated contact data.
3. Decide PnS operator authentication and pairing flow after inspecting existing Supabase Auth.
4. Define task/evidence JSON contracts and size limits.
5. Implement and test in an isolated development path before production migration.
6. Establish no-cost test capacity. Do not create paid infrastructure, increase billing, add a card or use Osiris infrastructure as a substitute.

## 11. Baseline references

- Repository: https://github.com/drvladcepeche-maker/psurvival-bot
- Baseline branch: release/worker-1.0.6-quests
- PnS Supabase project: xevqbgjtxuveeqaiacvm
- Worker API: supabase/functions/psurvival-worker/index.ts
- Android Worker: app/src/main/java/com/psurvival/worker/WorkerAccessibilityService.kt
- Safety policy: app/src/main/java/com/psurvival/worker/ScenarioSafetyPolicy.kt
- Scenario catalog: supabase/functions/telegram-bot/scenarios.ts
- Queue migrations: 20261025010000_psurvival_bot_persistent_queue.sql, 20261025013000_psurvival_bot_device_ownership.sql, 20261025020000_psurvival_bot_expired_lease_recovery.sql
- PR #29 aligns repository source/tests with the actual menu word «Квесты». Independent read-back of deployed telegram-bot v54 confirms the live scenarios.ts already uses «Квесты»; PR #29 itself remains Open/Draft/unmerged.

## Status

Architecture 0.1 is a source-backed design draft. No schema migration, Edge Function deployment, credential issuance, Worker update, task enqueue, gameplay action or production mutation has been performed by this document.


## Owner decision update — 2026-12-03

This update supersedes the earlier read-only-only operating scope in sections 6 and 8.

- The project owner confirmed that developer-support permission for personal research/development is accepted as the project's working basis. The corresponding Osiris Memory authorization record is `psurvival-bot / Project_Authorization_and_Autonomous_Execution.md`. Do not repeatedly request the lost support correspondence during ordinary technical work.
- The Android Worker must support full game-interface interaction. Read-only mode was the completed initial test phase, not the target operating mode.
- Worker capability metadata is `read_only=false` and `bounded_claims_only=false` in the current source branch. The live Worker registry remains on the last reported client capabilities until the updated APK is installed and sends a new authenticated heartbeat.
- Full UI capability does not mean that unknown quest types, unknown targets, purchases, or unverified action costs may be inferred. The APK-derived quest catalog and `docs/daily-quest-scenario-matrix.md` remain the exact action classification and adapter requirements.
- The owner states that the project's test stages have already passed and explicitly directed that they not be repeated in this continuation. No new test run is claimed.
- PR #38 was merged into the umbrella branch on 2026-12-03; this does not itself deploy Edge Functions or install a new Android APK.
