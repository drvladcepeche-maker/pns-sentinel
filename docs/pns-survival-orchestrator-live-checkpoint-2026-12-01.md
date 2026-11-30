---
title: PnS Survival Orchestrator — Live Checkpoint 2026-12-01
status: owner_bootstrapped_operator_session_pending
scope: Puzzles & Survival only
supabase_project: xevqbgjtxuveeqaiacvm
database_schema: psurvival
---

# PnS Survival Orchestrator — Live Checkpoint

## Accepted architecture
The user selected a dedicated PostgreSQL schema `psurvival` inside existing Supabase project `moi-kontakty`. PnS owns its own persistence, API, Worker credentials, queue and game-domain lifecycle. It has no runtime/API/queue/database/identity/credential/scheduler/execution dependency on Osiris Orchestrator. Basic Memory is documentation only.

## Production foundation
- Applied migrations: `20261130231635`, `20261130231647`, `20261130231650`.
- Schema contains 7 tables and 17 indexes; RLS enabled on all seven.
- Only service_role has schema/table/routine access; anon/authenticated have no schema USAGE.
- PostgREST exposes `public, psurvival`.
- Edge Functions deployed: `pns-orchestrator` v2 (JWT required), `pns-worker` v2 (custom PnS token auth).
- Worker health returned 200; invalid pairing code returned expected 401; unauthenticated operator request returned 401.

## Owner bootstrap — confirmed 2026-12-01
User explicitly selected Supabase Auth account `dr.vlad.cepeche@gmail.com` as the PnS owner.
- Auth user ID: `35860231-a353-4269-a1c3-6394bfea4cc0`.
- Exactly one matching Auth user was found.
- Inserted `psurvival.pns_owners(owner_id, status='active')`.
- Read-back confirmed exactly this owner and active status.
- `pns_workers` remains empty; `pns_pairing_codes` remains empty. No pairing code or Worker credential was issued.

## Next authorization gate
The operator Edge Function validates the user's Supabase access JWT through `/auth/v1/user`, then resolves the active owner row. The connected Supabase management/MCP session is not an end-user Auth JWT and must not be reused or substituted. Do not bypass the operator API by directly inserting pairing codes or minting a Worker token with service-role SQL.
Next step: use a normal authenticated PnS operator session for the selected Auth account to call `pns-orchestrator` action `create_pairing_code` (single-use, 300-second TTL). Do not ask the user to paste tokens/passwords into chat. If no user session is available to the agent, ask the user to sign into the PnS operator surface or provide an approved session handoff mechanism.

## Legacy preservation
Legacy Telegram tables remain intact: profiles 3, devices 1, jobs 131, job_events 313. Cron job 3 remains active and unchanged. Telegram functions and old Android Worker are untouched. No gameplay action or endpoint cutover occurred.

## Validation
- PGlite lifecycle/schema/access tests: 13/13 passed.
- Legacy scenario tests: 8/8 passed.
- Deno type-check and changed-file formatting passed.
- Owner insert and read-back verified.
- No Android Worker pairing/enrollment, no new task, no Telegram cutover.
