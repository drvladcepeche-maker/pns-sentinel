---
title: PnS Survival Orchestrator — Live Checkpoint 2026-12-01
status: deployed_foundation_owner_bootstrap_pending
scope: Puzzles & Survival only
supabase_project: xevqbgjtxuveeqaiacvm
database_schema: psurvival
---

# PnS Survival Orchestrator — Live Checkpoint

## Accepted architecture
The user selected a dedicated PostgreSQL schema `psurvival` inside the existing `moi-kontakty` Supabase project. This is logical isolation inside the shared project, consistent with common ownership of the ecosystem. PnS owns its own persistence, APIs, Worker tokens, task lifecycle and game-domain rules.

Hard boundary: PnS has no runtime, API, queue, database, auth-principal, credential, scheduler or execution dependency on Osiris Orchestrator. Basic Memory is documentation only, not a PnS runtime/task channel.

## Applied migrations
- `20261130231635` — `20261201000000_pns_survival_orchestrator`
- `20261130231647` — `20261201010000_pns_orchestrator_api_hardening`
- `20261130231650` — `20261201020000_pns_orchestrator_lease_audit`

Read-back:
- Schema `psurvival`: 7 tables, 17 indexes.
- RLS enabled on all 7 tables.
- `service_role` has schema usage and table/routine privileges.
- `anon` and `authenticated` have no schema usage.
- PostgREST `pgrst.db_schemas=public, psurvival`.
- New tables are empty; no owner or Worker record exists.

## Deployed APIs
- `pns-orchestrator` v2, JWT required.
- `pns-worker` v2, custom PnS bearer-token authentication.
- Both route REST/RPC calls to `psurvival` using profile headers.
- Smoke tests: Worker health 200; nonexistent pairing code returns 401 `pairing_code_invalid_or_expired`; unauthenticated operator request returns 401.

## Legacy state preserved
- `public.psurvival_bot_profiles`: 3 rows.
- `public.psurvival_bot_devices`: 1 row.
- `public.psurvival_bot_jobs`: 131 rows.
- `public.psurvival_bot_job_events`: 313 rows.
- Legacy cron job 3 remains active at `0 21 * * *`, unchanged.
- Legacy `telegram-bot` v54 and `psurvival-worker` v27 remain untouched.
- No Android APK update, Worker endpoint switch, pairing/token issuance, queue insertion, gameplay action, Telegram cutover or legacy scheduler change.

## Validation
- PGlite lifecycle/schema/access tests: 13 passed / 0 failed.
- Legacy scenario tests: 8 passed / 0 failed.
- Deno type-check passed for both new Edge Functions and domain dependencies.
- Deno format check passed for changed PnS files.
- Worker invalid-pairing and operator unauthenticated live smoke tests returned expected 401 responses.

## Source control
Draft PR #33: https://github.com/drvladcepeche-maker/psurvival-bot/pull/33
Branch: `feat/pns-orchestrator-psurvival-schema-0.1`
PR remains open/draft/unmerged, stacked on PR #32.

## Next blocker: operator owner identity
`psurvival.pns_owners` is intentionally empty. Two existing Supabase Auth users are present; the user must identify which account is the PnS owner, or specify another account. Do not infer ownership from GitHub identity or unrelated account labels. After owner selection: create the owner mapping, test authenticated operator API, then create one-time pairing code and enroll Worker.

## Next rollout
1. Bootstrap only the user-confirmed owner.
2. Issue one-time pairing code; enroll the Android Worker after identity confirmation.
3. Update Android Worker to the new PnS endpoint while preserving legacy endpoint for canary/rollback.
4. Test lease, progress, evidence, recovery and actual game postconditions using read-only scenarios.
5. Retire Telegram command ingress only after acceptance; keep legacy path intact until then.

## Network rule
`[10013]` is an expected transient VPN interruption. Reconnect the existing VPN, restore game session, verify the actual screen and resume. No disproportionate diagnostics or router/global VPN/Xray changes because of this code.
