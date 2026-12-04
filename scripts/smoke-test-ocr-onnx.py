#!/usr/bin/env python3
"""CPU smoke test for pinned PaddleOCR ONNX models and the East-Slavic CTC dictionary."""

from pathlib import Path
import sys

import numpy as np
import onnxruntime as ort

root = Path(__file__).resolve().parents[1]
models = root / "app" / "src" / "main" / "assets" / "ocr" / "models"
det_path = models / "det" / "inference.onnx"
rec_path = models / "rec" / "inference.onnx"
config_path = models / "rec" / "inference.yml"
dict_path = root / "app" / "src" / "main" / "assets" / "ocr" / "eslav_dict.txt"

for path in (det_path, rec_path, config_path, dict_path):
    if not path.is_file() or path.stat().st_size == 0:
        raise SystemExit(f"Missing/empty OCR asset: {path}")

providers = ["CPUExecutionProvider"]
det = ort.InferenceSession(str(det_path), providers=providers)
rec = ort.InferenceSession(str(rec_path), providers=providers)

def concrete_shape(input_meta, defaults):
    shape = []
    for index, dim in enumerate(input_meta.shape):
        if isinstance(dim, int) and dim > 0:
            shape.append(dim)
        else:
            shape.append(defaults[index])
    return shape

det_input = det.get_inputs()[0]
det_shape = concrete_shape(det_input, [1, 3, 640, 640])
det_data = np.zeros(det_shape, dtype=np.float32)
det_outputs = det.run(None, {det_input.name: det_data})
if not det_outputs or not np.isfinite(det_outputs[0]).all():
    raise SystemExit("Detector produced missing or non-finite output")

rec_input = rec.get_inputs()[0]
rec_shape = concrete_shape(rec_input, [1, 3, 48, 320])
rec_data = np.zeros(rec_shape, dtype=np.float32)
rec_outputs = rec.run(None, {rec_input.name: rec_data})
if not rec_outputs or not np.isfinite(rec_outputs[0]).all():
    raise SystemExit("Recognizer produced missing or non-finite output")

dictionary_count = sum(1 for line in dict_path.read_text(encoding="utf-8").splitlines() if line)
recognition_shape = tuple(rec_outputs[0].shape)
if len(recognition_shape) != 3:
    raise SystemExit(f"Unexpected CTC output rank: {recognition_shape}")
expected_classes = dictionary_count + 2  # dictionary + appended space + CTC blank
if recognition_shape[-1] != expected_classes:
    raise SystemExit(
        f"East-Slavic dictionary/model mismatch: output_classes={recognition_shape[-1]} "
        f"expected={expected_classes} (dictionary={dictionary_count}, space=1, blank=1)"
    )

print(f"ONNX Runtime: {ort.__version__}")
print(f"Detector input={det_shape} output={tuple(det_outputs[0].shape)}")
print(f"Recognizer input={rec_shape} output={recognition_shape}")
print(f"East-Slavic dictionary entries={dictionary_count}; CTC classes={expected_classes}")
print("PaddleOCR ONNX CPU smoke test: PASS")
