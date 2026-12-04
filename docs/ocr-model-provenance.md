# OCR model and runtime provenance

All model artifacts are downloaded at build time by `scripts/prepare-ocr-models.sh`. They are not fetched at runtime and are not committed as opaque binary blobs.

## Pinned artifacts

| Component | Immutable source | SHA-256 | Size |
|---|---|---|---:|
| PP-OCRv5 mobile detector | [PaddlePaddle/PP-OCRv5_mobile_det_onnx @ e6f4fa85f00e](https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/tree/e6f4fa85f00e168c862bc462aebca69eef9b3d3d) | `a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d` | 4,826,518 |
| PP-OCRv5 East-Slavic recognizer | [PaddlePaddle/eslav_PP-OCRv5_mobile_rec_onnx @ 9a32171fc571](https://huggingface.co/PaddlePaddle/eslav_PP-OCRv5_mobile_rec_onnx/tree/9a32171fc5718746875e1a261818884517975013) | `b3018ef2b09a0250b6e0c8e871c927098363e5fd4df890cc68e8358eb0aaf1bd` | 7,887,627 |
| East-Slavic recognizer config (includes exact character dictionary) | Same immutable recognizer revision, `inference.yml` | `025039bac23eb4a308efcefa4d58eab3af440767815c6ba6938468bf6353ee5a` | 4,538 |
| Source character dictionary for independent consistency check | [PaddleOCR @ 5cf92330404e](https://github.com/PaddlePaddle/PaddleOCR/blob/5cf92330404ea5860077b488557bdce2268e980e/ppocr/utils/dict/ppocrv5_eslav_dict.txt) | `3e95f1581557162870cacdba5af91a4c6be2890710d395b0c3c7578e7ee5e6eb` | 1,663 |

The recognizer configuration contains 517 character entries; the pinned source dictionary contains 517 lines. The build script verifies both hashes and the count before placing model assets into the APK.

## Runtime and source

- PaddleOCR Android SDK source: [PaddlePaddle/PaddleOCR @ 5cf92330404e](https://github.com/PaddlePaddle/PaddleOCR/tree/5cf92330404ea5860077b488557bdce2268e980e/deploy/ppocr-android/ppocr-sdk), Apache-2.0. Kotlin sources are vendored under `app/src/main/java/com/paddle/ocr` with their upstream license headers.
- ONNX Runtime Android: `com.microsoft.onnxruntime:onnxruntime-android:1.21.1`.
- OpenCV Android: `com.quickbirdstudios:opencv:4.5.3`.
- Coroutines Android: `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0`.

The selected inference path is ONNX Runtime CPU. No Vulkan, GPU delegate, root, Shizuku, device-specific graphics API or network access at inference time is required.

## Validation status

- Detector ONNX downloaded from the pinned official Hugging Face revision; SHA-256 verified.
- East-Slavic recognizer ONNX downloaded from the pinned official Hugging Face revision; SHA-256 verified.
- East-Slavic YAML config and source dictionary downloaded; SHA-256 verified; both contain 517 character entries.
- Host-side ONNX Runtime CPU smoke test passed in GitHub Actions: both detector and recognizer sessions loaded, inference returned finite tensors, and the recognizer output class count matched the 517-character East-Slavic dictionary plus space and CTC blank (519 classes).
- Android APK packaging and signing passed in workflow run `47387781688`; physical screenshot inference and real-game recognition remain pending Redmi 10C validation. Host ONNX smoke success is not a substitute for the phone test.
