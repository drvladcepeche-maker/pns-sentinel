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
- Signed release run `46789875476`, commit `6021d59...`: signing secrets validated and Android unit tests passed; signed APK build/upload was still running at checkpoint creation.
- Earlier signed artifact `15558653210` was retrieved and archive integrity verified, but it predates the latest safety/classifier changes and must not be treated as the release for this checkpoint.

## Live deployment status

- Supabase project currently has deployed `pns-orchestrator` version 3 and `pns-worker` version 2.
- Deployed `pns-orchestrator` source does not yet contain `daily_quests`; therefore the live API is not yet ready to accept the new scenario.
- The live operator page displays the daily-quests action, but submitting it before the Orchestrator deployment would be rejected. No daily task was submitted.
- No production migration or Edge Function deployment was performed in this checkpoint.

## Device validation status

- Target device: Redmi 10C, ADB serial `b1c59069`, package `com.psurvival.worker.migrated`.
- Installed version reports `1.0.7-pns-orchestrator`, versionCode 8, last update 2026-12-01 21:50:19. Its APK SHA-256 differs from the new signed artifact, so it is not the current integration build.
- Attempted in-place install of the new signed APK; Android returned `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`. The existing installed package remains intact. Device-side approval / USB install permission is required before the new APK can be installed.
- No full daily-quests run has been performed on the Redmi 10C. Product readiness must not be claimed until installation, enrollment/heartbeat, actual scenario execution, task result and evidence are verified on that device.

## Remaining release gates

1. Finish signed APK workflow and retrieve the artifact built from the validated commit.
2. Obtain the device-side install approval, install the signed build, and verify the Accessibility service remains enabled.
3. Deploy the reviewed Orchestrator scenario and matching worker/API changes only after release gates and explicit production approval.
4. Verify authenticated task creation from the operator UI, worker claim/lease/heartbeat, quest-screen detection, safe claim behavior, and final task evidence on Redmi 10C.
5. Repeat the real run with a non-claimable or ambiguous screen and verify fail-closed behavior.
