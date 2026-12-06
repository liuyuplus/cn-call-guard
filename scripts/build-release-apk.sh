#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

if [[ ! -f "$ROOT_DIR/keystore.properties" ]]; then
  echo "Missing keystore.properties." >&2
  echo "Run scripts/create-release-keystore.sh first, or copy keystore.properties.example and fill it in." >&2
  exit 1
fi

cd "$ROOT_DIR"
python3 scripts/verify-privacy-contract.py
python3 scripts/verify-call-policy-contract.py
python3 scripts/build-offline-seed-db.py
python3 scripts/verify-offline-seed-db.py
./gradlew :app:assembleRelease

APK="$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$APK" ]]; then
  echo "Release APK was not produced at $APK" >&2
  exit 1
fi

SHA_FILE="$APK.sha256"
shasum -a 256 "$APK" > "$SHA_FILE"

echo "Release APK:"
echo "  $APK"
echo "SHA-256:"
cat "$SHA_FILE"
