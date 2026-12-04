# PNS Sentinel live-state Worker architecture

## Objective

Move from a mostly pre-authored sequence of UI steps to a bounded observe-decide-act-verify controller. The Android Worker remains the only component that touches the game UI. PNS Sentinel authorizes a named scenario and its limits; it does not send arbitrary coordinates or unrestricted scripts.

## Runtime boundary

The game package observed on Redmi 10C is `com.global.ztmslg`, version `7.0.301`, versionCode `371`, target SDK 36, ARM64. The installed application is delivered as a base APK plus split APKs. A read-only copy of the installed package was pulled to the Debian research workspace; no game package or data was changed on the device.

An APK is a static package, not a live state feed. It can supply static metadata, resources, localization strings and UI clues. Runtime state must be observed while the game is running. The initial implementation will use Android Accessibility events, the Accessibility window tree where available, and on-device screenshots/OCR. It will not patch the game APK, inject code into the game process, read private process memory, or intercept/decrypt game network traffic.

## APK static findings

The bounded static inspection completed against the installed package copies:

- `base.apk`: 49,000,987 bytes; 1,264 ZIP entries.
- `split_config.arm64_v8a.apk`: 38,536,597 bytes; 19 ZIP entries.
- `split_abPack1.apk`: 486,884,662 bytes; 1,400 ZIP entries. Its ZIP central directory was indexed without loading the whole asset pack; seven small audio/config metadata files totalling about 1.71 MB were selectively extracted.
- The base package contains `assets/bin/Data/Managed/Metadata/global-metadata.dat`, Unity data files (`globalgamemanagers`, `level0`, `sharedassets0.assets`) and four DEX files.
- The ARM64 split contains `libil2cpp.so`, `libunity.so`, `libmain.so` and other native libraries. Together with `global-metadata.dat`, this confirms a Unity IL2CPP client.
- The asset pack consists predominantly of hashed `assets/ABAsset/*.assetbundles` resources.
- Static strings include `puzzles-config.37games.com`, `games-3bad3.firebaseio.com`, and `logcenter.octlib.com`, plus generic SDK endpoints/templates and markers for UnityWebRequest, protobuf, WebSocket, MQTT, Retrofit/OkHttp, Firebase and AppsFlyer.

These are static strings and packaged resources, not proof that any endpoint is active or a supported game API. The current APK inventory does not expose a stable, documented local runtime-state API. The first controller will therefore continue to use the live UI observation path; Unity asset extraction may improve screen/asset recognition, but will not be treated as an authoritative source of changing account/game state.

## Target control loop

1. **Observe** — capture a timestamped observation for the exact selected package. Include screen classification, visible non-editable labels, OCR text/word bounds, and a stable observation fingerprint.
2. **Normalize** — convert the raw observation into a typed game state. Preserve uncertainty; unknown or conflicting evidence is not actionable.
3. **Decide** — a pure policy engine evaluates the state, scenario allowlist, freshness, confidence, duplicate guard, action budget and time budget.
4. **Act** — a narrow Android adapter dispatches only an approved action type after rechecking the foreground package and target bounds.
5. **Verify** — capture a new observation. A tap is not success. Count an action only when the expected state transition is independently observed.
6. **Report** — send bounded structured evidence and the reason for continuing/stopping to PNS Sentinel. Keep credentials and raw account data out of evidence.

## Safety invariants

- Exact package match is mandatory before every observation and action.
- Unknown, stale, ambiguous or low-confidence state fails closed.
- Only named, versioned scenario policies are accepted; no arbitrary remote action payloads.
- Initial live action allowlist contains only completed, explicitly verified free daily-point reward claims.
- No purchase, premium-currency spend, paid pack, battle, attack, PvP, chat, account-setting or destructive action.
- Per-run action and time limits are enforced on-device, not only by the server.
- Every action has a unique evidence fingerprint; repeated claims are blocked.
- Action completion requires a fresh post-action observation and a verified state transition.
- Screenshots are processed on-device and are not persisted or uploaded by default. Only bounded text/metadata evidence is sent.

## Current implementation slice

`LiveGameStateEngine.kt` introduces a pure decision gate for the first safe live action. It checks exact package, observation freshness, run/action budgets, quest-screen classification, monetization signals, unique target, OCR confidence, normalized bounds, completed progress and the exact +5 Pkt reward. It also exposes post-action transition verification; a tap alone is never counted as a completed claim.

`LiveGameStateEngineTest.kt` covers package mismatch, stale observations, monetization blocks, incomplete rewards, ambiguous targets, low confidence, out-of-bounds targets, duplicate fingerprints, action/time limits, and post-action verification.

This policy gate is now wired into `WorkerAccessibilityService.executeDailyQuestClaims`. The loop re-observes after each tap and increments the claim count only after a fresh observation confirms a changed quest screen and disappearance of the exact reward row. The broader event-driven observation cache remains a subsequent stage. Do not install or enable this branch on the phone until CI passes and observation-only validation is completed.

## Next engineering stages

### Stage A — static APK inventory
- Verify SHA-256 for every pulled base/split APK.
- Inspect package manifest, activities, permissions, signing certificate, resources and native libraries.
- Inventory Unity/IL2CPP and asset-pack contents where present; do not treat obfuscated/native internals as a reliable runtime API.
- Extract only UI/localization/resource clues needed to improve observation and screen classification.

### Stage B — event-driven observation — implemented
- Subscribe to selected-game window/content events independently of optional click recording, while a scenario task is active.
- Debounce event bursts (500 ms gate plus 300 ms delayed capture).
- Keep only the latest observation in memory; attach sequence number and source (`accessibility_event` or `direct_capture`).
- Do not OCR every raw accessibility event; a fresh direct capture is used when the cached observation exceeds the scenario's age limit.
- Recheck the foreground package before each capture. The cache is cleared at task start/end and is never persisted.

### Stage C — controller integration
- The daily-quest loop delegates action authorization to the state engine and uses post-action verification before incrementing the claim count.
- The loop consumes a recent event-triggered observation when available and falls back to direct capture when the cache is stale.
- Keep the existing server task lease/heartbeat and scenario signature checks.
- Add a bounded controller task type rather than accepting arbitrary steps from the server.

### Stage D — validation and rollout
- Add deterministic fixture tests from real, redacted game screens.
- Run Android unit tests, type checks, signed APK build and existing PNS Sentinel regression suite.
- Run observation-only mode first and compare classifications with live UI without tapping.
- Enable the single approved free-claim action only after observation parity and transition verification pass.
- Keep PR #41 and its installed 1.0.10 APK unchanged; this work is isolated on `feature/pns-live-state-engine`.


## Follow-up validation — 2026-12-04

### Installed game package integrity

All five APK splits copied from Redmi 10C were SHA-256 hashed and passed ZIP integrity checks:

| File | SHA-256 |
|---|---|
| `base.apk` | `b9bea34c813628b3ef436953f2ba6914b14ec1c8e22ea61d06b71986a5e0198d` |
| `split_config.arm64_v8a.apk` | `63fe25e839e31959b06f53bd14499b09377091db46964be6c9089d08ad429e98` |
| `split_abPack1.apk` | `16fd0f14980674d282715a7a3c470343c1ad7d1aa0bf9aea7ad759fb2f40e6a7` |
| `split_gpdeku.apk` | `e9b6eac721dfbadb30b66a28ac59c3e9475c714568cf095c8c5ebb116ab8d8d7` |
| `split_gpdeku.config.arm64_v8a.apk` | `a436cc3cad9d4140ed98a60031f1ddf81c53582da35727020f5ac7babb529e4a` |

Android Package Manager independently reports package `com.global.ztmslg`, version `7.0.301` / versionCode `371`, target SDK 36 and primary ABI `arm64-v8a`. The game was not foregrounded during this validation, so no live-screen observation result is claimed.

### Worker candidate install gate

The CI artifact `app-debug.apk` from run `47268495637` was inspected without installation. Its APK v2 signing certificate SHA-256 is `5cdefd3fab24257bd8bb35fd24da85b5f5e1ed7f7bd22a1fe087a1e484b30144` (Android Debug certificate), which differs from the persistent release certificate used by the installed Worker 1.0.10 (`d5cf096e…69ca290c`). It is therefore not eligible for in-place installation or distribution. The installed Worker remains at versionCode 11 / versionName `1.0.10-pns-orchestrator-daily-quests`; its Accessibility service remains enabled. No install, uninstall, data clear, or service restart was performed.

A signed release artifact built with the existing persistent keystore is required before the branch can be exercised on the Redmi 10C. Observation-only validation remains pending.

## Known limitation

Full binary Unity asset-bundle decoding and detailed binary Android manifest parsing remain pending. The installed package metadata above is sourced from Android Package Manager, not a complete decoded manifest. Static endpoint strings remain unverified and are not treated as a live game API. No observation-parity or live-action result is claimed for this branch.

## Additional APK research cross-check — 2026-12-04

The five APK components in the Debian research workspace were SHA-256 hashed again on 2026-12-04. All five hashes match the values previously verified against the installed Redmi 10C package in the action-correlation research baseline:

| Component | SHA-256 |
|---|---|
| `base.apk` | `b9bea34c813628b3ef436953f2ba6914b14ec1c8e22ea61d06b71986a5e0198d` |
| `split_abPack1.apk` | `16fd0f14980674d282715a7a3c470343c1ad7d1aa0bf9aea7ad759fb2f40e6a7` |
| `split_config.arm64_v8a.apk` | `63fe25e839e31959b06f53bd14499b09377091db46964be6c9089d08ad429e98` |
| `split_gpdeku.apk` | `e9b6eac721dfbadb30b66a28ac59c3e9475c714568cf095c8c5ebb116ab8d8d7` |
| `split_gpdeku.config.arm64_v8a.apk` | `a436cc3cad9d4140ed98a60031f1ddf81c53582da35727020f5ac7babb529e4a` |

The cross-check source is the separate APK/Worker correlation research baseline at commit `77de7da8492b2828890c552d5279ebb7f3b5fff5` (`docs/apk-action-correlation-method-0.1.md`). This confirms that the current five-file analysis set is byte-identical to the previously device-verified installed split set.

### Existing static protocol research

The same 7.0.301 research baseline records a deeper Lua/IL2CPP catalog than the bounded inventory above:

- 342 game modules/destination groups and 4,250 unique module/command pairs.
- 3,779 Lua send call sites, 3,915 helper handler registrations and 131 direct registrations.
- 3,721 pairs with both send and handler evidence; 13 send-only, 319 handler-only and 197 constants without a matched call.
- A prioritised 22-command subset spanning TASK, BUILDING, COLLEGETECH, FIGHTER, UNIONHELP, WORLDMAP, WORLD_COLLECT, UNIONRESOURCE and MAP.
- A JuFeng request-frame marker `91 20 13 14`, big-endian frame length and a 21-byte fixed request envelope. Some payload paths use Base64/zlib or command-scoped transforms. Response-body parsing remains partial.

A separate research pass reports 1,340 UnityFS AssetBundles parsed with zero errors, 2,001 internal nodes and 5,051 XOR-decoded TextAssets. These are prior static-analysis results, not a fresh reproduction in this PR #42 worktree.

These findings materially improve the static map of game features and candidate state observations, but they do **not** establish that a command is active in a live session, that a server accepts it, or that a command name fully describes its effects. They do not establish a supported public game API. The Worker remains UI-driven; no direct game-socket dispatch, request replay, packet injection or authentication bypass is introduced.

## CI artifact inspection — 2026-12-04

GitHub Actions run #883 (run ID `47268495637`) completed successfully on exact source head `e92dfe82ea5f63d984859838b0c88dc6c7e1630e`:

- `validate`: success.
- `PNS Sentinel isolated Supabase integration`: success.
- `android-build`: unit tests and debug APK build succeeded; artifact upload succeeded.
- `deployed-smoke`: skipped by workflow condition; no deployed smoke is claimed.

Artifact `psurvival-worker-debug-apk` (ID `15809193919`) has ZIP SHA-256 `aec5e7c53d07f410cdaa711409c412e963fd14ca6ab50b1b1320b6aca1b0c4a2`; extracted `app-debug.apk` SHA-256 is `2e4507d2bdb3530ba8145b0a00ed41b701dd933340d02140dd966107fee5fd5d`. ZIP integrity passed. DEX inspection confirms that the artifact contains `LiveGameStateEngine`, the event observation sources `accessibility_event` and `direct_capture`, and the post-action observation/fingerprint logic.

This is a **debug** APK, not a signed migration-release APK. It does not contain `assets/tessdata/rus.traineddata`, and its debug signing identity is not the installed production signing identity. Do not use this artifact for an in-place update of the stable Redmi 10C Worker. Live observation validation still requires a release APK built by `android-signed-release.yml` with the existing signing key, followed by connection to the correct Redmi 10C and observation-only testing.



## Runtime APK inventory and passive network telemetry — 2026-12-04

The Worker now has a read-only runtime snapshot component, `InstalledGameRuntimeSnapshot`:

- Queries Android Package Manager for the selected installed game's version name/code, UID, update time, base APK and every split APK path.
- Records each component's file size and modification time.
- Computes SHA-256 per installed APK component and reuses each component's cached hash while its path, size, and modification time remain unchanged; an update to one split does not force a re-read of the large asset split.
- Runs inventory/hash work on a dedicated single-thread executor at Android background thread priority, separate from task execution and heartbeat work.
- Keeps absolute `/data/app/...` APK paths in local private state only; uploaded hash evidence contains component filenames and SHA-256 values, not private install paths.
- Samples Android `TrafficStats` RX/TX byte counters for the selected game's UID at Worker-service startup and when the game enters the foreground; lifecycle deltas are buffered for the next task report.
- Does not read or modify game-private data, process memory, socket payloads, TLS contents, or game files. It does not create a VPN, proxy, packet redirect, firewall rule, or alternate route.

### Packet-observation boundary

Android's ordinary app sandbox does not expose raw per-packet capture for another app's UID. `TrafficStats` supplies cumulative per-UID byte counters, not packet headers, payloads, or per-flow attribution. A `VpnService` capture would become a network path intermediary and is explicitly excluded because the accepted requirement is no redirection or traffic modification. The separate ADB research sampler may continue collecting passive socket metadata when attached to the research host; it is not represented as an in-app packet sniffer.

No TLS decryption, payload collection, credential capture, packet replay, injection, or game-socket dispatch is implemented.


### Lifecycle-triggered sampling — 2026-12-04

The accessibility service performs best-effort runtime sampling only at two lifecycle points:

- Once when the Worker accessibility service connects (initial baseline).
- If the accessibility service attaches while the selected game is already visible, it also queues the game-session snapshot.
- Once when the selected game transitions into the foreground; later foreground entries trigger another snapshot.
- At task start, if the selected game is currently foreground, the Worker drains any already-queued lifecycle snapshot before beginning scenario actions; this waits for existing work and does not create an extra sample.
- At each such sample, reads the selected game's Package Manager inventory and cached APK component hashes, detects changes in version code/update time/component hashes, and samples cumulative RX/TX bytes for the game's UID to calculate non-negative deltas since the previous lifecycle sample.
- Keeps the latest baseline and a bounded aggregate pending telemetry record in private Worker preferences.
- Includes the pending aggregate as an allowed `worker_diagnostic` evidence item on the next authenticated task completion when the evidence payload budget permits (120 KiB local ceiling against the Edge Function's 128 KiB limit). If UI evidence leaves insufficient room, telemetry remains buffered for a later report. It clears the pending record only after the task report succeeds, only when telemetry was actually included, and only if no newer sample replaced it during upload.
- If the game is absent or Android does not expose UID counters, sampling is best-effort and does not block heartbeats or task execution. APK hashing is isolated on a low-priority worker thread; task execution waits only for a foreground snapshot already queued for that session.

There is no periodic sampling loop and no per-task duplicate snapshot. Sampling is lifecycle-triggered only, not packet-level capture. Telemetry is buffered locally until a task report is available; there is no new standalone telemetry endpoint or additional background network traffic. APK update detection and network byte deltas are separate signals; neither is interpreted as proof of a specific game-server request.
