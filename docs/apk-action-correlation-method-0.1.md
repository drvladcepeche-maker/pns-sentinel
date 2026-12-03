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

The 22-command subset is a prioritised starting set, not the whole game protocol. The full catalog is in the analysis artifacts `lua-command-protocol-map.json`, `lua-command-protocol-map.csv`, and `game-protocol-command-index-2026-12-03.json`. The repository also contains `docs/pns-worker-action-command-candidates-2026-12-03.md` and `docs/apk-split-sdk-inventory-2026-12-03.md` for the action-domain and five-split/SDK inventories.

The JuFeng client request frame has the confirmed marker `91 20 13 14`, a big-endian frame length, and a 21-byte fixed request envelope before the payload. The reconstructed fields include sequence number, module/destination ID, command ID, flag, and duplicated payload lengths. Some payload paths use Base64/zlib or command-scoped transforms. Response envelope parsing is only partially reconstructed; server response bodies are not treated as decoded evidence.

## Worker instrumentation

The feature branch now adds:

- `GameStartupWaitPolicy`: an unknown/loading screen is treated as transient for up to 45 seconds. The Worker waits without tapping. It may press Back only once after positively classifying the known quests screen. Other known screens remain blocked.
- `WorkerStepTrace`: records per-step index/type/class, device wall-clock and elapsed-realtime start/end, duration, outcome, and a narrow allowlist of safe target identifiers. Arbitrary OCR text, chat text, form contents, and raw step payloads are not copied into the trace.
- `WorkerEvidenceSnapshotSelector`: keeps the first UI observation and the newest snapshots when the five-item evidence cap is reached, so early navigation frames cannot evict the post-action screen.
- Successful task results include `worker_step_trace`. Failed tasks attach the partial trace and claim receipts inside the backend's existing `worker_diagnostic` evidence type with payload kind `worker_step_trace`, preserving the API evidence allowlist and five-item limit. When the trace is present, the Worker reserves one evidence slot for it and includes at most four UI snapshots.
- The daily-quest path is now one claim per task, end-to-end across server scenario builder and Android policy. It requires a verified board scope from the visible reset countdown, a durable `DailyQuestDispatchLedgerStore` receipt marked `DISPATCHED` before the tap, and an exact +5 daily-points UI delta before the receipt can become `VERIFIED`. Ambiguous results become `UNCERTAIN` and block replay for the same quest in the same board scope. Only recognized non-premium quest operation families are eligible; claims are skipped at 146–150 daily points. `daily_claims_dispatched` and `daily_claims_confirmed` are separate; the legacy `daily_claims_completed` field now means UI-confirmed, not merely tapped.

CI run #792 (run ID `47043095043`) passed on exact head `53844978f529f20a4ed97cb3fd10307d2daeb6c2`: Android unit tests, debug APK assembly/upload, Edge validation, Python syntax checks, and unauthenticated endpoint rejection passed. Artifact `psurvival-worker-debug-apk` (ID `15688827376`, SHA-256 `579e0f79a17bff43c358368ad5269e3378011952d5750525a3b673d1a0224a44`) is a CI debug build only. It has not been installed or exercised on the live Worker; runtime trace behavior remains unverified.

## Passive device observer

Run from the paired Debian ADB host:

```bash
python3 scripts/pns-network-sampler.py --serial b1c59069 --adb-port 5038 --duration 90 --interval 1 --output /tmp/pns-network-samples.jsonl
```

The sampler records one-second TCP socket metadata for the game and Worker UIDs, package versions, foreground activity, host UTC/monotonic timestamps, device wall-clock milliseconds, and device `/proc/uptime`. It does not capture packets or payloads and does not change device state. A five-sample test produced game UID 10321 and Worker UID 10337 records; the device wall clock was approximately 0.9 seconds ahead of the Debian host clock during that sample.

Align Worker `started_at_ms` with `device_wall_clock_ms`; align Worker `started_elapsed_ms` approximately with `device_uptime_seconds × 1000`. The host `monotonic_ns` is only for ordering samples on the Debian host and must not be compared directly with Android `elapsedRealtime`. Keep the game UID's sockets separate from the Worker UID's API traffic. Analytics SDK requests (for example AppsFlyer) must be classified separately from game-service traffic.

## First observed failure as a regression case

Production task `ed537545-14a2-4b9c-bbe3-38958287f3b8` on 2026-12-03:

- Scenario: `daily_quests`.
- The Worker launched the game, waited 8 seconds, then entered `ensure_city`.
- The captured screen was classified `unknown`; OCR contained only a noisy 37Games startup/splash string.
- The task stopped with `City normalization blocked: actual=unknown`.
- It did not reach the quest-tab taps or `daily_quest_claims` step. No claim, reward, upgrade, resource spend, or other game-state mutation was recorded.

The bounded startup wait policy addresses this specific failure mode without turning unknown screens into actionable targets.

Retrospective production history contains 14 tasks: 5 succeeded and 9 failed. Task `71bee06e-8700-4ea9-98d2-8878b84e197b` reported one daily reward claim, but its stored five-snapshot evidence retained only early navigation frames and omitted the post-claim screen. The old counter therefore represented a tap dispatch, not a verified reward. The new claim receipt and snapshot-selection logic address this evidence gap. No new task has been enqueued during this research pass; the production queue has no queued or claimed tasks.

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
