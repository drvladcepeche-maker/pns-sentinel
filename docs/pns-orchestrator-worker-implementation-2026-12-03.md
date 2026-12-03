# PnS Orchestrator / Worker implementation record — 2026-12-03

## Baseline

Repository: `drvladcepeche-maker/psurvival-bot` Working copy:
`/home/debian/Downloads/pns-orchestrator-core-20261201` Branch:
`feat/pns-survival-orchestrator-core-0.1` Baseline HEAD:
`c0fbfc6f2d085bff1b5a357bc6f1e0851512c59a` Initial worktree: clean. No
commit/push/deployment was performed.

## Why this slice was selected

The existing branch had a PnS domain contract and SQL queue foundation, but the
API contract explicitly marked the operator and Worker HTTP endpoints as not
implemented. The existing `psurvival-worker` endpoint and Android client belong
to the legacy Telegram-backed queue. They must not be silently reused as the
PnS-owned API.

## Files added

- `supabase/functions/_shared/pns/runtime.ts` — shared bounded request parsing,
  response/CORS helpers, cryptographic primitives and server-side PostgREST/RPC
  client.
- `supabase/functions/pns-orchestrator/index.ts` — authenticated operator API.
- `supabase/functions/pns-worker/index.ts` — device-token Worker API.
- `supabase/migrations/20261203184100_pns_orchestrator_cancel_task.sql` — atomic
  owner-scoped cancellation and lease-checked progress RPCs.
- `supabase/migrations/20261203184030_pns_pairing_rate_limits.sql` — atomic
  pairing rate limits and aggregate abuse telemetry.
- `docs/pns-orchestrator-worker-implementation-2026-12-03.md` — this record.

## Files updated

- `supabase/config.toml` — explicit gateway JWT policy: operator endpoint
  `verify_jwt=true`; Worker endpoint `verify_jwt=false` because it validates its
  own device token.
- `.github/workflows/validate.yml` — type-checks both new endpoints, runs PnS
  migration/contract tests, and includes the `feat/**` push branch pattern.
- `supabase/functions/_shared/pns/tests/migration_test.ts` — loads the
  migrations and tests queue, pairing, rate-limit and security invariants.
- `docs/pns-survival-orchestrator-api-contract-0.1.md` — reflects implementation
  and outstanding gates.
- `README.md` — documents separation of PnS-owned endpoints from legacy Telegram
  queue.

## Operator endpoint behavior

`pns-orchestrator` requires a Supabase Auth bearer JWT. Gateway JWT verification
is enabled. The handler also resolves the token through `/auth/v1/user`, then
checks that the resulting user has an active `pns_owners` row. It does not
accept a client-supplied owner ID.

Implemented actions:

- `create_task` — strict canonical scenario validator, owner-scoped idempotent
  RPC.
- `get_task` — owner-scoped task, bounded event list and evidence metadata.
- `list_tasks` — owner-scoped bounded history.
- `cancel_task` — only queued/unleased tasks; running tasks are not
  force-stopped.
- `create_pairing_code` — cryptographically random, 5-minute, single-use code;
  only its hash is stored.
- `revoke_worker` — owner-scoped disable/revoke.

There is intentionally no endpoint for first-owner bootstrap. Initial
`pns_owners` enrollment remains a manual administrator operation.

## Worker endpoint behavior

`pns-worker` has gateway JWT verification disabled and enforces a `pnsw_`
device token in either the current 64-character lowercase-hex format or the
legacy base64url format (40–100 characters). Only the SHA-256 token hash is
queried; raw tokens are never stored or logged.

For rollout compatibility, the endpoint and Android Worker credential loader accept both the existing base64url Worker token format and new 64-character lowercase-hex tokens. New enrollments continue to issue hex tokens, and the pairing-response validator remains strict hex.

Implemented actions:

- `enroll` — exchanges a single-use pairing code for a device token, returned
  once.
- `heartbeat` — updates Worker liveness.
- `claim` — invokes the owner-scoped atomic claim/lease RPC.
- `heartbeat_task` — renews only a live lease belonging to the authenticated
  Worker.
- `progress` — invokes a transactionally lease-checked progress RPC.
- `complete` / `fail` — structured result/error plus at most five bounded
  evidence objects, delegated to the report RPC.

Enrollment abuse controls run before token creation or the enrollment RPC. The
platform-provided `cf-connecting-ip` and SHA-256 hash of the submitted code are
checked in one database RPC. Each bucket allows 8 attempts per 5-minute window;
excess attempts return HTTP 429 and `Retry-After`. If the platform client-IP
header is absent, enrollment fails closed with HTTP 503. Telemetry stores only
hashed bucket keys and aggregate counters; arbitrary invalid codes do not create
code-specific rows. The rate-limit RPC uses `SECURITY INVOKER`, is executable
only by `service_role`, and its table has RLS enabled with no client-role
grants.

The request body reader enforces a byte limit while streaming, rather than
buffering an unbounded body first.

## Database change

`pns_cancel_task(owner_id, task_id)` atomically cancels only queued tasks with
no assigned Worker, appending a `cancelled` event. A running task returns its
current status and remains untouched.

`pns_record_progress(worker_id, task_id, details)` verifies active Worker/owner,
locks the task, verifies that the task is currently running under that Worker
with an unexpired lease, and appends the progress event in the same transaction.

Both RPCs are executable only by `service_role`.

## Validation performed

Commands:

```sh
deno fmt --check supabase/functions/_shared/pns/runtime.ts supabase/functions/pns-worker/index.ts supabase/functions/pns-orchestrator/index.ts supabase/functions/_shared/pns/tests/migration_test.ts
deno check supabase/functions/pns-worker/index.ts supabase/functions/pns-orchestrator/index.ts
deno test --allow-read supabase/functions/_shared/pns/tests/
```

Results:

- Deno formatting check: PASS.
- Deno type-check for both new Edge Functions: PASS.
- PGlite migration/queue/rate-limit test plus task-contract and Telegram
  regression suites: 51 passed, 0 failed.
- All six Edge Function entrypoints type-check: PASS.
- Migration test exercises owner isolation, idempotency, claim/reclaim, lease
  expiry, one-time pairing, pairing rate-limit thresholds/window reset/aggregate
  telemetry, RPC privilege boundary, task heartbeat, progress ownership,
  evidence persistence, retry behavior, RLS/grants and cancellation semantics.

## Explicitly not done

- No migration from this branch had been applied remotely at the initial
  implementation checkpoint.
- No Edge Function was deployed.
- No secrets or credentials were read, created or changed.
- No Android source or APK was changed; no APK was installed.
- No task was enqueued to a production queue.
- No live game action was performed.
- No commit or push was made.

## Remaining gates / next sequence

1. Pairing rate limiting and aggregate abuse telemetry are implemented and
   covered by local PGlite regression tests; production deployment/live
   verification remain pending.
2. Local mock HTTP contract tests pass. The isolated live Supabase integration
   tier is prepared in CI using an ephemeral local stack; first CI execution is
   pending. Debian cannot run the stack locally because Docker daemon access is
   denied and the official CLI download failed with a TLS error. The PnS
   deployment target is the existing `moi-kontakty` Supabase project, isolated
   in the `psurvival` schema; no paid Supabase development branch is used.
3. Implement Android `PnsWorkerApiClient` and UI pairing flow; migrate the
   executor without removing the legacy client until parity is proven.
4. Ensure Android success and failure reports preserve bounded evidence; the
   legacy catch path currently loses snapshots on failure.
5. Add objective verification distinct from transport success.
6. Re-run all server and Android tests (Android build is currently unavailable
   on this Debian host because Java/Gradle are not installed).
7. Only after explicit production gate approval: apply reviewed migration and
   deploy endpoints. Neither action is authorized by this work record.

## Addendum — local HTTP contract test contour (2026-12-03)

The local HTTP mock tier is now implemented without changing the live Supabase
environment:

- `createPnsOrchestratorHandler` and `createPnsWorkerHandler` export the same
  request handlers used by the deployed entrypoints; direct execution still
  starts `Deno.serve()`.
- `supabase/functions/_shared/pns/tests/http_contract_test.ts` starts a loopback
  mock Supabase Auth/PostgREST/RPC server and starts both real Deno HTTP
  handlers on ephemeral loopback ports.
- The test sends actual HTTP requests and validates response status, JSON,
  headers and the corresponding mock database/RPC calls.
- Covered paths include operator health, missing/invalid JWT, inactive owner,
  task creation and owner-scoped cancellation/read, Worker health,
  malformed/unknown Worker token, token-hash lookup, claim, Worker revocation,
  enrollment fail-closed without `cf-connecting-ip`, HTTP 429 plus
  `Retry-After`, and one-time token issuance with only its SHA-256 hash sent to
  the database.
- No production endpoint, remote project, credential or migration is used by
  this mock test.

Validation after the addendum:

```sh
deno test --allow-read --allow-env --allow-net supabase/functions/_shared/pns/tests/
deno check supabase/functions/telegram-bot/index.ts supabase/functions/psurvival-worker/index.ts supabase/functions/pns-orchestrator/index.ts supabase/functions/pns-worker/index.ts supabase/functions/sherlock-worker-gateway/index.ts supabase/functions/termux-bridge/index.ts
deno fmt --check supabase/functions/pns-orchestrator/index.ts supabase/functions/pns-worker/index.ts supabase/functions/_shared/pns/
git diff --check
```

Results: PnS test suite **13 passed, 0 failed** (HTTP mock 1, PGlite migration
1, task contract 11); all six Edge Function entrypoints type-check; formatting
and whitespace checks pass. Live Supabase HTTP/migration verification is still
not claimed.

The local implementation changes remain uncommitted and unpublished at this
checkpoint. No remote migration or deployment was performed.

## Addendum — isolated Supabase integration preparation (2026-12-03)

A zero-cloud-cost integration tier is prepared in
`.github/workflows/validate.yml`:

- The `pns-supabase-integration` job installs Supabase CLI **3.5.0** and starts
  a fresh local Supabase stack on an ephemeral GitHub Actions runner.
- It copies only `supabase/config.toml`, migrations, functions and tests into
  `$RUNNER_TEMP/pns-supabase`; the copied `project_id` is rewritten to
  `pns-local-integration`, and local link metadata is excluded. The repository's
  original config and its existing project reference are not used by this job.
- The job uses local CLI commands only (`start`, `db reset`, `test db`,
  `functions serve`, `status`, `stop`). It has no `--remote`, no project link,
  no Supabase access token, no cloud database password and no production secret.
- The stack excludes Studio, Mailpit, Realtime, Storage, Analytics and Pooler;
  Postgres, Auth, PostgREST, API gateway and Edge Functions remain available.
- `supabase/tests/pns_security.test.sql` adds seven pgTAP checks for PnS table
  existence, RLS coverage, absence of anon/authenticated table grants, RPC
  execution grants and SECURITY INVOKER on the rate-limit RPC.
- `live_supabase_integration_test.ts` exercises actual local HTTP services: Auth
  user creation/sign-in, owner enrollment and isolation, operator JWT,
  pairing-code issuance, fail-closed missing client identity,
  8-attempt/9th-attempt rate limiting with `Retry-After`, Worker enrollment,
  heartbeat, task creation/idempotency, claim/lease/progress/complete and
  revocation. Test Auth users are deleted in `finally`.
- The live test is ignored by the ordinary local unit-test command unless
  `PNS_SUPABASE_INTEGRATION=1`; the CI job sets that flag only after local
  services are ready.

Local validation after adding this tier: PnS Deno suite **13 passed, 0 failed, 1
live test ignored by design**; all six Edge Function entrypoints type-check;
Deno formatting and `git diff --check` pass. The pgTAP and live HTTP tiers are
prepared but **not yet executed**. Debian cannot start Docker due socket
permissions, and the official CLI binary download failed with a TLS connection
error. The workflow is the intended isolated execution environment. The existing
`moi-kontakty` project already contains the PnS `psurvival` schema and legacy
PnS endpoints; this branch must target that schema and must not create duplicate
`public.pns_*` objects.

The existing background `git push` process on Debian was left untouched. These
changes remain local and uncommitted.

## Addendum — live target alignment (2026-12-03)

- The selected PnS Supabase target is the existing `moi-kontakty` project
  (`xevqbgjtxuveeqaiacvm`), using the isolated PostgreSQL schema `psurvival`.
  The project is shared with other services; PnS must remain entirely inside
  `psurvival` and must not create or use `public.pns_*` objects.
- The project currently has seven PnS tables, the active owner record, one
  enabled Worker labelled `Redmi 10C Worker`, and existing task/event/evidence
  history. These records must be preserved. Existing Edge Functions
  `pns-orchestrator` v8 and `pns-worker` v2 already use `Accept-Profile` /
  `Content-Profile: psurvival`.
- Supabase development branches are not available on the current free workflow
  and no paid branch is being created. The GitHub feature branch remains the
  source branch; the live PnS contour is isolated by the `psurvival` schema.
- This branch has been aligned with that target: all PnS SQL migrations and
  database tests use `psurvival`; the Edge Function PostgREST client sets schema
  profile headers; local Supabase config exposes `psurvival`; Worker progress
  uses the already-existing `pns_append_task_progress` RPC.
- Live inspection found the base tables and cancellation/progress RPCs already
  present. The only missing database object for the current API is
  `psurvival.pns_pairing_rate_limits` plus
  `psurvival.pns_check_pairing_rate_limit`; deploy only that incremental
  migration. Do not replay the baseline migration over the live project.
- Local validation after schema alignment: PnS suite **13 passed, 0 failed, 1
  live test ignored by design**; all six Edge Function entrypoints type-check;
  Deno formatting, TOML parse and `git diff --check` pass. The isolated live
  Supabase CI job must pass again after this alignment commit before any remote
  change.
- The current Worker row is already active and has recent heartbeats. Keep it
  intact until the new client is successfully paired and verified; only then
  consider retiring the legacy registration.

## Addendum — live Supabase deployment and Android protocol migration (2026-12-03)

- Isolated schema alignment CI run **#798** passed: type-check, unit/contract
  tests, Android build, local Supabase migrations, seven pgTAP checks and live
  HTTP integration all succeeded.
- Applied the incremental `pns_pairing_rate_limits` migration to the existing
  `moi-kontakty` project (`xevqbgjtxuveeqaiacvm`), schema `psurvival`. Supabase
  recorded migration version `20261203184030`, name `pns_pairing_rate_limits`.
  The new table has RLS enabled; `anon` and `authenticated` have no table SELECT
  and no execute permission on the RPC; `service_role` has the required
  permissions. The RPC is `SECURITY INVOKER`.
- Deployed `pns-orchestrator` **v9** (`verify_jwt=true`) and `pns-worker` **v3**
  (`verify_jwt=false`). Both use the `psurvival` PostgREST profile. The legacy
  `psurvival-worker` function was not modified.
- The existing enabled Worker row `Redmi 10C Worker` remains active and
  unchanged. It is still associated with the legacy `psw_` client protocol; do
  not revoke it until the new client has enrolled and sent a successful
  heartbeat.
- Android client migration is in progress: target package remains
  `com.psurvival.worker.migrated`, version code 8 / `1.0.7-pns-orchestrator`.
  The client now enrolls with a one-time `pnsp_` code, stores the returned
  `pnsw_` token locally, and uses the new task/heartbeat/report contract. Only
  the public Supabase publishable key is embedded; no service-role secret is
  included.
- Device pairing has not yet been performed. The one-time code must be generated
  only after the updated APK is installed and ready, because it expires after
  five minutes. The existing registration will be revoked only after the new
  registration is verified.
- Supabase has no separate development branch in this free-tier setup. No paid
  branch was created; deployment isolation is the `psurvival` schema.

## Addendum — persistent APK update procedure and current installation blocker (2026-12-03)

- Canonical Android update procedure is documented in
  `docs/android-apk-installation-runbook.md`. Future Worker APK updates must
  stage the exact artifact under `/data/local/tmp/pns-worker-install/`, verify
  its SHA-256 on-device, run `pm install -r` through an explicitly authorized
  ADB shell, verify package name/version, and remove the temporary staging copy.
  Do not use the Downloads/package-installer route when the authorized ADB
  target is available.
- Current intended APK remains `1.0.7-pns-orchestrator` (versionCode 8), from
  Actions run #799 / artifact `15762036571`, SHA-256
  `acf14508c6c3184de24b3aa52680e09a0deba525412e452b3149844ea6c018e3`.
- The paired-device inventory available in this session did not include the
  Redmi 10C; Debian ADB exposed only an unrelated TV box in `offline` state.
  Consequently, the temp-staging install was not executed and installation is
  not verified. Resume only when the Redmi 10C appears as an authorized ADB
  device; do not target the TV box or issue a pairing code prematurely.


## Addendum — Redmi 10C USB rediscovered on Debian (2026-12-03)

- Correction to the preceding blocker note: the Redmi 10C is physically attached
  to Debian over USB. USB sysfs identifies Xiaomi `2717:ff08`, serial
  `b1c59069`; model `220333QNY`, Android 13, codename `rain`.
- Desktop Commander’s shared ADB server on this Debian host listens on port
  `5038`. The default `adb devices` / port `5037` is a separate server and
  returns an empty list. Use `adb -P 5038 devices -l` and `adb -P 5038 -s
  b1c59069 ...`. Never kill the shared server; do not infer USB disconnection
  from the default port.
- Verified state on port 5038: serial `b1c59069` is `device`, not offline or
  unauthorized.
- The installed package `com.psurvival.worker.migrated` is already
  `1.0.9-pns-daily-quests-repeat-safe`, versionCode 10. The planned migration
  APK `1.0.7-pns-orchestrator`, versionCode 8, is older. It was not installed;
  do not force a downgrade or clear app data.
- Next technical step: produce/obtain a forward-version APK (versionCode above
  10) that contains the orchestrator enrollment and worker protocol migration,
  then use the canonical temp-staging runbook through ADB port 5038. Only after
  successful installation and app readiness may a one-time pairing code be
  created. Keep the existing Worker registration active until new heartbeat
  verification.


## Superseding checkpoint — API v4 Android client and canonical Termux update (2026-12-03)

- Source branch: `feat/pns-worker-api-v3-client-0.1`; implementation commit `4be14ac78e7c216fa14850319cbaf616c2b88fc5`. Android package `com.psurvival.worker.migrated`, candidate version `1.0.10-pns-orchestrator-api-v4`, versionCode 11. Installed Redmi 10C remains version 1.0.9 / versionCode 10.
- The source preserves the daily-quest engine and existing Android Keystore alias/preferences. It adds the missing Supabase publishable `apikey` header while retaining the device `pnsw_` token in `Authorization`; this matches the Supabase Edge Function authorization model for `verify_jwt=false`.
- The worker advertises only reviewed read-only scenarios plus `daily_quests`; `bounded_claims_only=true`. `daily_quests` is pinned in the Orchestrator contract as `execute_daily_quests` / `bounded_claims`, with one verified claim dispatch. The autonomous scenario is deliberately not advertised or accepted; proposed non-claim gameplay intents are planning-only until their UI adapters are reviewed.
- Added the authenticated Worker API action `plan_daily_quests`, which validates structured OCR observations and returns declarative, policy-filtered intents. It does not perform gameplay actions.
- Production currently has `pns-orchestrator` v9 and `pns-worker` v3. The deployed Worker v3 does not expose `plan_daily_quests`; after CI passes, deploy Worker v4 with the planner and Orchestrator v10 with the reviewed daily-quests contract. Keep the existing `psurvival` schema; these are Edge Function-only changes and require no new database migration.
- Preserve existing Worker `pns_android_92b64266-fe38-42d6-9ced-09cb9d923214`. First reuse the token already stored by 1.0.9 (same Keystore alias and preference keys), then verify a fresh heartbeat. Do not create a duplicate registration or issue a pairing code unless token recovery/authentication fails.
- Canonical APK staging is the previously proven Termux private directory `$HOME/tmp/pns-update`, followed by local ADB serial `127.0.0.1:5555` and `adb install -r`. The paired Debian USB ADB transport is separate: shared server port `5038`, serial `b1c59069`. Do not substitute `/data/local/tmp` or the graphical installer for the user's requested Termux-temp procedure. The loopback ADB endpoint was last observed refusing connections; recover that service before the install step.
- Signed CI, Edge Function deployments, installation, and post-update heartbeat remain pending. Do not claim the APK installed or create a new pairing code before those gates pass.
