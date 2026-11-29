# Puzzles & Survival Telegram bot — scenarios

The existing bot is **@PnsSurvival_bot**. This change adds a small preset catalog to its existing webhook; it does not create a second Telegram identity and does not deploy anything.

## Commands

- `/start` — open the bot and show the entry point.
- `/help` — list supported commands.
- `/status` — inspect Telegram webhook registration.
- `/scenarios` — list built-in presets, step counts, and safety scope.
- `/scenario city_check` — launch the selected game, assert the city screen, capture UI.
- `/scenario screen_snapshot` — launch the selected game and capture UI without gestures.
- `/scenario shooter_camp_roundtrip` — run the physically verified 16-step read-only route through Shooter Camp details and back to the city.
- `/daily` — enqueue the owner's saved `daily_steps` routine.
- `/tasks` — show recent jobs and their results.
- `/worker_status` — privately inspect Worker registration, enabled state, last contact, and client version.
- `/settings` — show configured game package and saved routine metadata.

Personal profile, queue, Worker, contact-resolution, and Sherlock commands are private-chat only. Commands addressed with `@username` are processed only when the username is `@PnsSurvival_bot`; commands addressed to another bot are ignored. `/daily` revalidates the stored routine before enqueueing and refuses empty or invalid routines.

## Built-in scenarios

| Name | Steps | Behaviour |
|---|---:|---|
| `city_check` | 4 | Launch, wait, assert city, capture |
| `screen_snapshot` | 3 | Launch, wait, capture |
| `shooter_camp_roundtrip` | 16 | Verified city → building details → city navigation cycle |

All built-in presets are read-only navigation/inspection. They do not upgrade buildings, train troops, spend resources or premium currency, purchase items, start battles, or move units. The Android worker's selected-game foreground guard remains the final enforcement boundary. Before executing a named preset, the worker independently pins its exact step-type sequence, wait durations, screen assertions, selected package, and reviewed Shooter Camp tap coordinates; unknown or modified built-in payloads are rejected before the first step. Pixel-coordinate taps are also checked against the active display bounds.

## Worker status

`/worker_status` is private-chat only. It reads only the caller's own registered device row and never selects or returns the worker token hash. A contact within 60 seconds is reported as active; 61 seconds to 5 minutes is delayed; older than 5 minutes is stale. This is a connection-age indicator, not proof that the game is foregrounded or that a scenario completed. Use `/tasks` for job results.

## Safety and execution

- The bot only enqueues a job; the Android Worker executes it when healthy and authorized.
- Every preset launches only the configured selected game package.
- The worker checks the selected game package at interaction and screenshot boundaries.
- `assert_screen` stops a routine when the expected screen is not recognized.
- Unknown scenario names are rejected and do not enqueue jobs.
- A Telegram success reply means the job was queued, not that it completed. Use `/tasks` to inspect execution.
- No webhook change, Supabase deployment, PR merge, APK update, or production rollout is part of this source change.

## Verified baseline

The 16-step Shooter Camp route is copied from the recorded successful device job `52d6af5c-5ccd-4d36-bcfc-19b1d72a5cbd` (16/16 steps, succeeded). Its coordinates and screen assertions are kept unchanged. The two shorter presets are new, conservative read-only variants and require CI validation plus a live Telegram roundtrip before being treated as device-verified.
