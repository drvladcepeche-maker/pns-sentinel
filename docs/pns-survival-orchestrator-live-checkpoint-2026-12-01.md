---
title: PnS Survival Orchestrator — Live Checkpoint 2026-12-01
status: operator_surface_live_pending_owner_auth
scope: Puzzles & Survival only
supabase_project: xevqbgjtxuveeqaiacvm
database_schema: psurvival
---

# PnS Survival Orchestrator — Live Checkpoint

## Accepted architecture

The user selected a dedicated PostgreSQL schema psurvival inside existing Supabase project moi-kontakty. PnS owns its own persistence, API, Worker credentials, queue and game-domain lifecycle. It has no runtime/API/queue/database/identity/credential/scheduler/execution dependency on Osiris Orchestrator. Basic Memory is documentation only.

## Production database foundation

- Applied migrations: 20261130231635, 20261130231647, 20261130231650.
- Schema contains 7 tables and 17 indexes; RLS enabled on all seven.
- Only service_role has schema/table/routine access; anon/authenticated have no schema USAGE.
- PostgREST exposes public, psurvival.
- Legacy public tables remain unchanged.

## Production Edge Functions

- pns-orchestrator v3: ACTIVE, verify_jwt=true. Adds CORS only for the exact GitHub Pages origin https://drvladcepeche-maker.github.io; owner JWT validation and active-owner lookup remain in the handler.
- pns-worker v2: ACTIVE, verify_jwt=false with custom PnS bearer-token validation.
- pns-operator-ui v2: ACTIVE, verify_jwt=false; GET/HEAD redirects to the static operator page and POST returns 405. It does not issue codes or change state.
- The first pns-operator-ui v1 HTML-serving experiment was rejected because the Supabase Edge Gateway rewrote HTML responses to text/plain with sandbox CSP. Version 2 is redirect-only.

## Operator web surface — live 2026-12-01

- GitHub Pages enabled for repository drvladcepeche-maker/psurvival-bot, source branch feat/pns-operator-ui-0.1, folder /docs.
- Static page: https://drvladcepeche-maker.github.io/psurvival-bot/operator/
- Page GET returns 200 text/html; app.js returns 200 application/javascript.
- pns-operator-ui GET returns 302 to the static page; POST returns 405.
- Browser bundle contains only the Supabase publishable client key, not service_role/secret key material.
- Static page CSP allows only its own app.js and connections to this Supabase project.
- CORS smoke: exact Pages origin OPTIONS -> 204 with exact allow-origin; untrusted origin OPTIONS -> 403 without CORS permission.
- Unauthenticated pns-orchestrator POST remains 401. Gateway verify_jwt remains enabled.
- Supabase Auth preflight from the Pages origin succeeds.

## Owner bootstrap — confirmed 2026-12-01

User explicitly selected Supabase Auth account dr.vlad.cepeche@gmail.com as the PnS owner.
- Auth user ID: 35860231-a353-4269-a1c3-6394bfea4cc0.
- Exactly one matching Auth user was found.
- Inserted psurvival.pns_owners(owner_id, status='active').
- Read-back confirmed exactly this owner and active status.
- pns_workers remains empty; pns_pairing_codes remains empty. No pairing code or Worker credential has been issued.

## Next owner action

The operator page is live and ready for the selected owner to sign in directly in the browser. Do not ask the user to paste passwords or JWTs into chat. The page uses Supabase Auth email/password, clears the password input after submission, keeps access/refresh tokens in JavaScript memory only, and performs a read-only list_tasks owner check before enabling pairing.

No pairing code is created on page load or login. The owner must explicitly click Create pairing code. The code is single-use and has a 300-second TTL. After the code is issued, continue with the existing Worker pairing flow; do not bypass pns-orchestrator with service-role SQL or direct inserts.

## Legacy preservation

Legacy Telegram tables remain intact: profiles 3, devices 1, jobs 131, job_events 313. Cron job 3 remains active and unchanged. Telegram functions and old Android Worker are untouched. No gameplay action or endpoint cutover occurred.

## Validation

- PGlite lifecycle/schema/access tests: 13/13 passed locally with read permission for migrations and Deno npm cache.
- Operator UI and CORS tests: 8/8 passed locally.
- Deno type-check passed for pns-orchestrator and pns-operator-ui.
- Static app JavaScript syntax check passed.
- GitHub Pages deployment run: success.
- Live page, redirect, CORS preflight, and unauthenticated API smoke checks passed.
- GitHub Actions validate job: success for branch head 7abdb90. Android build job is still in progress; deployed-smoke is skipped.
- The initial CI failure was caused by missing read permission for Deno's PGlite npm cache. The workflow now grants read access to the migration directory and Deno npm cache.
- No Auth sign-in, pairing-code issuance, Worker enrollment, Android/device change, database write after owner bootstrap, legacy Telegram change, or gameplay action.
