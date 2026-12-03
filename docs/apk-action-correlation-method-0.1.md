# Puzzles & Survival APK / Worker action correlation

Status: research and instrumentation baseline  
Game build: 7.0.301  
Target: Redmi 10C, Android 13, 720×1650  
Last verified: 2026-12-03

## Objective

Correlate one bounded Worker step with the resulting visible game state and passive network metadata:

1. Worker step start/end timestamps and step identity.
2. Foreground package and screen classification before/after the step.
3. TCP peer/state metadata for the game UID and Worker UID.
4. Static APK/Lua evidence linking a UI feature to a JuFeng module/command and its send/handler call sites.
5. Resulting state evidence and explicit uncertainty.

A time-aligned socket change is temporal association, not proof that a particular command was sent. A command name in static code is not proof that it was invoked during a live action.

## Installed APK set — verified against device hashes

All five installed package paths were read from Android Package Manager and their SHA-256 values were computed on-device. They exactly match the extracted analysis set.

| APK component | SHA-256 |
|---|---|
| base.apk | `b9bea34c813628b3ef436953f2ba6914b14ec1c8e22ea61d06b71986a5e0198d` |
| split_abPack1.apk | `16fd0f14980674d282715a7a3c470343c1ad7d1aa0bf9aea7ad759fb2f40e6a7` |
| split_config.arm64_v8a.apk | `63fe25e839e31959b06f53bd14499b09377091db46964be6c9089d08ad429e98` |
| split_gpdeku.apk | `e9b6eac721dfbadb30b66a28ac59c3e9475c714568cf095c8c5ebb116ab8d8d7` |
| split_gpdeku.config.arm64_v8a.apk | `a436cc3cad9d4140ed98a60031f1ddf81c53582da35727020f5ac7babb529e4a` |

These are five install components of one Android package and share the game's app identity/UID. Runtime socket metadata can distinguish the game process from the Worker process, but cannot attribute a socket to one individual split APK. Split-level attribution must come from static asset/code provenance.

## Static protocol coverage

The extracted Lua/IL2CPP catalog currently contains:

- 342 game modules / destination groups.
- 4,250 unique module/command pairs.
- 3,779 Lua send call sites.
- 3,915 helper handler registrations and 131 direct registrations.
- 3,721 pairs with both send and handler evidence, 13 send-only, 319 handler-only, and 197 constants without a matched call.
- A 22-command Worker-relevant subset across TASK, BUILDING, COLLEGETECH, FIGHTER, UNIONHELP, WORLDMAP, WORLD_COLLECT, UNIONRESOURCE and MAP.

The 22-command subset is a prioritised starting set, not the whole game protocol. The full catalog is in the analysis artifacts `lua-command-protocol-map.json`, `lua-command-protocol-map.csv`, and `game-protocol-command-index-2026-12-03.json`.

The JuFeng client request frame has the confirmed marker `91 20 13 14`, a big-endian frame length, and a 21-byte fixed request envelope before the payload. The reconstructed fields include sequence number, module/destination ID, command ID, flag, and duplicated payload lengths. Some payload paths use Base64/zlib or command-scoped transforms. Response envelope parsing is only partially reconstructed; server response bodies are not treated as decoded evidence.

## Worker instrumentation

The feature branch now adds:

- `GameStartupWaitPolicy`: an unknown/loading screen is treated as transient for up to 45 seconds. The Worker waits without tapping. It may press Back only once after positively classifying the known quests screen. Other known screens remain blocked.
- `WorkerStepTrace`: records per-step index/type/class, wall-clock and monotonic start/end times, duration, outcome, and a narrow allowlist of safe target identifiers. Arbitrary OCR text, chat text, form contents, and raw step payloads are not copied into the trace.
- Successful task results include `worker_step_trace`. Failed tasks attach the partial trace inside the backend's existing `worker_diagnostic` evidence type with payload kind `worker_step_trace`, preserving the API evidence allowlist and five-item limit. When the trace is present, the Worker reserves one evidence slot for it and includes at most four UI snapshots.

CI run #754 (run ID `47039674093`) passed on exact application-code head `2d054fe475faea47cd3fc7178ba41e770f4288bc`: Android unit tests, debug APK assembly/upload, and Edge validation passed. Artifact `psurvival-worker-debug-apk` (ID `15686598016`, SHA-256 `c472ddf0fb0d2fe32499a6f8e4184454f8f62a8826403fbd32cfa6fe2da01d5d`) is a CI debug build only. The instrumentation has not been installed or exercised on the live Worker, so runtime trace behavior is not yet verified.

## Passive device observer

Run from the paired Debian ADB host:

```bash
python3 scripts/pns-network-sampler.py --serial b1c59069 --adb-port 5038 --duration 90 --interval 1 --output /tmp/pns-network-samples.jsonl
```

The sampler records one-second TCP socket metadata for the game and Worker UIDs, package versions, foreground activity, UTC timestamps, and monotonic timestamps. It does not capture packets or payloads and does not change device state.

Join the Worker step trace to the sampler by UTC/monotonic timestamps. Keep the game UID's sockets separate from the Worker UID's Supabase API traffic. Analytics SDK requests (for example AppsFlyer) must be classified separately from game-service traffic.

## First observed failure as a regression case

Production task `ed537545-14a2-4b9c-bbe3-38958287f3b8` on 2026-12-03:

- Scenario: `daily_quests`.
- The Worker launched the game, waited 8 seconds, then entered `ensure_city`.
- The captured screen was classified `unknown`; OCR contained only a noisy 37Games startup/splash string.
- The task stopped with `City normalization blocked: actual=unknown`.
- It did not reach the quest-tab taps or `daily_quest_claims` step. No claim, reward, upgrade, resource spend, or other game-state mutation was recorded.

The bounded startup wait policy addresses this specific failure mode without turning unknown screens into actionable targets.

## Evidence confidence

| Level | Evidence | What it establishes |
|---|---|---|
| Static | APK/split hash, Lua send/handler mapping, IL2CPP call path | A client-side command path exists in this build |
| Observed | Worker step trace and before/after UI snapshots | The Worker executed a named UI step and the visible state changed or did not change |
| Temporal | Socket state/peer changes within the step time window | A connection event coincided with the step |
| Correlated | Static module/command call path plus repeatable step timing and matching postcondition | Strong action-to-command association; payload semantics may still be unknown |
| Confirmed protocol | Directly observed request/response evidence with validated framing and server result | Requires lawful, passive evidence; not currently available |

The Android device is non-rooted for this workflow. The current observer cannot see encrypted payloads or prove the exact request/response body. No TLS interception, packet injection, request replay, forged command, hidden game API, or authentication bypass is part of this research.

## Safety and execution boundaries

- Begin with read-only observation/navigation scenarios.
- Do not use the legacy fixed-coordinate Shooter Camp route; it remains blocked.
- Any mutating game action still requires fresh exact target, complete cost and balance, affordability, capacity, reviewed selector, one bounded dispatch, durable idempotent receipt, and postcondition verification.
- Existing permission covers ordinary food, wood, steel, and gas only. It does not cover premium currency, purchases, rare materials, consumables, speedups, healing, recruitment, combat, or unrelated actions.
- Do not enqueue production tasks, deploy functions, install an APK, or spend resources as part of this source-only instrumentation update.
