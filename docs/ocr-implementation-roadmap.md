# PNS Sentinel OCR implementation roadmap and branch checkpoints

Status: approved execution plan. Physical validation is intentionally staged.

## Execution scope

- All implementation, CI, installation, and gameplay validation are performed on the Redmi 10C first.
- The five additional phones are **not** part of the current physical test matrix. They are introduced only after all Redmi 10C tests and operational scenarios pass.
- The architecture must remain device-independent from the start: variable resolution, density, orientation, OEM graphics stack and CPU ABI are treated as runtime properties, not hard-coded assumptions.
- No changes to `main`, Orchestrator, Supabase schema, worker identity, package identity, or safety policy unless a separately approved blocker requires them.
- Preserve in-place APK update procedure: copy to Android `/data/local/tmp`, verify checksum, then `adb install -r`. Never uninstall or clear data.

## Research basis

See [ocr-multidevice-architecture.md](ocr-multidevice-architecture.md) for the failure analysis, GitHub references, model choice and design rationale.

Selected direction:
- PaddleOCR PP-OCRv5 mobile detector + East-Slavic/Cyrillic recognizer.
- Official PaddleOCR Android SDK architecture using ONNX Runtime Android 1.21.1 + OpenCV 4.5.3; CPU baseline.
- The East-Slavic Paddle recognizer must be exported and validated as ONNX with its exact matching Cyrillic dictionary before Android integration.
- OpenCV or equivalent deterministic preprocessing only where required by the model.
- Preserve Tesseract temporarily as diagnostic fallback during migration.
- Phrase/geometry/confidence-aware screen classification; conservative `unknown` on ambiguity.

Do not copy code or model assets from repositories without a verified compatible license. Pin all model files, conversion tools, source commits and SHA-256 checksums.

## Global branch checkpoints

Each checkpoint is a separate Git commit on `feature/pns-live-state-engine`. A checkpoint is complete only when its listed evidence exists. Do not move to a later gate while a required earlier gate is red.

| Checkpoint | Scope | Required evidence / exit condition |
|---|---|---|
| C0 — Research baseline | Root-cause analysis and design decision | Architecture and this roadmap committed; selected repositories and licensing constraints recorded |
| C1 — Model provenance | Obtain official PP-OCRv5 detector ONNX and export East-Slavic recognizer to ONNX | Reproducible conversion script; pinned upstream revisions and conversion toolchain; model metadata, exact dictionary alignment, licenses and SHA-256 manifest; host-side Cyrillic smoke test; no unverified assets |
| C2 — Android inference adapter | Integrate official PaddleOCR Android SDK components with ONNX Runtime and Kotlin adapter | APK builds for Redmi 10C ABI; CPU-only inference; model load/unload lifecycle; text, confidence and quadrilateral output; no game actions |
| C3 — Geometry and classifier | Normalize screenshot, OCR boxes and semantic evidence | Scale/rotation invariance tests; coordinate round-trip tests; fuzzy phrase tests; confidence thresholds; ambiguity stays `unknown` |
| C4 — Offline regression corpus | Build versioned real-screen dataset from Redmi 10C | City, heroes, quests, daily quests, map, dialogs/offers, transitions and unknown screens; expected labels; OCR/classifier metrics; no false actionable result |
| C5 — Redmi 10C physical qualification | Install and exercise the signed APK on the one approved device | In-place update with data and Worker ID preserved; all screen categories and end-to-end read-only scenarios pass; latency/memory/crash evidence recorded |
| C6 — Redmi 10C release candidate | Freeze candidate before expanding hardware matrix | Clean CI; signed artifact hash; repeatable install/rollback evidence; no known critical OCR or safety regression; user approval before introducing other devices |
| C7 — Additional device rollout (deferred) | Introduce the five other phones only after C6 | One-by-one device profiles, compatibility tests and regression corpus extension; do not start before Redmi 10C qualification |

## Redmi 10C test order (C4–C5)

1. Baseline capture metadata and screenshot quality.
2. City screen detection.
3. Heroes roster detection, including the observed Russian header and inventory labels.
4. Quests and daily quests.
5. World map.
6. Dialogs, offers, loading overlays and other unknown screens — must not be misclassified as actionable game screens.
7. Screen transitions and return-to-city flow.
8. Repeat each scenario at least three times after cold and warm app starts.
9. Validate no taps, claims, purchases or other state-changing actions occur in read-only tests.
10. Record OCR latency, model memory, CPU load, crashes and screenshot dimensions.

## Device-independent engineering requirements

- Never key classification to absolute pixel positions or one standard resolution.
- Preserve source aspect ratio; keep the exact transform from model input back to raw screenshot coordinates.
- Normalize boxes to a 0..10000 coordinate space only after mapping to the original screenshot.
- Capture rotation, display dimensions, density, Android API, ABI and capture method in diagnostics.
- CPU inference is mandatory baseline; vendor GPU/Vulkan acceleration is optional and must not alter semantics.
- Do not silently assume screenshot capture support on Android API levels where the current Accessibility capture API is unavailable.
- Keep OCR inference separate from action execution. OCR alone never authorizes an action.
- Treat low confidence, conflicting labels, unsupported capture and missing model as explicit errors or `unknown`, not as guessed classifications.

## Change and checkpoint discipline

At every checkpoint:
1. Commit source, tests, docs and provenance together where practical.
2. Run the relevant CI workflow and record run IDs and conclusions.
3. Record artifact SHA-256 when an APK is produced.
4. Do not install a build until its source commit and CI evidence are identified.
5. After physical testing, record device model, Android version, ABI, screen dimensions, app version, Worker ID preservation, observed result and logs.
6. If a checkpoint fails, commit the diagnosis and fix before advancing. Do not overwrite failed evidence with a later green run.

## Current state

- C0: approved research baseline; architecture and staged checkpoint plan committed.
- C1: **complete** — official detector and East-Slavic ONNX recognizer downloaded from immutable revisions; all four SHA-256 checks pass; YAML and source dictionary each contain 517 entries; CI CPU smoke test successfully loads both ONNX sessions, runs inference, and verifies the 519-class CTC output. See `ocr-model-provenance.md` and workflow run `47388127136`.
- C2: **implemented; CI release build passed** — official PaddleOCR Android SDK Kotlin sources vendored; ONNX Runtime/OpenCV/coroutines dependencies and CPU adapter integrated; model assets packaged into the APK; Tesseract retained as an explicit fallback. Signed release workflow `47387781688` passed and produced version `1.0.14-pns-sentinel` / versionCode 15. A newer build including the ONNX smoke-test packaging changes is pending.
- C3: **implemented; classifier tests passed** — classifier now uses line confidence, normalized text-region geometry, independent evidence, phrase anchors and bounded fuzzy matching. Tests cover generic-word false positives, OCR confusion, low confidence and legacy Tesseract percentage confidence. Debug workflow `47387731586` passed.
- C4: pending — collect and label the Redmi 10C real-screen regression corpus.
- C5–C6: pending — complete physical scenarios, performance and stability qualification on Redmi 10C, then freeze the release candidate.
- C7: deferred — five additional phones remain out of the physical test matrix until C6 passes.
- Physical device scope: Redmi 10C only.
- Five additional devices: explicitly deferred until C6 passes.
