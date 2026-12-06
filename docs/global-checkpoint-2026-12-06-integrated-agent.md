# Global checkpoint — PNS Sentinel integrated agent build

**Timestamp:** 2026-12-06  
**Decision:** proceed directly to the integrated three-channel agent release; no extra intermediate product releases.

## Decision and requested additions captured
- User explicitly rejected repeated intermediate versions. Next product version is the complete integrated agent.
- Three parallel channels: APK Intelligence, Visual Intelligence, Network Intelligence.
- Network analysis must inspect packet/frame structure and readable payloads, correlate with APK methods and game actions; counters alone are insufficient.
- User authorization/privacy boundary: do not expose or retain game authorization keys, credentials, tokens, cookies or personal data. Redact secrets. Encrypted payloads remain labeled encrypted.
- Add active resource marches/gathering and daily quest execution, with post-action outcome verification.
- Use Debian for heavy APK/PCAP analysis; Redmi 10C for live game/visual/action runtime; Sentinel + Supabase for orchestration/evidence/correlation.
- Keep all work within PNS Sentinel project scope.

## Verified repository state
- Repository: drvladcepeche-maker/pns-sentinel
- PR #49: open, not merged; head branch feat/field-testing-ocr-fusion-2026-12-06
- Head SHA: d521dfa260e34bd821fc8b428d59295629432f0b
- PR title: feat(worker): enable observed field exploration and OCR fusion
- PR has 21 commits, 13 changed files, +1090/-57.
- PR contains Worker 1.0.16-pns-sentinel / versionCode 17; observed UI sequences, resource_march and daily_quest_action profiles, PaddleOCR/Tesseract fallback, NetworkStatsManager counters and CI updates.
- PR description explicitly says no packet capture/payload, no VPN service, no install on Redmi 10C, no live march or daily quest verification. It is an intermediate capability set, not the final product.

## Verified Supabase research inventory
Project xevqbgjtxuveeqaiacvm, schema psurvival:
- pns_research_sources: 98
- pns_research_artifacts: 74
- pns_research_findings: 123
The source registry includes developer_claim/community_claim/unverified trust classes. Counts are database-verified; quality and functionality of sources require independent validation.
The previously referenced separate list of 66 reusable projects and a 99-source corpus are not yet recovered as independent records. Do not invent them.

## Prior APK static analysis already performed (retain, reproduce)
- Target game package com.global.ztmslg, version 7.0.301, versionCode 371.
- Five APK components/splits, approx. 548 MiB; ~1,400 ZIP entries, 2,001 internal nodes.
- IL2CPP metadata v31; 14,259 string literal records; 70,890 decoded metadata strings.
- 1,340 UnityFS bundles; 5,051 XOR-decoded TextAssets.
- 342 module/destination groups; 4,250 module/command pairs; 3,779 Lua send call sites; 3,915 helper handler registrations; 131 direct registrations.
- 3,721 matched send/handler pairs; 13 send-only; 319 handler-only; 197 unmatched constants.
- Candidate JuFeng framing identifiers and methods recorded in docs/pns-sentinel-agent-build-spec-2.0.md. These remain static candidates until runtime corroboration.

## Prior live-device observations and limitations
- Redmi 10C model 220333QNY, Android 13.
- Worker package com.psurvival.worker.migrated; last confirmed installed version 1.0.15-pns-sentinel / code 16. Version 1.0.16 is not confirmed installed.
- Worker ID pns_android_41ea1b46-9f76-41e4-a4ca-fa5a8864c34b.
- Historical city OCR: resources 219K, 218K, 79.0K, 2,631; VIP10; power 29,758,932; X:176 Y:516. Not a current reading.
- Previous task history: 34 tasks (17 success / 17 failed), 171 events, 42 ui_snapshot evidence; historical OCR evidence retention 30 days.
- PaddleOCR produced text lines but no word boxes; fallback now present in PR #49 but not field-qualified.
- Prior task failures included timing/step constraints; no confirmed resource march or quest progress.
- Termux input tap failed with INJECT_EVENTS SecurityException; ADB to Redmi was offline. Worker/Supabase task channel was available in prior sessions.
- Previous NetworkStatsManager totals: RX 162,946,682 bytes; TX 38,575,083 bytes (historical aggregate, not packet payload).
- Previous socket snapshot: about 9 ESTABLISHED, 2 CLOSE_WAIT, mostly port 443 and one 8013. Endpoint identity not proven from IP/port.
- No packet payload captured; no worker_diagnostic evidence uploaded; no VpnService/BIND_VPN_SERVICE; Termux tcpdump unavailable.
- Debian Desktop Commander is online in current check; Redmi 10C is not listed as online in that account's current device list.

## Existing merged work and prior state
- PR #45 merged (OpenCV fix + Worker 1.0.15).
- PR #42 merged (daily reward claim engine).
- PR #46 merged (heartbeat metadata allowlist/security cleanup).
- PR #48 merged (three-channel research worker spec 0.1; commit 1b33493a5dc94b046bdd99e4f8ff909d05aadcb6).
- PR #49 remains open and is a capability contribution to be integrated into the full agent, not the end product.
- Earlier checkpoints: standalone checkpoint 29d85be8-9b79-45b5-a5ae-59eb42fa8f8d (2026-12-03); OCR C0-C3 completed, C4-C6 not completed, C7 deferred.
- Edge function state last recorded: pns-worker v6 ACTIVE, pns-sentinel v2 ACTIVE, pns-orchestrator v11 ACTIVE (compatibility alias). Recheck before any production change.

## Next execution directive
1. Inspect PR #49 source tree and Debian checkout; identify exact modules and build system.
2. Reconstruct the 98-source / 74-artifact / 123-finding evidence matrix, including all records and any hidden 66-project grouping. No fabricated list.
3. Implement integrated Android Visual + action + event runtime; Debian APK intelligence and PCAP/protocol analysis; Sentinel orchestration/correlation.
4. Implement consented, connectivity-preserving network capture and payload decoding for readable data; no credential extraction or traffic modification.
5. Build integrated APK + Debian companion bundle, run tests, produce hashes/signature/manifest.
6. Install/test only on designated Redmi 10C when its approved control channel is online and artifact verification is complete.
7. Update this checkpoint with actual commits, test results, artifacts and field evidence. Do not report unverified steps as complete.


## Implementation log — after checkpoint creation
- Integrated build specification 2.0 and this checkpoint were committed to the active PR branch.
- PR #49 title/body were updated to describe the integrated three-channel agent build line; PR remains open and unmerged.
- Added `research-node/sentinel_research.py`:
  - APK inventory with SHA-256, ZIP/split/DEX/native/Unity asset inventory.
  - Optional deep analyzer invocation for JADX, apktool and strings, with explicit per-tool status.
  - Classic PCAP parser for Ethernet/raw IPv4 TCP/UDP.
  - Best-effort per-direction TCP stream reconstruction; gaps are flagged and heuristic frame parsing is disabled for incomplete streams.
  - Candidate 2-/4-byte length-prefix frame detection is marked heuristic, never protocol proof.
  - Secret redaction occurs after TCP reassembly so bearer/token values split across TCP segments are also masked; raw TCP payload previews are not exported per packet.
  - Event correlation emits temporal candidates only, not causal proof.
- Added Debian research-node unit tests and CI workflow; main validation workflow also compiles/runs these tests.
- First research-node CI run exposed a bearer-redaction regression. The regex ordering/group handling was fixed and subsequent research-node CI run completed successfully (run 47583534150, commit ce5c2169228fb6c5dab4895b666cd5c18864ead6). Later changes on the branch trigger fresh runs; verify latest head before release.
- Latest recorded PR head after the above updates: 9b0c704b01ec6d8a4f21ab589d109a97f399d59d (confirm again; additional commits may have followed).
- Debian Remote Desktop Commander connection timed out during local checkout verification; do not claim local Debian test/build/install was performed.
- Current device listing shows Debian online at initial check, but later remote calls timed out; Redmi 10C was not listed online in the selected Remote Desktop Commander account.
- Android APK signing/build at latest branch head has not yet been verified; the 1.0.16 / code 17 build is not installed on Redmi 10C and is not the final integrated agent.
- Official game terms prohibit bots/unauthorized automation; automation may risk restrictions or account termination. No stealth or ban-evasion behavior is part of the project.

## Updated research registry breakdown
- Sources by trust: official 9, developer_claim 41, community_claim 29, unverified 19.
- Sources by status: active 78, discovered 17, unavailable 2, archived 1.
- Artifacts by analysis status: metadata_only 47, static_review 27.
- Findings by status: confirmed 8, monitoring 10, open 105.


## Verified CI results added after this checkpoint
- Run 47583184345 (commit 47fd04cd4206ea6a102a247a775fadf7768d8a29): validation, Android unit/build, isolated Supabase migration/security/HTTP integration all completed successfully.
- Run 47583184324 (same commit): signed Android APK build completed successfully; signing secrets were removed after build; OpenCV ARM64 and Russian/PaddleOCR model packaging checks passed.
- Signed artifact: `pns-sentinel-worker-signed-apk`, artifact ID 15958828358, size 111,671,588 bytes, archive SHA-256 `8823a90c2573052125de77b39601c9ca600deabc098a710334ba10079ba97e83`. This is the 1.0.16 / versionCode 17 Worker baseline from commit 47fd, not the integrated three-channel final agent. It has not been installed on Redmi 10C.
- Research-node run 47583534150 (commit ce5c2169228fb6c5dab4895b666cd5c18864ead6): Python compile and all unit tests passed, including bearer/token redaction and task/time correlation tests.
- Later documentation-only commits advanced the branch beyond those tested SHAs. Latest branch head must be checked and CI re-run/confirmed before release.


## Execution addendum — 2026-12-06 00:01 UTC

### Repository and implementation
- PR #49 remains the single integrated build line, open and unmerged. Latest head at this checkpoint: `54b9fda33ee8505b641260885c740dd0834d1403`; 54 commits, 24 changed files.
- Added `research-node/pns_capture_formats.py` and routed `sentinel_research.py pcap` through it:
  - classic PCAP and PCAPNG auto-detection;
  - Ethernet with VLAN tags, Linux cooked v1/v2 and raw-IP link types;
  - IPv4/IPv6 TCP/UDP extraction and common IPv6 extension-header traversal;
  - payload secret redaction, TCP reassembly with explicit gaps remains best-effort;
  - IP fragment reassembly is not implemented; TLS decryption and unknown application protocol decoding are not claimed.
- Added capture-format tests, including classic PCAP IPv6 UDP, PCAPNG IPv6 UDP, CLI report integration and truncated-capture rejection.
- Added Android `AgentEventBus.kt`: bounded process-local timeline for APK inventory, visual observation metadata and per-UID aggregate network counters. Temporal links are explicitly marked heuristic candidates.
- Wired runtime APK/network metadata and visual observations into the event bus; task completion attaches a bounded event timeline as `agent_event_timeline` evidence. Raw OCR text is not copied into the event bus timeline.
- Updated PR #49 description and research-node README to match implemented features and explicitly list remaining gaps.

### Fresh validation performed on Debian
- Cloned the current PR branch to `/home/debian/Downloads/pns-sentinel-integrated-build`.
- Local Debian Python: 3.13.5.
- `python3 -m py_compile sentinel_research.py pns_capture_formats.py`: passed.
- `python3 -m unittest discover -s tests -v`: 8 tests passed, 0 failures (run after fetching commit 54b9fda).
- Local Android build on Debian is not available in the current environment: no JDK installation, no system Gradle and no Gradle wrapper in the repository. Android build/signing remains delegated to the configured GitHub Actions workflow.

### CI and release gate
- Research-node CI run 47585285482 for commit 4e49b05ec4b25efd89b64dc18798f3e0a42dbf95 completed successfully before the final CLI integration test was added.
- Latest commit 54b9fda triggers fresh validation, Android OCR validation and signed APK workflows; these were queued at the time of this checkpoint. Do not treat queued workflows as passing.
- No new integrated APK has yet been confirmed built, signed, artifact-verified or installed on Redmi 10C.
- Live packet capture from Redmi 10C, safe connectivity-preserving VPN forwarding, live packet payload evidence, full protocol-specific JuFeng decoder and verified live game actions remain outstanding.
- Debian local checkout and Python test execution are now verified; earlier timeout note is superseded by this successful local test.

### Next release work
1. Confirm latest CI for commit 54b9fda (and any later head) including Android compile/unit tests, signed APK, model packaging and Debian parser tests.
2. Resolve remaining Android network capture design only with a real forwarding path and Android VPN consent; do not ship a capture-only VPN that breaks connectivity.
3. Complete end-to-end event evidence review and validate the event bus does not leak OCR text or secrets.
4. Obtain Redmi 10C control-channel availability, then install only the verified integrated artifact and perform bounded field validation.
5. Produce final artifact SHA-256, signing-certificate fingerprint, versionCode/versionName and installation instructions. Only then report “ready to install”.


## Release-candidate verification addendum — 2026-12-06 00:11 UTC

### Latest branch state
- PR #49 remains open and unmerged, one integrated build line.
- Head: `583b20351c7c4c302943f27fe99819f5d39bd086`; 60 commits, 26 changed files.
- Worker release target: `1.0.17-pns-sentinel`, versionCode `18`.

### Signed APK candidate verified
- GitHub Actions signed build: run `47586142976`, all steps succeeded.
- Artifact ID: `15960851041`, artifact archive SHA-256: `aaf00ed3bce7ad3140699d5fdfcd115db8095e90b74d8fde11bae4a336668cfc`.
- Extracted APK size: `256666569` bytes.
- APK SHA-256: `8eb48efa6183014a4d4890f09c5f0a805b9dd8ab1a1898ee802dfe9df6162599`.
- Package: `com.psurvival.worker.migrated`; versionCode 18; versionName `1.0.17-pns-sentinel`.
- APK Signature Scheme v2 verified; signer certificate SHA-256: `d5cf096eb02d789c38cebe307cc90b74f891787414d5a87637018a7f69ca290c`.
- The signer fingerprint matches the prior signed Worker build from run `47583633094`; this preserves the Android package upgrade signature chain.
- Workflow now includes `release-metadata.txt` with APK SHA-256, size, aapt package/version metadata and full signer verification output.

### Additional latest-head validation
- Android OCR validation run `47586148422`: ONNX CPU smoke test passed; classifier tests/debug APK build were running at checkpoint time.
- Validate run `47586148336`: Deno type-check, PNS/Telegram unit tests, Python compile/tests, unauthenticated endpoint rejection all passed; Android unit tests and debug APK build passed.
- Isolated Supabase integration in run `47586148336` was still running PostgreSQL security tests; live Edge Function HTTP integration had not yet completed.
- Debian local research-node test suite: 8/8 passed. Local Deno HTTP contract test for `agent_event_timeline`: passed.
- Five local Puzzles & Survival 7.0.301 APK split files were inventoried on Debian and per-file JSON inventory reports written under `/home/debian/Downloads/pns-analysis/game-7.0.301-inventory/`.

### Why this is not yet the final install-ready agent
- The APK currently has APK inventory metadata, visual observation metadata, per-UID aggregate network counters and a shared evidence timeline. It does **not** yet have live packet capture from the Redmi 10C.
- Debian parser supports offline PCAP/PCAPNG and IPv4/IPv6 parsing, but no live phone capture is connected to it.
- A VPN capture implementation must preserve game connectivity, route only the selected game package, and require Android's explicit OS consent. A capture-only TUN service that drops traffic is prohibited.
- New Worker API source accepts `agent_event_timeline`; production Supabase `pns-worker` remains deployed at v6 until the reviewed function update is explicitly deployed. Do not silently deploy production functions.
- Redmi 10C Worker still reports installed version `1.0.15-pns-sentinel`; no 1.0.17 install has been performed. Remote ADB/Desktop Commander device control is still not confirmed.
- Therefore artifact `1.0.17` is a signed release candidate, **not** the final integrated agent install candidate. Do not ask the user to install this pre-release yet.

### Remaining release blockers
1. Implement and test a connectivity-preserving, per-app live network capture path with safe handling of payloads/secrets; keep it opt-in and gated by Android VPN consent.
2. Complete live packet/flow evidence correlation with APK and visual events.
3. Complete isolated Supabase HTTP integration test and review the production Edge Function deployment scope.
4. Obtain explicit deployment approval for the Worker API evidence allowlist update before the APK emits `agent_event_timeline` to production.
5. Install the final signed APK on Redmi 10C, verify upgrade signature/version/heartbeat, then run bounded live field checks.


## CI closure update — 2026-12-06 00:12 UTC
- Latest code-head validation run `47586148336`: all jobs passed, including isolated Supabase stack startup, PostgreSQL security tests, live Edge Function HTTP integration, Android unit tests and debug APK build.
- Latest Android OCR validation run `47586148422`: all jobs passed, including PaddleOCR ONNX CPU smoke, classifier tests and debug APK build.
- Latest signed release workflow run `47586142976`: all jobs passed, including release build/sign, aapt version metadata, APK SHA-256, signer verification, OpenCV ARM64 compatibility, Tesseract model, PaddleOCR models, artifact upload and signing-material cleanup.
- The release artifact ZIP was downloaded and inspected. Its `release-metadata.txt` matches the extracted APK hash, package, versionCode/versionName and signer certificate.
- The signed 1.0.17 candidate is technically installable and upgrade-signature compatible, but it remains a pre-release candidate rather than the requested final three-channel agent because live on-device packet capture and production API deployment are still outstanding.

## Continued implementation checkpoint — 2026-12-06 00:21 UTC

### Device reachability
- Desktop Commander reports Debian online and Redmi10c/localhost online.
- Redmi10c shell is Termux on Android 13, model 220333QNY. pm list packages confirms both com.psurvival.worker.migrated and com.global.ztmslg are installed.
- Supabase heartbeat at 2026-12-06 00:15:05 UTC still reports Worker appVersion 1.0.15-pns-sentinel; do not assume 1.0.17 was installed.
- Termux adb devices -l returned an empty device list; no ADB transport was established. No package install or routing change was performed.

### Android event timeline correction
- Reinspection found AgentEventBus.publishRuntimeSnapshot(current) was implemented but never called by the live runtime monitor. Thus earlier timeline evidence could contain visual events but omit actual APK/network runtime samples.
- Fixed WorkerAccessibilityService to publish sanitized installed-game package/version metadata and per-UID aggregate counters into the bus.
- Added per-sample RX/TX delta events (only aggregate counts; no payload).
- Changed runtime monitor executor to scheduled background execution and sample every 15 seconds only while the selected game is foregrounded.
- The prior Android CI/test runs predate these commits; latest-head CI must validate them.

### Consent-gated per-app forwarding foundation added
- Added PnsNetworkVpnService with explicit start/stop UI controls and Android VPN consent request.
- Uses Builder.addAllowedApplication(selectedGamePackage), default IPv4/IPv6 routes, current network DNS servers, and a loopback SOCKS5 server on 127.0.0.1:1080.
- Pinned native forwarding dependencies: HevSocks5Tunnel 2.20.0 (commit 75dbc1e9ace6c70d3d1b94df7c283efe1de7effc) and HevSocks5Server 2.14.0 (commit c99cc444098608f2b903cb5c450f9d86c5635220), both MIT-licensed; license texts are included.
- Added CI build script scripts/build-network-tunnel-android.sh to compile arm64-v8a native libraries from those exact source commits and package them as generated jniLibs.
- The local Worker app is excluded from the VPN allowed-app set; its SOCKS server uses the underlying network directly to avoid a TUN loop.
- Startup verifies local SOCKS listener readiness and TUN worker liveness. Failure and stop paths tear down TUN/proxy and foreground notification.
- Emits tunnel packet/byte counters to the shared event bus; does not persist raw packet payloads.

### Current validation status
- Latest Android/native build workflow jobs are queued as of this checkpoint. Native build, Kotlin compilation, APK packaging, signer verification and on-device forwarding have not yet been confirmed for this implementation.
- No packet tap, PCAP export, on-device TCP reassembly, payload redaction/decoding or runtime payload correlation is implemented yet.
- This VPN forwarding foundation must not be presented as completed packet capture or full Network Intelligence. It remains disabled until the user explicitly starts it and approves Android's system VPN consent.
- Next engineering gate: complete native CI build; fix all compilation/linking/runtime failures; add a bounded in-memory packet tap with secret-safe analysis and no raw payload persistence; validate DNS/TCP/UDP/QUIC/IPv4/IPv6 and immediate stop/recovery on Redmi 10C before considering release readiness.


## Packet tap implementation checkpoint — 2026-12-06 00:30 UTC

### Implemented in source
- Added a bounded native packet ring to the pinned HevSocks5Tunnel source through a reproducible patch script. Capacity 512 slots; max 2,048 bytes per packet; overflow drops/zeroes the oldest slot and increments a counter.
- Tap records both game-to-network TUN packets and network-to-game packets after successful TUN writes.
- JNI exposes a one-second drain API and cumulative dropped-packet counter. Native ring slots are zeroed on drain and reset at tunnel start/stop.
- Android Kotlin analyzer parses IPv4/IPv6 TCP/UDP packet headers and aggregates per-flow endpoint/packet/byte metadata.
- Safe protocol metadata extraction: DNS question names, HTTP method/host/path with query removed and identifier-like path segments redacted, TLS ClientHello SNI where fully present in a single packet, TLS application-data classification, QUIC version hints, and heuristic 2-/4-byte length-prefix candidates.
- Raw Java packet batch is wiped in a finally block after parsing. Native scratch buffers and ring slots are zeroed. No PCAP or raw payload file is written. Authorization, Cookie, Set-Cookie, HTTP bodies and credential values are not emitted.
- Added unit tests for DNS query extraction, HTTP metadata redaction and TLS SNI extraction. Added explicit foreground notification permission request before VPN start on Android 13+.

### Validation and current defect
- A prior signed APK with the VPN forwarding foundation passed native build, Kotlin/Gradle packaging and APK signature checks (workflow 47587260731; APK SHA-256 28e975e3366c56f692d8765a5438f9d8694c03e5680a829da65bb52fee07e21d). It predates the packet tap and is superseded.
- First packet-tap native CI attempt failed because the Python patch script's JNI registration anchor did not match the pinned upstream source. The failure is localized and has been corrected using a regex-anchored patch.
- The corrected native patch and analyzer/tests have not yet passed CI at this checkpoint. Latest head continues to run/queue workflows.
- Live TCP stream reassembly on Android is still missing. Segmented TLS/HTTP handshake metadata may be incomplete/opaque; non-initial IP fragments are skipped. Debian offline PCAP stream reconstruction remains available for separately acquired captures.
- No VPN was activated, no routing was changed and no APK was installed on Redmi 10C. The phone remains on Worker 1.0.15 according to its last confirmed Supabase heartbeat.


## TCP reassembly source update — 2026-12-06 00:34 UTC

- Added per-flow/per-direction TCP reassembly in Android with modulo-2^32 sequence handling, contiguous segments, bounded out-of-order queue, retransmission overlap and wraparound.
- Buffer limit 16 KiB per direction, pending segment limit 32, flow cap 64.
- Reassembled streams feed the existing safe HTTP/TLS/length-prefix classifier. HTTP metadata is emitted only after a complete header terminator; query strings are omitted and identifier-like path segments are redacted.
- Incomplete stream buffers and pending segments are zeroed on protocol classification, FIN/RST, flow eviction, service stop, or 30 seconds idle. Raw packet batches are wiped after parsing.
- Added tests for split HTTP headers, out-of-order and overlapping TCP segments, sequence wraparound and stream reset.
- Latest CI for the full packet tap + TCP reassembly head is queued; no test result is claimed yet. The earlier native build success (workflow 47587260731) predates the packet tap and reassembly code.
- Live field test on Redmi 10C remains outstanding. No VPN activation or routing change was made.
