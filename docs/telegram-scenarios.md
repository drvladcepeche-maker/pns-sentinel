# Puzzles & Survival Telegram bot — game tasks

The existing bot is **@PnsSurvival_bot**. These tasks extend its existing webhook and Android Worker; they do not create a second Telegram identity.

## Commands

- `/scenarios` — list available game tasks.
- `/scenario <name>` — enqueue one task in the private chat.
- `/tasks` — read recent task state and OCR/UI results.
- `/worker_status` — inspect Worker connection freshness.
- `/daily` — enqueue the owner's previously saved routine.

## Game task catalog

| Name | Purpose | Behaviour |
|---|---|---|
| `city_check` | City overview | Open city and collect visible UI data |
| `quests_overview` | Daily/main quests | Open quests, read progress, return to city; never claim rewards |
| `events_overview` | Events | Open events, read stages/points, return to city |
| `heroes_overview` | Hero roster | Read visible roster data; never change formation or skills |
| `world_map_overview` | World map | Read visible map information; never select a target or dispatch a march |
| `shooter_camp_roundtrip` | Building details | Previously verified city → Shooter Camp details → city route |

The four section-inspection tasks use a unique OCR word target, require a confident match, assert the destination screen category, capture the visible UI, return with Back, and assert the city screen again. If the menu word is absent or ambiguous, OCR confidence is low, or the destination category does not match, the task stops rather than guessing.

## Safety boundary

All built-in tasks are navigation and observation only. They do not claim rewards, upgrade buildings, train troops, spend resources or premium currency, purchase items, start battles, move units, change hero formations, or send alliance messages. The Android Worker independently pins every built-in task's exact step sequence, OCR word, waits, screen assertions and selected game package. The selected-game foreground guard remains mandatory at every interaction and capture boundary.

A Telegram acknowledgement means only that a task was queued. Use `/tasks` for the execution result. The bot reports the scenario name, terminal status, executed step count, recognized screen categories and OCR text from the captured screens. The UI/OCR report is evidence of what was visible, not proof of hidden game state.

## Existing verified route

The 16-step Shooter Camp route is copied from the recorded successful device job `52d6af5c-5ccd-4d36-bcfc-19b1d72a5cbd` (16/16 succeeded). Its coordinates and screen assertions remain unchanged.
