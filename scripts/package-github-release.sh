#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
VARIANT="${1:-debug}"

if [[ "$VARIANT" != "debug" && "$VARIANT" != "release" ]]; then
  echo "Usage: scripts/package-github-release.sh [debug|release]" >&2
  exit 1
fi

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

find_aapt() {
  local sdk_dir=""
  if [[ -f "$ROOT_DIR/local.properties" ]]; then
    sdk_dir="$(sed -n 's/^sdk.dir=//p' "$ROOT_DIR/local.properties" | head -1)"
  fi
  if [[ -n "$sdk_dir" ]]; then
    find "$sdk_dir/build-tools" -name aapt -type f 2>/dev/null | sort | tail -1
  fi
}

metadata() {
  sqlite3 "$ROOT_DIR/app/src/main/res/raw/cn_offline_seed.db" \
    "SELECT value FROM metadata WHERE key = '$1' LIMIT 1;"
}

cd "$ROOT_DIR"

python3 scripts/verify-privacy-contract.py
python3 scripts/verify-call-policy-contract.py
python3 scripts/build-offline-seed-db.py
python3 scripts/verify-offline-seed-db.py

if [[ "$VARIANT" == "release" ]]; then
  if [[ ! -f "$ROOT_DIR/keystore.properties" ]]; then
    echo "Missing keystore.properties for release build." >&2
    echo "Run scripts/create-release-keystore.sh first." >&2
    exit 1
  fi
  ./gradlew :app:assembleRelease
  APK_IN="$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"
else
  ./gradlew :app:assembleDebug
  APK_IN="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
fi

if [[ ! -f "$APK_IN" ]]; then
  echo "APK was not produced at $APK_IN" >&2
  exit 1
fi

VERSION_NAME="$(sed -n 's/^[[:space:]]*versionName[[:space:]]*"\([^"]*\)".*/\1/p' app/build.gradle | head -1)"
VERSION_CODE="$(sed -n 's/^[[:space:]]*versionCode[[:space:]]*\([0-9][0-9]*\).*/\1/p' app/build.gradle | head -1)"
PACKAGE_NAME="$(sed -n 's/^[[:space:]]*applicationId[[:space:]]*"\([^"]*\)".*/\1/p' app/build.gradle | head -1)"
BUILD_ID="$(cat app/src/main/res/raw/cn_offline_seed_build_id.txt | tr -d '\n')"
SHORT_BUILD_ID="${BUILD_ID:0:12}"
OUT_DIR="$ROOT_DIR/release/cn-call-guard-v${VERSION_NAME}-${VARIANT}"
APK_OUT="$OUT_DIR/CN-Call-Guard-v${VERSION_NAME}-${VARIANT}.apk"
AAPT="$(find_aapt)"

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"
cp "$APK_IN" "$APK_OUT"
cp app/src/main/res/raw/cn_offline_seed_build_id.txt "$OUT_DIR/cn_offline_seed_build_id.txt"

APK_SHA="$(shasum -a 256 "$APK_OUT" | awk '{print $1}')"
DB_SHA="$(shasum -a 256 app/src/main/res/raw/cn_offline_seed.db | awk '{print $1}')"
printf "%s  %s\n" "$APK_SHA" "$(basename "$APK_OUT")" > "$APK_OUT.sha256"
printf "%s  cn_offline_seed.db\n" "$DB_SHA" > "$OUT_DIR/cn_offline_seed.db.sha256"

{
  echo "# CN Call Guard v${VERSION_NAME} ${VARIANT}"
  echo
  echo "- Package: \`${PACKAGE_NAME}\`"
  echo "- Version: \`${VERSION_NAME}\` (${VERSION_CODE})"
  echo "- Variant: \`${VARIANT}\`"
  echo "- Policy: only notify, never auto-hang-up"
  echo "- Policy check: allow/notify actions only; reject/silence/hang-up APIs forbidden"
  echo "- Distribution: APK only, outside Google Play"
  echo "- Android backup: disabled for app data"
  echo "- Offline DB schema: \`$(metadata schema_version)\`"
  echo "- Offline DB build id: \`${SHORT_BUILD_ID}\`"
  echo "- Phone prefixes: \`$(metadata phone_prefix_count)\`"
  echo "- Area codes: \`$(metadata area_code_count)\`"
  echo "- Marked numbers: \`$(metadata marked_count)\`"
  echo "- Common numbers: \`$(metadata common_count)\`"
  echo "- MVNO prefixes: \`$(metadata mvno_count)\`"
  echo
  echo "## Assets"
  echo
  echo "- \`$(basename "$APK_OUT")\`"
  echo "- \`$(basename "$APK_OUT").sha256\`"
  echo "- \`cn_offline_seed.db.sha256\`"
  echo "- \`cn_offline_seed_build_id.txt\`"
  echo
  echo "## APK SHA-256"
  echo
  echo '```text'
  cat "$APK_OUT.sha256"
  echo '```'
  echo
  echo "## Permissions"
  echo
  echo '```text'
  if [[ -n "$AAPT" && -x "$AAPT" ]]; then
    "$AAPT" dump permissions "$APK_OUT"
  else
    echo "aapt not found; permission dump skipped"
  fi
  echo '```'
  echo
  echo "## First Test Flow"
  echo
  echo "1. Install the APK."
  echo "2. Open CN Call Guard."
  echo "3. Grant call screening role."
  echo "4. Allow notifications if Android asks."
  echo "5. Open device diagnostics and confirm schema/build id/counts."
  echo "6. Use test numbers, then make a real incoming call."
} > "$OUT_DIR/release-notes.md"

{
  echo "package=$PACKAGE_NAME"
  echo "versionName=$VERSION_NAME"
  echo "versionCode=$VERSION_CODE"
  echo "variant=$VARIANT"
  echo "offlineSchema=$(metadata schema_version)"
  echo "offlineBuildId=$BUILD_ID"
  echo "apk=$(basename "$APK_OUT")"
  echo "apkSha256=$APK_SHA"
  echo "offlineDbSha256=$DB_SHA"
  echo "phonePrefixCount=$(metadata phone_prefix_count)"
  echo "areaCodeCount=$(metadata area_code_count)"
  echo "markedCount=$(metadata marked_count)"
  echo "commonCount=$(metadata common_count)"
  echo "mvnoCount=$(metadata mvno_count)"
} > "$OUT_DIR/release-manifest.properties"

echo "Release package written to:"
echo "  $OUT_DIR"
echo
echo "Upload these files to GitHub Releases:"
find "$OUT_DIR" -maxdepth 1 -type f -print | sort
