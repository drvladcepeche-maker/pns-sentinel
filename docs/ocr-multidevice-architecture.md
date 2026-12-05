# PNS Sentinel: multi-device screen recognition architecture

Status: implementation decision, not a release approval.

## Context and observed failure modes

The current Android worker captures a display screenshot and passes the entire bitmap to Tesseract4Android with one fixed `PSM_SINGLE_BLOCK` pass. The classifier consumes only the flattened text string; it does not use OCR geometry or per-line confidence.

Observed failures on Redmi 10C:

1. The actual hero header was read as `Геройс Состав`, while the classifier returned `unknown`.
2. Adding more keywords and lowering the score threshold improved synthetic unit cases but did not prove recognition on the real screen.
3. Switching the whole screenshot to `PSM_SPARSE_TEXT` produced noisy text on a real game offer screen. Sparse mode is not a safe global replacement.
4. The current rules are keyword-count based. They do not compare approximate phrase matches, use bounding boxes, or require independent evidence.
5. The worker's OCR result already exposes normalized 0..10000 bounds, but classification currently ignores them.
6. Android screenshot capture uses `AccessibilityService.takeScreenshot`, available from API 30. Older supported app API levels currently return unsupported rather than using a capture fallback.

These are pipeline and architecture limitations, not just a missing keyword.

## Repository research

### Selected OCR direction: PaddleOCR PP-OCRv5 + ONNX Runtime Android (official Paddle SDK)

- [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) provides a mobile text-detection and text-recognition pipeline. PP-OCRv5 has dedicated Cyrillic recognition models; the East-Slavic model supports Russian, Belarusian, Ukrainian and English.
- [PaddleOCR official Android deployment](https://github.com/PaddlePaddle/PaddleOCR/tree/5cf92330404ea5860077b488557bdce2268e980e/deploy/ppocr-android) provides an SDK/demo split, ONNX Runtime Android 1.21.1, OpenCV 4.5.3, CPU inference, bitmap input, text confidence, quadrilateral boxes, and stage timings. It documents PP-OCRv5 mobile ONNX detection/recognition models and minSdk 26. This is now the preferred Android integration base.
- [nihui/ncnn-android-ppocrv5](https://github.com/nihui/ncnn-android-ppocrv5) and [equationl/paddleocr4android](https://github.com/equationl/paddleocr4android) remain alternative Android deployment references, but ncnn is no longer the selected first integration path because the official PaddleOCR Android SDK already supplies an ONNX Runtime-based Kotlin pipeline.
- [MistAsh/ncnn-android-ppocrv5-ru-fuzzy](https://github.com/MistAsh/ncnn-android-ppocrv5-ru-fuzzy) is a useful proof-of-concept: it replaces the default recognizer with a Cyrillic PP-OCRv5 model and applies fuzzy text matching. It has no top-level license file, so do not copy its project code or assets into PNS Sentinel without separately establishing reuse rights. Use the official PaddleOCR model and the BSD-licensed upstream ncnn sample as the implementation sources instead.
- [MaaFramework](https://github.com/MaaXYZ/MaaFramework) demonstrates a mature image-based automation architecture: recognition coordinates are scaled back to the raw screenshot coordinate space; it supports multiple screenshot methods and warns against lossy JPEG capture for image matching. Adopt these design principles, not the entire framework.
- [FIRERPA/LAMDA](https://github.com/firerpa/lamda) demonstrates combining accessibility selectors, OCR and image matching for custom-drawn game UI, but its deployment assumptions include root and its server components are not suitable for this unrooted, self-contained Worker.

### Why not use ML Kit as the primary OCR

The game's current UI is Russian. The supported script/model coverage of common on-device ML Kit Text Recognition APIs does not provide the required Cyrillic recognizer. PP-OCRv5 has an explicit East-Slavic/Cyrillic model.

## Decision

Replace the one-pass whole-screen Tesseract-only path with a device-independent recognition pipeline:

1. **Capture adapter** — capture the game display as a lossless bitmap; record raw width, height, rotation, density, Android API and capture method. Keep capture separate from OCR.
2. **Image normalization** — preserve aspect ratio; never assume a fixed 720p/1080p resolution or fixed physical coordinates. The current detector input is capped at a 1600-pixel long side (1920 hard maximum), with dimensions rounded to model-compatible multiples of 32; retain the transform back to raw screenshot coordinates.
3. **Primary OCR** — PP-OCRv5 mobile text detector + East-Slavic/Cyrillic recognizer, deployed with ncnn on CPU. Detection must find separate text regions; recognition returns text, confidence and quadrilateral bounds. CPU is the portable baseline; do not require Vulkan, vendor GPU drivers, root, Shizuku or a particular graphics stack.
4. **Fallback** — retain Tesseract only as a diagnostic/fallback engine during migration, not as a second source whose text is blindly concatenated. Each engine result is tagged with engine, model, image transform and confidence.
5. **Semantic matching** — classify from phrase-level fuzzy matching and independent evidence, not a single substring or total keyword count. Use OCR confidence and normalized geometry. A low-confidence or conflicting result remains `unknown`.
6. **Coordinate mapping** — represent recognition boxes in normalized 0..10000 coordinates and map taps back to the raw screenshot dimensions only at the final input boundary. No device-specific pixel constants.
7. **Device profile** — persist a diagnostic profile (ABI, API level, raw dimensions, rotation, density, capture method, model version and inference timing). Profiles describe the device; they do not contain hard-coded screen layouts.
8. **Safety gate** — screen recognition never authorizes an irreversible action. Unknown, ambiguous or low-confidence screens remain read-only and must stop the scenario.

## Multi-device compatibility targets

- ARM64 is the primary target; keep ARMv7 and x86_64 build support where the native dependency set permits it.
- CPU-only inference must work without a vendor GPU driver.
- Variable resolution, aspect ratio, display density and orientation must not change classification semantics.
- Capture compatibility must be checked per Android API level. For API < 30, do not silently pretend screenshots are supported; implement an explicit, permission-gated fallback or report the device as unsupported.
- The model is Russian-first. Additional language models must be explicit profiles, not inferred from the device locale.

## Validation gates

No release is approved until all gates pass:

1. A fixed screenshot corpus covers city, hero roster, quests, daily quests, map, dialogs/offers and unknown screens. Include real captures from every target phone.
2. Every corpus item records raw screenshot dimensions, OCR output, per-line confidence, boxes, classification and expected category.
3. Unit tests cover OCR phrase variants, OCR confusions, false positives, empty output, ambiguous output and confidence thresholds.
4. Resolution tests replay the same screenshot at multiple scales and aspect-preserving sizes; classification must remain unchanged and boxes must map back within a defined tolerance.
5. Physical test on Redmi 10C, then the five additional phones. Record ABI, Android version, display geometry, model load time, OCR latency, memory and battery impact.
6. Regression requires no false-positive screen category on offers/popups and no actionability from OCR alone.
7. The existing Worker ID, package ID, Supabase schema and read-only safety policy remain unchanged.

## Migration order

1. Build a pinned PP-OCRv5 model preparation pipeline: official mobile detector ONNX + official East-Slavic Paddle inference recognizer exported to ONNX; validate model I/O, dictionary alignment, licenses and SHA-256 checksums.
2. Integrate the official PaddleOCR Android SDK components with ONNX Runtime Android and OpenCV; retain CPU-only baseline and normalized quadrilateral output.
3. Add preprocessing/geometry tests and the phrase-level classifier.
4. Run the screenshot corpus offline in CI before installing anything.
5. Install the signed APK in-place on Redmi 10C using the established `/data/local/tmp` + `adb install -r` procedure; preserve app data and Worker ID.
6. Only after Redmi 10C passes, validate the same APK on the five additional devices.

Do not merge to `main` or change Orchestrator/shared infrastructure as part of this work.


## Research update — official Android SDK selected

The initial ncnn preference has been superseded after inspecting PaddleOCR's current official Android deployment implementation at upstream commit `5cf92330404ea5860077b488557bdce2268e980e`.

The official Android SDK uses:
- ONNX Runtime Android 1.21.1;
- OpenCV 4.5.3;
- Android minSdk 26 / Java 17;
- bitmap or image-byte input;
- detected quadrilateral boxes, recognized text and per-line confidence;
- detection/recognition timings and explicit release lifecycle;
- a reusable SDK module separate from its demo app.

This better matches the existing Kotlin Android Worker than introducing a new JNI/ncnn bridge. It also avoids copying an unlicensed third-party Cyrillic proof-of-concept.

### Model compatibility decision

- Detection: official `PP-OCRv5_mobile_det` ONNX model.
- Recognition: official `eslav_PP-OCRv5_mobile_rec` model, configured with its matching `ppocrv5_eslav_dict.txt` character dictionary and exported to ONNX if no official ONNX artifact is published.
- The East-Slavic model configuration defines a 48x320 recognition input and maximum text length 25. The model and dictionary must be treated as one indivisible versioned pair.
- Do not substitute the generic Latin/English PP-OCRv5 recognizer for Russian UI.
- The official Android SDK's generic recognizer path must be verified against the East-Slavic model output head and dictionary before adoption; successful model loading alone is not sufficient.

### C1 additional exit evidence

Before C1 is marked complete:
1. Obtain the official detector and East-Slavic recognizer inference packages from the Paddle model repository.
2. Verify model archive contents and upstream SHA-256 values; if upstream does not publish hashes, calculate and pin our own.
3. Export the East-Slavic recognizer to ONNX using pinned Paddle/Paddle2ONNX versions.
4. Validate ONNX input/output names, shapes, dtype, and output dimension against the exact East-Slavic dictionary length.
5. Run a host-side smoke test on representative Russian text crops and confirm decoded Cyrillic output.
6. Record licenses for model files, PaddleOCR SDK source, ONNX Runtime and OpenCV.
7. Only then begin Android integration (C2).
