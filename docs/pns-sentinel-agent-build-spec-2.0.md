# PNS Sentinel Agent — Unified Build Specification 2.0

**Decision status:** approved build target, 2026-12-06  
**Scope:** PNS Sentinel + Android Worker on Redmi 10C + Debian research node + existing `psurvival` Supabase resources + Osiris Memory project records.  
**Release principle:** build the complete integrated agent as the next product version. Do not create standalone intermediate releases for each capability. Internal engineering tasks and test builds are allowed, but they are not product milestones.

## 1. Product objective

Deliver one working research-and-gameplay agent for Puzzles & Survival. It must combine three continuously correlated intelligence channels:
1. APK Intelligence — static and dynamic application intelligence.
2. Visual Intelligence — screen, accessibility, OCR, image and game-state understanding.
3. Network Intelligence — connection, packet, frame, protocol and readable-payload analysis.

A shared event timeline, evidence store, correlation engine, decision engine and action engine turn these observations into verified actions and reports. The three channels are not separate products and none may be reduced to a placeholder metric.

## 2. Deployment topology

- **Redmi 10C / Android Worker:** game runtime, foreground/background task coordination, Accessibility observation/actions, screen capture when permitted, OCR inference, local OpenCV signals, app-scoped network metadata and any explicitly consented packet-capture component. It must not require root as a hidden assumption.
- **Debian research node:** APK acquisition and hashing, JADX/apktool/Ghidra/IL2CPP/Lua/Unity asset analysis, large bundle processing, PCAP storage/stream reconstruction/protocol decoding, corpus indexing, model training/quantization and heavy correlation jobs.
- **PNS Sentinel:** orchestration, task planning, model/analysis routing, confidence-based decisions, safety policy, result synthesis and reports.
- **Supabase `psurvival`:** task/event/evidence metadata, worker heartbeat/capabilities, analysis jobs and durable analytics. Existing schema/functions remain the source of truth; do not silently make production schema or Edge Function changes.
- **Osiris Memory:** durable global checkpoint, architecture decisions, build record and audit trail.
- `pns-orchestrator` remains a compatibility alias only, not a separate architecture component.

The Android APK is the field agent/runtime, not the place to force all heavyweight reverse engineering and PCAP processing. Debian is a first-class companion node, not an optional manual workaround.

## 3. Core components

`AgentCore`, `TaskOrchestrator`, `ApkIntelligence`, `VisualIntelligence`, `NetworkIntelligence`, `EventBus`, `CorrelationEngine`, `DecisionEngine`, `GameActionEngine`, `EvidenceStore`, `ModelManager`, `PolicyGuard`, `DebianResearchBridge`, `SentinelSync`.

All events share UTC timestamps, monotonic device timestamps where available, task/session IDs, source channel, provenance, confidence, app/game build identity and correlation IDs.

## 4. Channel A — APK Intelligence

Required capabilities:
- Acquire APK/split APK and expansion/asset artifacts from authorized distribution or the installed package; record source, version, package ID, split names, SHA-256 and signing-certificate fingerprint.
- Parse AndroidManifest, permissions, exported components, services, receivers, providers, intents, network security config, resources and DEX.
- Decompile Java/Kotlin bytecode and build searchable symbol/string/call-site indexes.
- Inspect Unity Mono/IL2CPP: metadata, assemblies/native libraries, method/type/string mappings, registration tables and call graph where symbols/data permit.
- Inspect Lua scripts, send call sites, handler registrations, serialized message definitions, UnityFS/AssetBundles, TextAssets and relevant configuration.
- Identify network endpoints, request/response framing, serialization, command IDs, dispatchers and candidate protocol handlers.
- Compare versions and report added/removed/changed symbols, strings, modules, handlers and assets.
- Link static hypotheses to live visual/network events and classify each as static-only, runtime-observed, corroborated or disproved.

Existing static-analysis baseline (historical research; preserve and reproduce before extending):
- Game package previously observed: `com.global.ztmslg`, version `7.0.301`, versionCode `371`.
- Five APK components/splits, total approximately 548 MiB; about 1,400 ZIP entries and 2,001 internal nodes.
- IL2CPP metadata version 31; 14,259 string-literal records and 70,890 decoded metadata strings.
- 1,340 UnityFS bundles parsed; 5,051 XOR-decoded TextAssets.
- 342 module/destination groups; 4,250 unique module/command pairs; 3,779 Lua send call sites; 3,915 helper handler registrations; 131 direct registrations.
- 3,721 matched send/handler pairs; 13 send-only; 319 handler-only; 197 unmatched constants.
- Candidate protocol identifiers include `Lua_GameFrameWork_JuFeng_SocketConnection`, `SendSocketInstruction`, `OnResponse`, `DispatchResponse`, `get_serverRealIP`; custom JuFeng framed socket protocol is a hypothesis pending runtime corroboration.
- Candidate domains include `puzzles-config.37games.com`, `games-3bad3.firebaseio.com`, `logcenter.octlib.com` upload paths, Getui, Firebase/Google Remote Config and analytics SDK endpoints. Static strings do not prove active runtime use.

## 5. Channel B — Visual Intelligence

Required capabilities:
- Android Accessibility tree, node text/content descriptions, bounds, enabled/clickable/scrollable state and hierarchy snapshots.
- OCR engine adapter/fusion: PaddleOCR primary, Tesseract complementary word/box fallback; ONNX Runtime for supported local models and additional OCR/detector models where practical.
- OpenCV image processing: frame differencing, template/feature matching, region segmentation, icon/button/label candidates, animation/stability checks.
- Screen/state classifier for city, map, resource node, march dialog, march list, daily quests, reward claim, dialogs and unknown states.
- Game-object detectors for resource tiles, buttons, counters, timers, quest rows, march status and relevant UI states.
- Normalize coordinates to screen dimensions/orientation/density; never reuse stale coordinates without fresh observation.
- Fuse OCR, Accessibility and CV with provenance and confidence; detect contradictions and fail closed.
- Before every meaningful action, obtain a fresh observation; after action, verify expected state transition.

Known baseline:
- Redmi 10C model 220333QNY, Android 13.
- Worker package `com.psurvival.worker.migrated`; last confirmed installed version was 1.0.15-pns-sentinel, versionCode 16 (not 1.0.16).
- Worker ID: `pns_android_41ea1b46-9f76-41e4-a4ca-fa5a8864c34b`.
- PaddleOCR previously returned recognized lines but no word boxes; Tesseract fallback/fusion was added in PR #49 and requires live qualification.
- Previous city observation: resources 219K, 218K, 79.0K, 2,631; VIP10; power 29,758,932; coordinates X:176 Y:516; visible controls included Home, Heroes, Quests, Bag, Mail, Alliance, More. Treat as historical snapshot, not current live state.

## 6. Channel C — Network Intelligence

This channel must inspect as much of the actual traffic as is technically and lawfully available, not stop at byte counters.

Required layered pipeline:
1. App/process/UID attribution and connection lifecycle metadata.
2. Socket/flow metadata: endpoints, ports, protocol, timing, direction, byte/packet counts.
3. Packet capture where supported and explicitly consented; preserve PCAP/PCAPNG with timestamps and capture metadata.
4. TCP/UDP stream reconstruction and datagram extraction.
5. Protocol framing: lengths, magic/version fields, sequence IDs, command IDs, flags, compression and checksums where identified.
6. Serialization decoders and payload parsers for formats identified by APK research (including candidate custom JuFeng framing).
7. Readable payload inspection: headers, commands, responses, structured fields and data values. Redact secrets and personal/account data before persistence.
8. Correlation with APK symbols/call sites, game actions, visual state changes and task timeline.
9. Confidence/provenance and explicit classifications: plaintext-decoded, partially decoded, encrypted, compressed/unknown, truncated, unsupported or inconclusive.

Current verified limitations:
- Android NetworkStatsManager provides aggregate historical per-UID byte/packet totals only; it is not packet capture and exposes no payload.
- Historical observed game-UID totals: RX 162,946,682 bytes and TX 38,575,083 bytes. Historical socket snapshot showed about nine ESTABLISHED and two CLOSE_WAIT connections, mostly 443 and one 8013. IP/port alone does not identify a game service.
- No packet payload has yet been captured; no worker_diagnostic evidence was uploaded in the earlier run, only ui_snapshot.
- Worker did not have VpnService/BIND_VPN_SERVICE; Termux tcpdump was unavailable. ADB to Redmi 10C was previously offline.
- Do not silently activate VPN or change device routing. If Android VpnService is used, implement a real forwarding VPN (not a black-hole capture), request Android's explicit VPN consent, preserve connectivity, support stop/recovery and test DNS/IPv4/IPv6. If a non-VPN capture path is viable, document its privilege/OS requirements.
- Never claim payload visibility from counters, socket metadata or static strings.
- Analyze readable payloads when available. If TLS or application encryption prevents reading payload, label encrypted and retain safe metadata; do not invent plaintext or bypass protections.
- Never extract, store, disclose or reuse game authorization keys, access tokens, passwords, session cookies or personal data. Redact secrets at collection and storage boundaries.
- No packet injection, replay, server impersonation, TLS interception/decryption bypass or modification of game-server traffic.

## 7. Correlation and decision model

Unified event types include `apk.static_symbol`, `apk.protocol_candidate`, `visual.frame`, `visual.ocr`, `visual.accessibility`, `visual.state`, `network.flow`, `network.packet`, `network.frame`, `network.payload_field`, `game.action`, `game.outcome`, `task.lifecycle`.

Correlation graph edges must retain source evidence and time bounds. The engine should answer:
- Which APK method/module is a plausible source of this observed command?
- Did a network frame/payload occur after the UI action and before the state transition?
- Is the association repeated and reproducible?
- What is observed vs inferred, and at what confidence?

Decision classes: confirmed, strongly-supported, probable, weak-hypothesis, contradicted, unknown. No autonomous action based solely on a weak hypothesis.

## 8. Game Action Engine and initial tasks

Implement the Observe → Normalize → Decide → Act → Verify → Report loop. Each action requires fresh evidence, bounded timeout, explicit target provenance, preconditions, postconditions and stop conditions.

Initial scenarios:
- One resource march: inspect map, select a currently visible resource node, configure only the intended march, dispatch once, verify visibly active march and correlate visual/network timeline.
- One daily quest: inspect daily quest list, select a currently available non-premium task, perform supported action, verify visible quest progress; claim only after visibly confirmed completion.
- Additional user-requested active action classes include sending marches to gather resources and completing a daily quest, with enough evidence to detect and diagnose failures.

No purchase/premium/currency automation, duplicate action retries, hidden fixed coordinates or irreversible account changes. Stop on ambiguous targets, unexpected dialogs, unclear cost or stale observations.

## 9. Evidence and privacy

Evidence records include task/session ID, timestamps, app/game/worker versions, APK hashes, event source, OCR text/boxes/confidence, accessibility target, CV detection, action/target, network flow/frame references, decoder version, redaction status, assertions, verification and error/stop reason.

Keep raw packet data and screenshots only under an explicit retention policy and access controls. Never persist credentials or personal/account identifiers. Store redacted payload fields and hashes/offset references where possible. Maintain immutable provenance and reproducible decoder versions.

## 10. Research registry and reusable solutions

Latest verified Supabase counts in `psurvival`: 98 research sources, 74 artifacts, 123 findings. Source trust levels include developer_claim, community_claim and unverified; they must not be presented as independently validated capabilities. The earlier claimed 99-source corpus and distinct list of 66 implementation projects have not yet been independently recovered. Do not fabricate either. Continue reconstructing the candidate matrix from the 98 registered sources, artifacts and findings; classify each candidate by capability, evidence quality, license, code availability, integration effort and relevance to APK/visual/network channels.

Known registered candidates include PNS Soft/MiniGamer, PNS Bot, Macro Automation Studio, PNS Tools, ZeonBot, BoostBot, A2OH, TetrominoLabPNS, mattebad/Puzzles_Survival_Automation, fidlerro/water-sort-solver, nureha/puzzles-and-survival-water-sort and EXE-Kroxx installer/release repositories. Verify code, provenance and licenses before porting.

## 11. Build strategy — one integrated product release

The next product build is the integrated agent, not another narrow Worker-only milestone:
- Android Worker runtime includes Visual Intelligence, game actions, event/evidence collection, task coordination and supported network capture.
- Debian companion services provide APK Intelligence, heavy asset/decompiler analysis, PCAP/stream/protocol decoding and indexing.
- Sentinel orchestrates all three channels and performs correlation/decision/reporting.
- Ship compatible Android and Debian components with one versioned protocol and capability manifest.
- CI builds/tests all components, packages the Android APK and Debian companion bundle/container, produces hashes/SBOM/signature metadata and a single release manifest.
- Field-test on Redmi 10C: OCR/visual state, one resource march, one non-premium daily quest, network capture forwarding integrity, payload decoder behavior on available plaintext, and end-to-end correlation.
- Fix defects directly in this integrated build. Do not impose extra public intermediate releases. A capability may be marked unavailable only with a specific OS/permission/technical reason and a working fallback path.

## 12. Acceptance criteria

The integrated agent is ready when:
- APK intelligence can acquire/hash the target package, parse manifest/DEX/assets/IL2CPP/Lua, and output searchable versioned findings.
- Visual intelligence can combine Accessibility + OCR + CV, classify the key game screens and verify state transitions.
- Network intelligence can capture and reconstruct available traffic through a documented, connectivity-preserving path; decode identified framing and readable payload fields; explicitly mark encrypted/unknown payloads.
- Shared event bus and correlation engine link APK candidates, UI actions, network events and outcomes with confidence/provenance.
- Game Action Engine completes and verifies one resource march and one non-premium daily quest on Redmi 10C.
- Evidence is redacted, reproducible and includes hashes/build IDs.
- Android and Debian artifacts pass automated tests and signed artifact verification.
- No secrets or personal data are exposed; no unauthorized traffic modification or hidden routing changes occur.

## 13. Game-service compliance and account risk

The research registry includes the official Puzzles & Survival Terms of Use. The reviewed terms prohibit bots, unauthorized scripts and third-party software designed to automate access/use. Running automated gameplay may therefore lead to restrictions, suspension or account termination. This agent is for authorized research and user-directed operation; this technical specification does not imply publisher approval or protection from enforcement. Do not design stealth, anti-detection or ban-evasion behavior.

## 14. Change control

Project scope is limited to PNS Sentinel, PNS Worker, the designated Redmi 10C, Debian research node, dedicated `psurvival` Supabase resources and Osiris Memory records for this project. The user's broad project authorization covers implementation and repository changes within this scope. Production database schema/functions/deployments and device VPN/routing changes require explicit review and consent where platform-level permission or production impact applies.


## 13. Network forwarding implementation update — 2026-12-06

The Android branch now contains the first real, opt-in per-app forwarding path:

- `PnsNetworkVpnService` is declared as an Android `VpnService` with the required binding permission and foreground-service subtype.
- The UI has explicit Start/Stop controls. Start invokes Android's `VpnService.prepare` consent flow; no VPN starts automatically.
- `Builder.addAllowedApplication(selectedGamePackage)` routes only the selected game package into the TUN. The Worker app and its local proxy remain outside the allowlist to avoid routing loops.
- A loopback-only SOCKS5 server is bound to `127.0.0.1:1080`; pinned HevSocks5Tunnel 2.20.0 forwards TUN TCP/UDP traffic through it to the underlying network. The server uses HevSocks5Server 2.14.0.
- Native components are pinned by immutable commit SHA, their MIT license texts are included, and a CI script builds arm64-v8a libraries with the Android NDK.
- Startup checks wait for the local SOCKS listener and native tunnel worker. Failure paths close the TUN, stop the local proxy and remove the foreground notification.
- The service emits per-game tunnel packet/byte counters into the shared timeline. No raw packet payloads are persisted by this forwarding layer.

**Important acceptance boundary:** this is the forwarding foundation, not yet the complete Network Intelligence channel. The native TUN path has not yet passed its first CI native build or Redmi 10C field test at this checkpoint. There is no packet tap/PCAP export, TCP stream reassembly on Android, payload classification, protocol decoding or live APK/visual/network payload correlation yet. Do not claim packet-content capture or call the agent install-ready until those are implemented and tested.

Before enabling it on the phone, validate that game TCP, UDP/QUIC, DNS, IPv4 and IPv6 continue to work through the local SOCKS forwarder; test proxy/tunnel crash recovery; and verify that stopping the service immediately restores normal routing. The user must initiate VPN consent and the selected game package must be the only allowed application.


## 14. In-memory packet tap and safe protocol metadata — 2026-12-06

The Android TUN forwarding source now includes a bounded native packet tap:
- Ring capacity: 512 packets, up to 2,048 bytes per packet; oldest entries are zeroed and dropped on overflow, with a cumulative drop counter.
- Both game-to-network and network-to-game IP packets are tapped before/after the lwIP forwarding boundary.
- JNI drains packed packet records to the Android process once per second. The native ring slots are zeroed when drained and reset on tunnel stop/start.
- Kotlin immediately wipes each Java packet batch after parsing. No PCAP or raw packet file is written.
- NetworkPacketAnalyzer extracts IP/TCP/UDP endpoints, per-flow byte/packet counters, DNS query names, HTTP method/host/path metadata with query strings removed, TLS ClientHello SNI where the handshake is present in a single packet, TLS application-data classification, QUIC version hints and heuristic length-prefix candidates.
- Authorization, Cookie, Set-Cookie, request bodies and raw payload bytes are not emitted. TLS remains classified as encrypted; no TLS interception/decryption is attempted.
- The analyzer aggregates safe metadata by flow and publishes it into the shared event timeline. Packet-ring overflow is separately reported.

Known limitations still to close:
- TCP segments are not yet reassembled on Android, so TLS ClientHello or HTTP headers split across packets may be classified as incomplete/opaque. Debian PCAP tooling provides offline TCP reconstruction, but the live Android analyzer still needs bounded in-memory stream reassembly.
- IPv4 non-initial fragments are skipped; IPv6 fragment packets with non-zero offsets are skipped. Unsupported IP protocols are not decoded.
- This source-level implementation has not yet passed the latest native patch build, Kotlin unit tests or Redmi 10C field validation at this checkpoint.
- Do not describe the live analyzer as a complete game protocol decoder. Custom JuFeng frame parsing and command correlation remain pending static/runtime corroboration.


## 15. Bounded live TCP stream reassembly — 2026-12-06

The live Android analyzer now includes a per-flow/per-direction TCP reassembler:
- Tracks 32-bit TCP sequence numbers modulo 2^32.
- Handles contiguous segments, out-of-order segments, retransmission overlap and sequence wraparound within a bounded pending window.
- Maximum contiguous stream buffer is 16 KiB per direction; pending segment count is capped at 32.
- Protocol classification runs against the reassembled byte stream, allowing HTTP headers and TLS ClientHello/SNI to be recognized when split across TCP packets.
- If a stream remains unclassified at the cap, it is classified opaque/incomplete; no raw payload is exported.
- Raw stream buffers and pending segments are zeroed after classification, on FIN/RST, on flow eviction, on service stop, and after 30 seconds of flow inactivity.
- Added unit tests for out-of-order segments, overlapping retransmission, sequence wraparound, reset and split HTTP header redaction.

The reassembler and integration are source-complete but still require latest-head Android unit/NDK/signed-build CI and Redmi 10C field validation. UDP payloads are classified per datagram; DNS names and QUIC hints are metadata only. This does not decrypt TLS or decode proprietary game payloads.
