---
title: PnS Survival Operator UI 0.1
status: deployed_pending_owner_acceptance
scope: Puzzles & Survival only
---

# PnS Survival Operator UI 0.1

## Purpose

A minimal browser interface for the PnS owner to authenticate with Supabase Auth, issue a single-use Worker pairing code, submit the reviewed daily-quests task, and request a read-only screen snapshot. The static UI is hosted on GitHub Pages; its API access is restricted to the exact Pages origin. It does not provide registration, automatic scheduling, Worker revocation, or any Osiris integration.

## Live endpoint

Static operator page:

https://drvladcepeche-maker.github.io/psurvival-bot/operator/

The pns-operator-ui Edge Function redirects to this page. The page calls the existing PnS project at https://xevqbgjtxuveeqaiacvm.supabase.co.

GitHub Pages is enabled from branch feat/pns-operator-ui-0.1, folder /docs. HTTPS is enforced.

The static app embeds only the Supabase publishable client key. This key is intended for browser use and is not a secret. No secret/service-role key is exposed.

## Authentication and authorization

- User signs in with the existing Supabase Auth email/password account.
- The password is sent directly from the browser to Supabase Auth and cleared from the input immediately.
- Access/refresh tokens remain in JavaScript memory only and are not written to browser storage.
- The page checks the session using /auth/v1/user.
- It verifies active PnS owner access with a read-only list_tasks request.
- The actual pairing-code request is sent to pns-orchestrator, whose gateway requires JWT and whose handler independently resolves the active owner row from the verified Auth user.
- pns-orchestrator v3 adds CORS only for https://drvladcepeche-maker.github.io; verify_jwt remains true.
- No owner ID is accepted from the browser.
- No anonymous account registration is available.

## Pairing-code handling

- Explicit user click only; no code is generated at page load or on login.
- Uses the existing create_pairing_code action and existing 300-second TTL.
- Code is displayed once in the page and can be copied; it is not stored in localStorage/sessionStorage or sent to logs.
- A browser-storage cooldown timestamp (not the code or tokens) prevents an accidental second issuance for the same browser profile during the five-minute window.
- On timeout or ambiguous response, the page fails closed and blocks another issue request for five minutes because the original database insert may have succeeded.
- The page does not enroll a Worker or change any device configuration.

## Browser security and CORS

The static page uses a restrictive Content Security Policy, a same-origin app.js asset, no third-party runtime assets, and a no-referrer policy. The PnS Orchestrator permits CORS only from the exact Pages origin. Supabase Auth's existing CORS policy is used for sign-in.

## Live deployment and acceptance

- GitHub Pages build succeeded; page GET returns 200 text/html and app.js returns 200 application/javascript.
- pns-operator-ui v2 returns a 302 redirect to the static page; POST returns 405.
- pns-orchestrator v3 remains verify_jwt=true; exact-origin OPTIONS returns 204, untrusted-origin OPTIONS returns 403, and unauthenticated API POST remains 401.
- The selected Auth owner is active in psurvival.pns_owners.
- Owner browser sign-in, read-only list_tasks check, explicit pairing-code issuance, and Worker enrollment remain pending.

## Daily-quests task submission

- Explicit button click only; no task is created on page load or login.
- The browser submits the exact `daily_quests` preset sequence accepted by the deployed Orchestrator: launch game, normalize current screen to city (if already on quests, one Back and fresh city guard), open `Квесты`, select `Суточный`, assert the quest screen, run bounded free daily-point claims (max five), and capture final UI.
- The Europe/Moscow calendar-date idempotency key and created task ID are stored in localStorage. The key is deterministic and shared with the automatic daily scheduler, so a manual click cannot duplicate the scheduled task. A page reload does not create a duplicate task. An ambiguous request result is not retried automatically.
- The UI can query the stored task ID and display the server-side status/result. The PnS database scheduler creates the daily task at 03:15 Europe/Moscow, after the observed daily reset; the Android Worker polls the PnS queue.
- The Worker and Orchestrator independently enforce the named scenario and safety class; the browser cannot submit arbitrary steps.

The UI does not bypass pns-orchestrator, directly access psurvival, or alter legacy Telegram state.
