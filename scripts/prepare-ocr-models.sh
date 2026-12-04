#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ASSET_DIR="$ROOT/app/src/main/assets/ocr/models"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

DET_URL="https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/e6f4fa85f00e168c862bc462aebca69eef9b3d3d/inference.onnx?download=true"
REC_URL="https://huggingface.co/PaddlePaddle/eslav_PP-OCRv5_mobile_rec_onnx/resolve/9a32171fc5718746875e1a261818884517975013/inference.onnx?download=true"
REC_CONFIG_URL="https://huggingface.co/PaddlePaddle/eslav_PP-OCRv5_mobile_rec_onnx/resolve/9a32171fc5718746875e1a261818884517975013/inference.yml?download=true"
DICT_URL="https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/5cf92330404ea5860077b488557bdce2268e980e/ppocr/utils/dict/ppocrv5_eslav_dict.txt"

download() {
  local url="$1" output="$2"
  curl --fail --location --retry 4 --retry-all-errors --connect-timeout 20 "$url" --output "$output"
}

download "$DET_URL" "$TMP_DIR/det.onnx"
download "$REC_URL" "$TMP_DIR/rec.onnx"
download "$REC_CONFIG_URL" "$TMP_DIR/rec-inference.yml"
download "$DICT_URL" "$TMP_DIR/eslav_dict.txt"

(
  cd "$TMP_DIR"
  cat > SHA256SUMS <<'EOF'
a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d  det.onnx
b3018ef2b09a0250b6e0c8e871c927098363e5fd4df890cc68e8358eb0aaf1bd  rec.onnx
025039bac23eb4a308efcefa4d58eab3af440767815c6ba6938468bf6353ee5a  rec-inference.yml
3e95f1581557162870cacdba5af91a4c6be2890710d395b0c3c7578e7ee5e6eb  eslav_dict.txt
EOF
  sha256sum --check SHA256SUMS
)

DICT_LINES="$(wc -l < "$TMP_DIR/eslav_dict.txt" | tr -d ' ')"
YAML_CHARS="$(awk '/^  character_dict:/{in_dict=1;next} in_dict && /^  [^ -]/{exit} in_dict && /^  -/{count++} END{print count+0}' "$TMP_DIR/rec-inference.yml")"
if [[ "$DICT_LINES" != "$YAML_CHARS" ]]; then
  echo "East-Slavic dictionary mismatch: text=$DICT_LINES yaml=$YAML_CHARS" >&2
  exit 1
fi

mkdir -p "$ASSET_DIR/det" "$ASSET_DIR/rec" "$ROOT/app/src/main/assets/ocr"
install -m 0644 "$TMP_DIR/det.onnx" "$ASSET_DIR/det/inference.onnx"
install -m 0644 "$TMP_DIR/rec.onnx" "$ASSET_DIR/rec/inference.onnx"
install -m 0644 "$TMP_DIR/rec-inference.yml" "$ASSET_DIR/rec/inference.yml"
install -m 0644 "$TMP_DIR/eslav_dict.txt" "$ROOT/app/src/main/assets/ocr/eslav_dict.txt"

echo "PaddleOCR assets prepared:"
sha256sum "$ASSET_DIR/det/inference.onnx" "$ASSET_DIR/rec/inference.onnx" "$ASSET_DIR/rec/inference.yml"
