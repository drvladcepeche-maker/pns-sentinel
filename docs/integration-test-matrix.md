# Integration test matrix: Telegram → Supabase → Android worker → game

This matrix distinguishes service health from a real end-to-end success. A physical Redmi 10C installation, APK identity, Accessibility binding, and basic Worker API rejection checks have been demonstrated; a real Telegram-to-game task roundtrip and resilience tests remain outstanding.

## Components and contract

1. Telegram webhook: validates `X-Telegram-Bot-Api-Secret-Token`, parses message updates, and sends replies through the Telegram Bot API.
2. Supabase profile/settings: `psurvival_bot_profiles`.
3. Durable job queue: `psurvival_bot_jobs`, idempotency key scoped to Telegram user and update.
4. Worker registry: `psurvival_bot_devices`; token hashes only are stored.
5. Worker Edge Function: `claim`, `heartbeat`, `complete`, `fail`.
6. Android AccessibilityService: polls, claims one job, executes the supplied UI steps, and reports a terminal status.

## Test cases

| ID | Test | Expected result | Evidence |
|---|---|---|---|
| INT-01 | GET Telegram function endpoint | Reports configuration/webhook diagnostic; does not claim a chat roundtrip | HTTP response |
| INT-02 | Send `/start` in Telegram | Bot replies in the same chat | Actual Telegram reply |
| INT-03 | Send `/help` | Includes all implemented commands | Actual reply |
| INT-04 | Send malformed `/set daily_steps` JSON | Friendly validation error; settings unchanged | Reply + stored settings |
| INT-05 | Save a valid launch-only routine | Settings persisted and shown by `/settings` | Reply + profile row |
| INT-06 | Run `/daily` twice with distinct Telegram updates | Two intentional jobs, one per update | Queue rows |
| INT-07 | Telegram retries the same update ID | Idempotency prevents duplicate job | Single queue row for key |
| INT-08 | Worker POST without bearer token | HTTP 401 | HTTP response |
| INT-09 | Worker POST with invalid token | HTTP 401 | HTTP response |
| INT-09a | Valid token but mismatched Worker ID in request body | HTTP 403 | HTTP response |
| INT-10 | Registered worker claims a job | Job becomes leased/running for that worker | Queue row + event |
| INT-11 | Android executes launch + wait | Game opens; job reaches succeeded | Phone observation + `/tasks` |
| INT-12 | Invalid step fails | Job reaches failed or retry state with useful `last_error` | Queue row + event |
| INT-13 | Network lost during job | Lease/retry behavior does not silently mark success | Events + queue state |
| INT-14 | Accessibility service disabled | No claim/execution; user can diagnose locally | Device observation |
| INT-15 | Phone screen locked / app process restarted | Behavior documented; no claim of unattended reliability without testing | Device observation |

## Common fault isolation

- `/start` fails: check webhook secret, Telegram `getWebhookInfo`, function logs and sendMessage result.
- `/daily` says scenario is unconfigured: save `game_package` or `daily_steps` first.
- Job remains `queued`: verify Android app is running, token is saved, Accessibility service is enabled, and phone has network.
- Job fails at `launch_app`: verify package `com.global.ztmslg` is installed and has a launcher activity.
- Job fails at `tap_text`: the label may not be exposed through Android accessibility, may differ by language, or may not be on screen. Re-observe instead of guessing.
- Job stays `running`: inspect worker heartbeat, lease expiry, and job events. Do not submit repeated jobs until the previous job state is understood.
- HTTP 200 health response alone is not proof of Telegram delivery or in-game action.

## Current implementation caveats to verify

- Android routine execution currently reports the configured step count as `executed_steps`; this is not a semantic verification of the game outcome.
- `tap_coordinates` values are interpreted as screen pixels by the Android client. Calibrate per display resolution/orientation.
- The Android client now includes its configured Worker ID in API requests, and the server rejects a non-empty ID that does not match the authenticated token. Older clients that omit the field remain temporarily compatible; test INT-09a after deploying both updated components.
- The Android service's current failure path can lose a failure-reporting error if the API is unavailable; inspect queue lease/retry state before assuming a job was handled.
- Interactive steps (`back`, `tap_text`, `tap_description`, `tap_ocr_word`, coordinate taps, relative taps and swipe) now require an exact foreground-package match with `selected_game_package`; `launch_app` is restricted to that selected game package. Unit tests cover exact-match, foreign-app rejection, clone mismatch and missing package identity. Physical tests for app switching, screen lock and process restart remain outstanding.
- Device screen lock, process death, accessibility-service restarts, and intermittent network require physical-device tests.

## Release gate

Do not label a build “working end-to-end” until INT-02, INT-05, INT-08, INT-10 and INT-11 have been observed, with logs and screenshots redacted. Never place secrets in repository artifacts.


## Verified evidence — 2026-11-29

- CI run #245 on PR #23 head `9471ede4ba083a2202fc57abcfa1b5bed7cc358e`: Edge Function type-check, webhook-secret tests, Python/Node syntax checks, Worker unauthenticated-call rejection, Android debug build and artifact upload all passed. The production-only webhook smoke was skipped by design on the PR branch.
- Signed release workflow run `46228010983` passed secret-presence checks, private-key restore, release assembly/signature verification, artifact upload and temporary-key cleanup. The extracted signed APK hash matches the APK pulled read-only from the Redmi 10C.
- Device inventory: `com.psurvival.worker.migrated` version `1.0.1-migration`, versionCode 2; Accessibility service enabled and bound. The package list did not show the previously documented legacy package `com.psurvival.worker.debug` at the time of inspection.
- Worker API read-only checks: health GET returned HTTP 200; unauthenticated claim POST returned HTTP 401. No production job was created or claimed during these checks.
- PR #17 corrected security workflow run #247 passed validation and Android build; its production-only webhook smoke was skipped as designed.

## Outstanding acceptance gates

- INT-02/03: a real owner `/start` and `/help` message/reply in Telegram.
- INT-05/06/07: save a validated routine and verify persistence/idempotency through real Telegram messages and database state.
- INT-10/11: create one explicitly authorized non-destructive launch-and-wait job, observe the phone execute it, and verify terminal queue status. This has not been run in the current verification session.
- INT-13/14/15: lease recovery after network loss, disabled service behavior, screen lock, process death and service restart.
- An earlier Telegram Bot API 401 observation was superseded by run #252, whose health check returned `already_registered`. Source inspection confirms that this status follows a successful `getWebhookInfo` match and returns before `setWebhook`; no credential rotation is currently indicated by the latest evidence. The production smoke remains isolated from PR validation. A real owner-message/reply roundtrip is still required.


## Read-only physical observation — 2026-12-03

A manual inspection was completed through the paired Debian host and its existing ADB server on port 5038. The connected Redmi 10C was enumerated as serial `b1c59069`; a separate RK3128 TV Box was also present and was not selected. Do not stop or restart the existing ADB servers on ports 5038 and 5039 because they already own connected USB devices.

Read-only device facts:
- Redmi 10C model `220333QNY`, Android 13, physical display 720×1650 at density 320.
- Game `com.global.ztmslg`, version `7.0.301`.
- Worker `com.psurvival.worker.migrated`, version `1.0.9-pns-daily-quests-repeat-safe`, versionCode 10; Accessibility service enabled.
- Live city screen showed the objective “Улучшите Лагерь Стрелков до 16-го ур.” and the Shooter Camp level badge 13.
- Tap (300, 970) opened the Shooter Camp action menu; tap “Детали” at (255, 1060) opened the building details panel. OCR included “Лагерь Стрелков”, “Данные здания” and “Тут обучаются Стрелки”. One Android Back returned to the city.
- No upgrade control was tapped; no resources were spent.

The PnS scenario source and contract test were updated to use this observed read-only route. The manual inspection is not an execution of the PnS Worker task and does not satisfy INT-10/INT-11. A real queue/claim/execute/complete roundtrip remains outstanding.

Current production read-back during this inspection: `pns-orchestrator` v8, `pns-worker` v2, legacy `psurvival-worker` v27. The registered Redmi Worker heartbeat was current at 2026-12-03 01:36:02 UTC, but its advertised capabilities do not yet include `daily_quests_autonomous`; the production Worker API remains behind the feature-branch planner integration.

The latest scheduled `execute_daily_quests` task (`ed537545-14a2-4b9c-bbe3-38958287f3b8`) failed at 2026-12-03 00:15:19 UTC before reaching the quest board: `ensure_city` blocked with `actual=unknown`. Its stored OCR evidence was garbled startup text and the screen classifier correctly returned unknown. Do not repeat this task. This observation does not establish that daily claims were executed.

No production task was queued, no Edge Function was deployed, no APK was installed, and no gameplay resources were spent during this inspection.
