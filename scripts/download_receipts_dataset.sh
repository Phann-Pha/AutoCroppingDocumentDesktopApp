#!/usr/bin/env bash
# Downloads the Kaggle "OCR Receipts Text Detection" dataset
# (https://www.kaggle.com/datasets/trainingdatapro/ocr-receipts-text-detection, CC BY-NC-ND 4.0)
# into datasets/ocr-receipts-text-detection. The data is not committed: its license forbids
# redistribution of derivatives, and it is ~55 MB.
#
# Usage: scripts/download_receipts_dataset.sh [targetDir]
set -euo pipefail

SLUG="trainingdatapro/ocr-receipts-text-detection"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TARGET="${1:-$ROOT/datasets/ocr-receipts-text-detection}"

if [[ -f "$TARGET/annotations.xml" ]]; then
  echo "Dataset already present in $TARGET"
  exit 0
fi

mkdir -p "$TARGET"
ZIP="$(mktemp -t receipts.XXXXXX).zip"
trap 'rm -f "$ZIP"' EXIT

if command -v kaggle >/dev/null 2>&1; then
  kaggle datasets download -d "$SLUG" -p "$(dirname "$ZIP")" -o
  mv "$(dirname "$ZIP")/ocr-receipts-text-detection.zip" "$ZIP"
else
  # The public download endpoint works without credentials for this dataset.
  curl -fL --retry 3 -o "$ZIP" "https://www.kaggle.com/api/v1/datasets/download/$SLUG"
fi

unzip -q -o "$ZIP" -d "$TARGET"
echo "Extracted to $TARGET: $(ls "$TARGET/images" | wc -l | tr -d ' ') images"
