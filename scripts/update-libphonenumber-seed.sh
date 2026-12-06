#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SEED_DIR="$ROOT/data/phone_number_seed"

echo "Downloading latest Google libphonenumber CN geocoding & carrier tables..."
curl -fsSL --max-time 30 \
  "https://raw.githubusercontent.com/google/libphonenumber/master/resources/geocoding/zh/86.txt" \
  -o "$SEED_DIR/libphonenumber_86_geo.txt"
curl -fsSL --max-time 30 \
  "https://raw.githubusercontent.com/google/libphonenumber/master/resources/carrier/zh/86.txt" \
  -o "$SEED_DIR/libphonenumber_86_carrier.txt"

python3 "$ROOT/scripts/build-offline-seed-db.py"
python3 "$ROOT/scripts/verify-offline-seed-db.py"
echo "Done. Rebuild APK to bundle the updated offline seed database."
