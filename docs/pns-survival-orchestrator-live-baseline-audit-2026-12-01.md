---
title: PnS Survival Orchestrator — Live Baseline Audit 2026-12-01
status: read_only_verified
scope: Puzzles & Survival project only
---

# PnS Survival Orchestrator — Live Baseline Audit

Inspection date: 2026-12-01 (UTC context of this work).
Repository: drvladcepeche-maker/psurvival-bot.
Branch under development: feat/pns-survival-orchestrator-0.1.
Baseline: release/worker-1.0.6-quests.
Supabase project: xevqbgjtxuveeqaiacvm (moi-kontakty), ACTIVE_HEALTHY.

## Confirmed live services

Supabase Edge Functions in the PnS project:
- telegram-bot: ACTIVE, version 54, verify_jwt=false.
- psurvival-worker: ACTIVE, version 27, verify_jwt=false.

Read-back of the live psurvival-worker function confirms the same legacy model as the repository source: bearer token hash lookup in psurvival_bot_devices, owner_telegram_user_id binding, claim via psurvival_bot_claim_next_job, then heartbeat/complete/fail updates to psurvival_bot_jobs. The live telegram-bot implementation derives/registers Worker tokens from Telegram identity and writes Telegram-owned profile/device records.

The Edge Function inventory also contains unrelated contact bridge, Sherlock and other services in this same Supabase project. They are not PnS Orchestrator dependencies and must remain untouched.

## Confirmed PnS data baseline

Public tables (metadata only):
- psurvival_bot_profiles: 3 rows, RLS enabled.
- psurvival_bot_devices: 1 row, RLS enabled.
- psurvival_bot_jobs: 131 rows, RLS enabled.
- psurvival_bot_job_events: 313 rows, RLS enabled.

A read-only pg_policies query returned no policies for these four tables. Their existing access model therefore relies on service-role backend access; the new API must preserve least privilege and must not grant anon/authenticated access by default.

One active pg_cron job was found for PnS:
- job id 3, schedule 0 21 * * * (21:00 UTC / 00:00 Europe/Moscow).
- It inserts daily_routine directly into psurvival_bot_jobs by joining psurvival_bot_profiles and psurvival_bot_devices, keyed to the current Telegram owner and automation_enabled.
- This is a legacy Telegram-coupled scheduler path. Do not edit or disable it until the new PnS scheduler has passed acceptance and the cutover is explicitly planned.

## Migration lineage discrepancy — BLOCKER for DDL

Live Supabase migration history records the PnS queue migrations as:
- 20261024231520 / psurvival_bot_persistent_queue
- 20261024231628 / psurvival_bot_device_ownership
- 20261024232203 / psurvival_bot_expired_lease_recovery

The repository baseline branch has corresponding SQL source files named:
- 20261025010000_psurvival_bot_persistent_queue.sql
- 20261025013000_psurvival_bot_device_ownership.sql
- 20261025020000_psurvival_bot_expired_lease_recovery.sql

The migration versions do not match. Do not apply or generate further production DDL until the exact applied SQL lineage is reconciled against repository history and live schema. Existing source files are useful design references, not proof of the exact deployed migration bytes.

## GitHub status

- PR #29 (Fix quests overview OCR selector) is Open, Draft, mergeable, unmerged.
- Base: release/worker-1.0.6-quests, base SHA 0a7b4ec187a76394e6bfa1ff133579f7178caae1.
- Head: fix/quests-overview-ocr-selector, HEAD 2fa1d22b355c22b57405cfc147d0fadcb6b5e6f3.
- Diff updates server selector and test from stale «Задания» to actual «Квесты».
- Local Deno Telegram suite recorded in PR description: 39 passed, 0 failed. GitHub combined status returned no statuses; do not claim hosted CI success.
- No review submissions or review threads were found.

## Architecture branch

Created branch feat/pns-survival-orchestrator-0.1 from release/worker-1.0.6-quests.
Added docs/pns-survival-orchestrator-architecture-0.1.md.
Commit: 8a77c7d466785deb84c0a844bb49cff0d7428861.
Read-back confirmed the document. Branch comparison: 1 commit ahead, 0 behind; exactly one added documentation file. No PR opened.

## Not performed

No production DDL, Supabase function deployment, secret/credential issuance, Worker APK change, device access, game action, queue insertion/cancellation, scheduler modification, Telegram webhook change, merge or release occurred.

## Next technical gates

1. Reconcile exact live migration provenance before writing SQL.
2. Define PnS operator identity and enrollment/pairing based on existing Auth capabilities.
3. Define PnS task/evidence API contracts and size/retention limits.
4. Build schema/API in an isolated no-cost test environment, preserving all legacy records and paths.
5. Prove auth isolation, owner/device scoping, idempotency, concurrency, lease recovery, evidence preservation on failures and postcondition verification.
6. Only then plan Worker update and canary.


## Quest selector deployment clarification
Read-back of deployed Supabase telegram-bot version 54 confirms its bundled scenarios.ts already uses the actual in-game selector «Квесты». PR #29 is still Open/Draft/unmerged and aligns repository source/tests with that already-live selector; it is not the deployment that introduced the live behavior.

## Migration provenance follow-up — reconciled

The filename/version mismatch is now explained by Git history and source read-back:
- Live version 20261024231520 maps to source commit e0a01c419f5037e6640672180ab168d62fbb998b (2026-10-24 23:15:23 UTC); historical and current source blob SHA both 685b3739e67453c00c8334997e0574b4e974331f.
- Live version 20261024231628 maps to source commit f02f931709e28c1028ba5aef38b1240c93ff4932 (2026-10-24 23:16:30 UTC); historical and current source blob SHA both 7f481769dac46a9aef87e8d4b312bc7447fda3f2.
- Live version 20261024232203 maps to source commit 985c2cdf8c852c8c8b7e898a0e0c0e97d628018f (2026-10-24 23:22:05 UTC); historical and current source blob SHA both 8a5eb35b06047ed80279ff51876d95ace1efb8e5.

The 2–3 second offset between each migration version and its source commit timestamp is consistent across all three migrations. The exact SQL files at those historical commits are byte-identical (same Git blob SHA) to the current release-branch files. Read-only pg_get_functiondef confirms the live claim function includes the owner-scoped lease recovery implementation from the third migration; live constraints match the source table definitions.

Conclusion: migration provenance is reconciled to high confidence; the filename/version mismatch is not evidence of divergent SQL. No migration was applied. Continue to perform schema/function preflight before any new DDL; do not replay these existing migrations.
