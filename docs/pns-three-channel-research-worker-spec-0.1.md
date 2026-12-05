# PNS Worker — three-channel research specification (0.1)

**Status:** accepted target specification; implementation and device validation are tracked separately.  
**Date:** 2026-12-05  
**Scope:** PNS Sentinel / PNS Worker, Puzzles & Survival on the authorized Redmi 10C, and the corresponding PNS research workspace.

This document records the three-channel architecture requested by the project owner. It supersedes earlier descriptions that treated the Worker only as a UI automation client or excluded all packet observation. It does not claim that the installed Worker 1.0.15 already implements every channel.

## 1. Objective

Build and validate a research Worker that correlates three independent evidence channels:

1. **APK Intelligence** — inventory and inspect the complete installed game package, including the base APK and every split/dynamic-feature APK available to the authorized device; extract static code, metadata, resources, Unity/IL2CPP metadata, asset indexes, strings, schemas and protocol clues.
2. **Live Game Observation** — observe the exact selected game instance while running; capture Accessibility events/tree and screenshots; run on-device OCR; classify screen/state; record timestamped evidence and coordinate bounds.
3. **Network Intelligence** — observe inbound/outbound traffic attributable to the game; collect packet/flow metadata and, where legitimately available in plaintext, message contents and schemas. Correlate traffic with Worker/UI events and APK-derived candidates.

A correlation layer links all three channels on a common monotonic/UTC timeline. It must distinguish confirmed observations from hypotheses.

## 2. Target device and game baseline

- Device: Redmi 10C, Android 13, ADB serial b1c59069.
- Worker package: com.psurvival.worker.migrated, target installed version 1.0.15 / versionCode 16.
- Game package observed by Android: com.global.ztmslg.
- Previously documented game version: 7.0.301, versionCode 371, ARM64.
- Previously copied and hashed package set: five APK components:
  - base.apk
  - split_config.arm64_v8a.apk
  - split_abPack1.apk
  - split_gpdeku.apk
  - split_gpdeku.config.arm64_v8a.apk

The exact current package version, component count, file sizes and SHA-256 values must be re-read from the device/workspace for each research run. Do not assume the previous five-component set is still current.

## 3. Channel A — APK Intelligence

### Required capabilities

- Enumerate package name, version/versionCode, install/update time, signing certificate, ABI and all base/split APK paths.
- Copy APK components read-only to the Debian research workspace; preserve the phone installation and app data.
- Verify each component with SHA-256 and ZIP integrity.
- Inspect binary manifest, permissions, exported components, activities, services, providers, network security config and package relationships.
- Inspect DEX and native libraries; identify Unity/IL2CPP, metadata, symbols/strings and protocol/serialization libraries.
- Index asset packs and bundles without unbounded extraction; extract relevant localization, UI, configuration and game-data clues.
- Build a searchable catalogue of candidate modules, message IDs, request/response handlers, fields, enums, resources and endpoints.
- Record tool/version, source APK hash, extraction bounds, errors and coverage for every result.

### Evidence labels

- static_candidate: found in APK but not confirmed at runtime.
- static_correlated: static clue matched to a live UI or network observation.
- observed: directly observed at runtime.
- confirmed: independently corroborated by at least two channels or by a deterministic repeatable test.
- unverified: evidence is incomplete or ambiguous.

APK contents are untrusted input. Never execute extracted APK code on the host as part of static analysis.

## 4. Channel B — Live Game Observation

### Required capabilities

- Launch the selected installed game through the Worker’s own UI/command path.
- Verify the foreground package before every capture or action.
- Observe Accessibility window/content events and the available UI tree.
- Capture screenshots using Android's supported Accessibility screenshot API.
- Run on-device PaddleOCR/ONNX; retain the Tesseract fallback and report which engine actually ran.
- Record text, line/word bounds, confidence, screen dimensions, rotation, timestamps, package, event source and stable fingerprints.
- Classify screens and normalize observations into typed game-state candidates, retaining uncertainty.
- Compare before/after observations for each permitted Worker action and only mark success when the expected state transition is independently visible.
- Keep screenshots local by default; upload only bounded, redacted evidence needed for diagnosis.

### Action policy

Default research mode is observation-only. The Worker may launch the game and perform read-only observations. Any interactive test must use an explicitly approved, named scenario and its on-device limits. Existing bounded free daily-point reward claim logic remains the only approved gameplay mutation unless separately authorized. No purchases, premium-currency spend, paid packs, battle/attack, PvP, chat, account changes, destructive actions, arbitrary remote coordinates or unrestricted scripts.

## 5. Channel C — Network Intelligence

### Required capabilities

- Attribute observations to the game UID/package where Android permits.
- Capture inbound/outbound packet or flow metadata: timestamps, direction, protocol, source/destination IP and port, DNS names where visible, byte counts, connection lifecycle and retransmission/error indicators where available.
- Preserve packet captures locally in a bounded, rotating research directory; calculate hashes and record capture interface/method and known blind spots.
- Parse plaintext protocols and payloads when the application/network path exposes them without defeating security controls.
- Identify message framing, compression, serialization, command IDs, request/response pairing and timing.
- Match candidate hosts/commands found in APK analysis to observed destinations and UI-triggered events.
- Explicitly label encrypted/opaque payloads; do not infer their contents from packet sizes alone.

### Boundaries

Research is limited to the owner's device, the owner's game session/account and traffic the device is authorized to observe. Do not bypass authentication, anti-cheat, certificate pinning, TLS protections or server access controls; do not extract or replay credentials, session tokens or other users' data. TLS payloads that remain encrypted are recorded only as encrypted metadata/opaque bytes. No packet injection, request replay, server fuzzing or direct game-socket command dispatch is part of this specification.

The current Worker’s TrafficStats UID counters are byte counters, **not packet capture**. They satisfy only coarse traffic-volume telemetry and do not satisfy this channel.

## 6. Three-way correlation model

Every observation/action/flow record should carry:

- run ID and device ID (pseudonymous project identifiers);
- package name, version and APK component hash-set ID;
- monotonic timestamp plus UTC wall-clock timestamp;
- source channel (apk_static, accessibility, screenshot_ocr, packet, flow, worker_action);
- event/action ID and preceding/following observation fingerprint;
- normalized event/state or protocol/message candidate;
- confidence and evidence label;
- redaction status and provenance reference.

The correlation engine should answer:

1. Which APK component/module/resource is a plausible source of a visible UI element?
2. Which Worker action or user action preceded a screen/state change?
3. Which network flow/packet burst followed that event, and in what direction?
4. Does the observed message structure match a static APK candidate?
5. What changed in the game state after the exchange?
6. Which conclusions are confirmed, probable, ambiguous or unknown?

A temporal correlation alone is not proof of causation. Repeat a safe scenario and compare a control run where the action is not performed.

## 7. Required research scenarios

Use only safe, non-destructive, owner-authorized actions. At minimum:

- cold start / launch;
- initial loading and main-screen arrival;
- passive wait on the main screen;
- one read-only screen navigation or refresh;
- one approved bounded free reward claim only if the existing state guard confirms eligibility.

For each scenario collect synchronized APK reference, UI observations and network metadata. Do not sign in, switch accounts or enter credentials as part of an automated test. If the game is already authenticated, do not export account secrets or personal identifiers.

## 8. Deliverables

Store sanitized, reproducible reports in the PNS repository or approved local research workspace:

- analysis/apk-inventory.md — components, hashes, signatures, manifest and coverage.
- analysis/apk-static-findings.md — DEX/IL2CPP/resources/assets/protocol candidates.
- analysis/ui-observations.md — screen classifications, OCR engine/results and event timeline.
- analysis/network-flows.md — hosts, directions, protocols, timestamps, packet/flow metadata.
- analysis/network-messages.md — redacted plaintext structures and message schemas where available.
- analysis/correlation.md — three-channel timelines and evidence-backed findings.
- analysis/limitations.md — blind spots, encrypted payloads, unsupported features and unresolved hypotheses.

Never commit APK binaries, raw PCAPs, raw logcat, cookies, passwords, bearer tokens, session keys, device/account identifiers or unredacted personal data. Keep raw evidence local with restricted access; publish only minimal sanitized excerpts and hashes.

## 9. Acceptance criteria

The three-channel Worker is complete only when all of the following are demonstrated on the Redmi 10C:

- all currently installed APK components are enumerated and individually hashed;
- a reproducible static report covers the relevant DEX/native/Unity/asset content, with coverage limits stated;
- Worker launches the selected game itself and records the launch result;
- a real game screenshot is captured by the Worker and OCR inference is proven on-device with engine, text, bounds, confidence and timing;
- at least three safe UI scenarios produce timestamped observations;
- network capture proves inbound and outbound game-attributable packet/flow observation, not merely UID byte counters;
- any plaintext payloads are parsed only where legitimately available; encrypted traffic is explicitly marked opaque;
- at least one finding is correlated across APK, UI and network channels with repeatable evidence;
- all reports are redacted and no prohibited gameplay/account/server mutation occurred.

## 10. Current implementation status at specification acceptance

This is a target specification, not a release claim. Initial source review indicates:

- APK inventory and per-component SHA-256: partially implemented.
- Full static APK/DEX/IL2CPP/asset analysis: available in separate research tooling and prior research artifacts; not integrated as a complete Worker runtime channel.
- Screenshot/OCR and UI classification: code paths exist in Worker 1.0.15; physical-device inference still requires a real capture result.
- UI-to-APK semantic comparison: incomplete.
- UID traffic byte deltas: implemented.
- Packet capture and payload analysis: not implemented in the installed Worker.
- Three-channel correlation: incomplete.

The next validation run must report actual evidence and must not convert code presence or prior research notes into a claim of successful current-device execution.
