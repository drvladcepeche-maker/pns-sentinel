---
title: PnS Survival Orchestrator — Architecture 0.2
status: implementation_draft
scope: Puzzles & Survival only
supabase_project: moi-kontakty
database_schema: psurvival
---

# PnS Survival Orchestrator — Architecture 0.2

## 1. Ownership and system boundary

PnS Survival Orchestrator is the independent game control plane for Puzzles & Survival. It owns its game-domain catalog, observations, planning rules, task lifecycle, scheduler, Worker identity, API, evidence, verification and recovery.

The system is owned by the same project owner as the surrounding ecosystem. Shared ownership does not create shared execution logic or cross-system dependencies.

Hard boundary: PnS has no runtime, API, queue, identity, database, credential, scheduler, agent, deployment or execution dependency on Osiris Orchestrator. No PnS component calls, polls, imports or routes through Osiris. PnS continues operating independently of Osiris availability.

Basic Memory may hold project documentation and checkpoints only. It is not a runtime dependency, identity provider, command channel or task transport.

## 2. Infrastructure placement

PnS uses the existing Supabase project `moi-kontakty` (`xevqbgjtxuveeqaiacvm`) to avoid paid infrastructure and unnecessary new services.

All new Orchestrator persistence objects and RPCs belong to the dedicated PostgreSQL schema `psurvival`. The schema is added to the PostgREST exposed-schema list so PnS Edge Functions can address it using `Accept-Profile: psurvival` and `Content-Profile: psurvival`.

Access model:
- `service_role` receives schema usage and the table/routine privileges required by PnS Edge Functions.
- `anon` and `authenticated` receive no schema usage, table grants or routine execution.
- RLS is enabled on all PnS tables as defense in depth; no end-user direct table access is granted.
- Edge Functions perform PnS-specific authentication and ownership checks before calling the schema.
- No new objects are created in `public`; existing PnS Telegram tables and unrelated ecosystem tables remain there unchanged.

This is logical isolation inside one Supabase project, not a separate physical database. It shares the PostgreSQL instance, Supabase Auth service, Edge Function platform and project lifecycle by the user's explicit decision.

## 3. Components

### PnS domain layer
- Canonical, versioned scenario catalog and strict task contract.
- Screen classification, OCR normalization and quest extraction.
- Planning and eligibility rules for reviewed read-only scenarios.
- Objective verification distinct from Worker transport success.

### PnS Operator API
- Edge Function: `pns-orchestrator`.
- Supabase Auth JWT required.
- Resolves the authenticated user to an active PnS owner record.
- Creates, lists, reads and cancels owner-scoped tasks.
- Issues short-lived one-time Worker pairing codes and revokes PnS Workers.

### PnS Worker API
- Edge Function: `pns-worker`.
- Custom PnS device bearer token; no Telegram or Osiris credential.
- Single-use enrollment, heartbeat, atomic task claim, lease renewal, progress and terminal reports.
- Worker tokens are random, shown once and stored only as SHA-256 hashes.

### PnS persistence
Schema `psurvival` contains:
- `pns_owners`
- `pns_workers`
- `pns_pairing_codes`
- `pns_tasks`
- `pns_task_events`
- `pns_task_evidence`
- `pns_schedules`
- owner-scoped lifecycle RPCs for creation, pairing, enrollment, claim, heartbeat, reporting, cancellation, progress and revocation.

The legacy `public.psurvival_bot_*` tables are not renamed, copied, deleted or repurposed. They remain available during migration and rollback.

## 4. Identity and authorization

The operator principal is a Supabase Auth user mapped to a separate `psurvival.pns_owners` record. PnS owns its owner status and authorization semantics; Telegram numeric IDs and chat IDs are not used.

Each Worker is bound to one PnS owner. Pairing codes are hashed, short-lived and single-use. Every Worker operation revalidates enabled/revoked state, owner scope and current task lease. Cross-owner access is rejected.

First-owner bootstrap is a separately controlled setup step. No anonymous self-registration or public first-owner claim is permitted. No operator row or Worker token is issued by the schema migration.

## 5. Task and evidence lifecycle

Task transport state: queued → running/leased → succeeded | failed | cancelled.

Objective verification is separate: pending → verified | inconclusive.

The Worker cannot mark a game objective VERIFIED. The Orchestrator must inspect bounded evidence and scenario-specific postconditions. Duplicate create/report operations are idempotent; concurrent claims use transactional row locking; lease expiry is bounded; ambiguous execution is never blindly replayed.

Evidence is structured JSON with strict item and byte limits. Success and failure evidence are both retained. Raw screenshots are outside the initial API contract.

## 6. Game safety

Initial scope is read-only game observation and navigation using the reviewed scenario catalog. No reward claims, purchases, resource spending, troop training, building upgrades, battles or marches are introduced.

The Android `ScenarioSafetyPolicy` remains authoritative for exact scenario steps and screen guards. Unknown or modified steps fail closed.

Error `[10013]` is treated as an expected transient interruption from the unstable VPN: reconnect the existing VPN, restore the game session, verify the actual screen and continue. It does not justify router, global VPN, Xray or routing changes.

## 7. Scheduling and legacy coexistence

The new PnS scheduler is PnS-owned and creates tasks only. It never performs game UI actions. The existing Telegram-coupled cron job and Telegram Edge Function remain unchanged during the migration.

Telegram is not the target task ingress. It may remain temporarily as a legacy/notification interface until the PnS Operator API and Worker API pass acceptance and a controlled canary succeeds.

## 8. Rollout gates

1. Preserve legacy tables, jobs, Telegram functions and the installed Worker.
2. Apply only additive schema migrations to `psurvival`.
3. Deploy the PnS Operator and Worker Edge Functions with separate auth modes.
4. Bootstrap exactly one authorized PnS owner; do not issue Worker tokens until the owner is verified.
5. Test API schema routing, service-only grants, RLS, JWT rejection, Worker token rejection, owner isolation, idempotency, claim concurrency, leases, evidence bounds and recovery.
6. Update the Android Worker to the PnS endpoint and PnS token format; preserve the legacy endpoint during canary.
7. Verify game postconditions on read-only scenarios.
8. Retire Telegram task ingress only after acceptance; keep rollback available.

## 9. Acceptance criteria

- New Orchestrator tables and RPCs exist only in `psurvival`.
- No runtime or credential dependency on Osiris Orchestrator.
- No direct `anon` or `authenticated` access to the schema.
- Operator API derives owner from verified Supabase Auth JWT.
- Worker API authenticates PnS-only device tokens.
- Cross-owner access, duplicate execution and stale lease use are rejected.
- Failure evidence is retained and bounded.
- Legacy Telegram state and cron remain intact until cutover.
- No state-changing gameplay is performed by the initial canary.

## Production checkpoint — 2026-12-01

The additive schema migrations are applied in `moi-kontakty`:
- `20261130231635` / `20261201000000_pns_survival_orchestrator`
- `20261130231647` / `20261201010000_pns_orchestrator_api_hardening`
- `20261130231650` / `20261201020000_pns_orchestrator_lease_audit`

Read-back confirms seven `psurvival` tables, 17 indexes, RLS enabled on all seven tables, `service_role` access, and no `USAGE` for `anon` or `authenticated`. PostgREST is configured with `pgrst.db_schemas=public, psurvival`.

Deployed PnS Edge Functions:
- `pns-orchestrator` version 2, `verify_jwt=true`.
- `pns-worker` version 2, `verify_jwt=false` with its own PnS bearer-token validation.

Live smoke tests: Worker health returns 200; a syntactically valid but nonexistent pairing code returns the expected 401 `pairing_code_invalid_or_expired`; unauthenticated operator API returns 401. This confirms the Worker API reaches the new PostgREST schema and the operator JWT gate is active.

Legacy baseline read-back after migration: `psurvival_bot_profiles` 3 rows, `psurvival_bot_devices` 1, `psurvival_bot_jobs` 131, `psurvival_bot_job_events` 313. Legacy cron job 3 remains active and unchanged. No old data was migrated, deleted or rewritten.

The PnS owner table is empty. No operator account has been selected or bootstrapped, no pairing code or Worker token has been issued, no Android Worker has been switched, and no Telegram/legacy cutover has occurred.

## Status

Architecture 0.2 reflects the user's decision to use a dedicated `psurvival` schema inside `moi-kontakty`. Local PGlite lifecycle/access tests passed (13/13); the legacy scenario suite passed (8/8); Deno type-check and formatting passed for the changed PnS files. Production schema and Edge Functions are deployed as described above. Owner bootstrap, valid Worker enrollment, Android Worker migration and Telegram cutover remain separate rollout steps.
