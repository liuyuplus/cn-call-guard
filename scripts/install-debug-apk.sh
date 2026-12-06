#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

ADB="${ADB:-}"
if [[ -z "$ADB" && -f "$ROOT_DIR/local.properties" ]]; then
  SDK_DIR="$(sed -n 's/^sdk.dir=//p' "$ROOT_DIR/local.properties" | head -1)"
  if [[ -n "$SDK_DIR" && -x "$SDK_DIR/platform-tools/adb" ]]; then
    ADB="$SDK_DIR/platform-tools/adb"
  fi
fi
if [[ -z "$ADB" ]]; then
  ADB="$(command -v adb || true)"
fi
if [[ -z "$ADB" ]]; then
  echo "adb not found. Set ADB=/path/to/adb or install Android platform-tools." >&2
  exit 1
fi

cd "$ROOT_DIR"
python3 scripts/verify-privacy-contract.py
python3 scripts/verify-call-policy-contract.py
python3 scripts/build-offline-seed-db.py
python3 scripts/verify-offline-seed-db.py
./gradlew :app:assembleDebug

if [[ ! -f "$APK" ]]; then
  echo "Debug APK was not produced at $APK" >&2
  exit 1
fi

"$ADB" start-server >/dev/null
DEVICE_COUNT="$("$ADB" devices | awk 'NR > 1 && $2 == "device" { count++ } END { print count + 0 }')"
if [[ "$DEVICE_COUNT" -eq 0 ]]; then
  echo "No authorized Android device found." >&2
  echo "Enable USB debugging, connect the phone, and accept the RSA prompt." >&2
  "$ADB" devices
  exit 1
fi

"$ADB" install -r "$APK"
"$ADB" shell monkey -p app.cncallguard 1 >/dev/null

echo "Installed and launched CN Call Guard."
echo "Next: open 设备自检, then tap 来电筛选授权 on the home screen."
