# PnS daily quests worker — integration checkpoint

Date: 2026-12-02  
Branch: `integration/pns-daily-quests-ready-0.1`  
Validated commit: `6021d59cb25a62562c89dbe393c726f9450309ac`

## Product objective

The Android worker must receive a reviewed daily-quests scenario from the PnS Orchestrator, open the quest section, claim only clearly identified free rewards, and report evidence and the stop reason. This checkpoint is not a declaration of product readiness.

## Implemented in the integration branch

- Added the `daily_quests` named scenario to the Orchestrator contract, with `execute_daily_quests`, `bounded_claims`, fixed package and exact reviewed step sequence.
- Android worker validates the scenario name, task type, safety class, game package and pinned steps before execution.
- Claim loop re-captures the screen before every claim, blocks monetization/premium/rare-resource contexts, requires exactly one exact claim label, and delegates the actual tap to the OCR executor which independently requires one OCR word match, confidence >=55, valid bounds, and selected-game foreground.
- Claim limit is hard-capped at five. Unchanged OCR state stops the loop.
- Screen classification now combines OCR text with accessibility labels, allowing screen identification when OCR is noisy.
- Unreviewed custom scenarios now fail closed. The unrelated coordinate-based shooter-camp scenario was removed from the PnS task catalog and Android allowlist.
- Operator page contains a daily-quests action, persists the per-day idempotency key and task ID across reloads, and was served successfully from GitHub Pages. JavaScript syntax check passed.

## Automated verification

- GitHub Actions run `46789875520`, commit `6021d59...`: server/type validation passed; Android unit tests passed; debug APK built and uploaded.
- Signed release run `46789875476`, commit `6021d59...`: completed successfully.
- Signed artifact `15559944291` (`psurvival-worker-1.0.7-pns-orchestrator.apk.zip`) was downloaded and ZIP integrity verified. Extracted APK SHA-256: `b4df3feb44198f98e81d629cc2630c001df754d9a9593f75af9d6594df4d5609`.

## Live deployment status

- Supabase project currently has deployed `pns-orchestrator` version 3 and `pns-worker` version 2.
- Live Supabase inspection confirms `pns-orchestrator` is still version 3 and its deployed task contract only accepts read-only scenarios; it does not contain `daily_quests` / `execute_daily_quests` / `bounded_claims`. The live API is therefore not ready to accept the new scenario.
- The registered Redmi 10C worker is enabled and its capabilities row includes `daily_quests`, but that does not make the old Orchestrator contract accept the scenario.
- The live operator page displays the daily-quests action, but submitting it before the Orchestrator deployment would be rejected. No daily task was submitted.
- No production migration or Edge Function deployment was performed in this checkpoint.

## Device validation status

- Target device: Redmi 10C, ADB serial `b1c59069`, package `com.psurvival.worker.migrated`.
- Installed the signed artifact `15559944291` on Redmi 10C using the established route: `adb push` to `/data/local/tmp/pns-worker-current.apk`, then `cmd package install -r --user 0` on-device. No device-side confirmation was needed with this route.
- Pulled the installed `base.apk` back from the device. Its SHA-256 exactly matches the signed release: `b4df3feb44198f98e81d629cc2630c001df754d9a9593f75af9d6594df4d5609`.
- Package reports `1.0.7-pns-orchestrator`, versionCode 8, lastUpdateTime `2026-12-02 04:57:37` (device local time). Accessibility service `com.psurvival.worker.migrated/com.psurvival.worker.WorkerAccessibilityService` remains enabled and bound; worker process is running; PnS game process is running in foreground.
- Supabase `pns_workers.last_seen_at` advanced to `2026-12-02 01:58:36.817598+00`, confirming a fresh worker heartbeat after installation.
- No full daily-quests run has been performed. Product readiness must not be claimed until the Orchestrator contract is deployed and authenticated task creation, actual scenario execution, task result and evidence are verified on the device.

## Remaining release gates

1. Deploy the reviewed Orchestrator scenario and matching API changes only after release gates and explicit production approval.
2. Verify authenticated task creation from the operator UI, worker claim/lease/heartbeat, quest-screen detection, safe claim behavior, and final task evidence on Redmi 10C.
3. Repeat the real run with a non-claimable or ambiguous screen and verify fail-closed behavior.
