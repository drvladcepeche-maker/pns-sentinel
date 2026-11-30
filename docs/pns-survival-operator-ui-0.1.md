---
title: PnS Survival Operator UI 0.1
status: implementation_draft
scope: Puzzles & Survival only
---

# PnS Survival Operator UI 0.1

## Purpose

A minimal same-origin browser interface for the PnS owner to authenticate with Supabase Auth and issue a single-use Worker pairing code. It does not provide registration, task execution, scheduling, Worker revocation, or any Osiris integration.

## Endpoint

After deployment of the pns-operator-ui Edge Function:

https://xevqbgjtxuveeqaiacvm.supabase.co/functions/v1/pns-operator-ui

The page is intentionally unauthenticated at the HTTP gateway so that the login form can load. It serves static HTML only. The page obtains the Supabase publishable key from the platform-provided SUPABASE_PUBLISHABLE_KEYS Edge Function environment variable. If that is absent, it falls back to the legacy SUPABASE_ANON_KEY, which is also a public client key. No secret/service-role key is exposed.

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

## Security headers

The function serves same-origin HTML with per-response script nonce, restrictive Content Security Policy, no-store caching, no framing, no referrer, no external runtime assets, and no camera/microphone/geolocation permissions.

## Deployment and acceptance

This source branch is not deployed. Production acceptance requires:
1. Deploy pns-operator-ui with gateway JWT verification disabled for the static login page only.
2. Verify GET returns HTML and no secret key material.
3. Verify invalid login is rejected and an authenticated non-owner cannot use the operator API.
4. Verify the selected active owner can load the page and call read-only list_tasks.
5. Issue one pairing code only after the user explicitly clicks the button; verify the returned code is single-use and expires in five minutes.
6. Confirm no Worker row/token or device state is changed before the Worker performs its own enrollment exchange.

The UI does not bypass pns-orchestrator, directly access psurvival, or alter legacy Telegram state.
