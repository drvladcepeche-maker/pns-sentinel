---
title: PnS Survival Operator UI 0.1
status: implementation_draft
scope: Puzzles & Survival only
---

# PnS Survival Operator UI 0.1

## Purpose

A minimal browser interface for the PnS owner to authenticate with Supabase Auth and issue a single-use Worker pairing code. The static UI is hosted on GitHub Pages; its API access is restricted to the exact Pages origin. It does not provide registration, task execution, scheduling, Worker revocation, or any Osiris integration.

## Endpoint

Static operator page:

https://drvladcepeche-maker.github.io/psurvival-bot/operator/

The pns-operator-ui Edge Function redirects to this page. The page calls the existing PnS project at https://xevqbgjtxuveeqaiacvm.supabase.co.

The static app embeds only the Supabase publishable client key. This key is intended for browser use and is not a secret. No secret/service-role key is exposed.

## Authentication and authorization

- User signs in with the existing Supabase Auth email/password account.
- The password is sent directly from the browser to Supabase Auth and cleared from the input immediately.
- Access/refresh tokens remain in JavaScript memory only and are not written to browser storage.
- The page checks the session using /auth/v1/user.
- It verifies active PnS owner access with a read-only list_tasks request.
- The actual pairing-code request is sent to pns-orchestrator, whose gateway requires JWT and whose handler independently resolves the active owner row from the verified Auth user.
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

The static page uses a restrictive Content Security Policy, a same-origin app.js asset, no third-party runtime assets, and a no-referrer policy. The PnS Orchestrator permits CORS only from https://drvladcepeche-maker.github.io. Supabase Auth's existing CORS policy is used for sign-in.

## Deployment and acceptance

The source is prepared in PR #34. Production acceptance requires:
1. Publish the docs folder from branch feat/pns-operator-ui-0.1 using GitHub Pages.
2. Deploy pns-operator-ui with gateway JWT verification disabled; it only redirects to the static page.
3. Deploy the PnS Orchestrator CORS change, restricted to the exact GitHub Pages origin.
4. Verify the Pages URL returns HTML and no secret key material.
5. Verify invalid login is rejected and an authenticated non-owner cannot use the operator API.
6. Verify the selected active owner can load the page and call read-only list_tasks.
7. Issue one pairing code only after the user explicitly clicks the button; verify the returned code is single-use and expires in five minutes.
8. Confirm no Worker row/token or device state is changed before the Worker performs its own enrollment exchange.

The UI does not bypass pns-orchestrator, directly access psurvival, or alter legacy Telegram state.
