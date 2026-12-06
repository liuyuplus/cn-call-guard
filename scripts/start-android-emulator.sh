#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AVD_NAME="${AVD_NAME:-cncallguard-api34}"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
BOOT_TIMEOUT_SECS="${BOOT_TIMEOUT_SECS:-120}"
EMULATOR_LOG="${EMULATOR_LOG:-${TMPDIR:-/tmp}/cncallguard-emulator.log}"

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

SDK_DIR="$(sed -n 's/^sdk.dir=//p' "$ROOT_DIR/local.properties" | head -1)"
export ANDROID_SDK_ROOT="$SDK_DIR"
export ANDROID_HOME="$SDK_DIR"
ADB="${ADB:-}"
if [[ -z "$ADB" && -x "$SDK_DIR/platform-tools/adb" ]]; then
  ADB="$SDK_DIR/platform-tools/adb"
elif [[ -z "$ADB" ]]; then
  ADB="$(command -v adb || true)"
fi
EMULATOR="$SDK_DIR/emulator/emulator"

if [[ ! -x "$EMULATOR" ]]; then
  echo "Emulator is not installed. Run scripts/setup-android-emulator.sh first." >&2
  exit 1
fi

if [[ -n "$ADB" ]]; then
  "$ADB" start-server >/dev/null || true
  EXISTING="$("$ADB" devices | awk '$1 ~ /^emulator-/ && $2 == "device" { print $1; exit }')"
  if [[ -n "$EXISTING" ]]; then
    echo "Emulator already running: $EXISTING"
    exit 0
  fi
fi

if ! "$EMULATOR" -list-avds | grep -qx "$AVD_NAME"; then
  echo "AVD $AVD_NAME not found. Run scripts/setup-android-emulator.sh first." >&2
  "$EMULATOR" -list-avds >&2 || true
  exit 1
fi

echo "Starting AVD $AVD_NAME"
nohup "$EMULATOR" \
  -avd "$AVD_NAME" \
  -netdelay none \
  -netspeed full \
  -no-snapshot-load \
  >"$EMULATOR_LOG" 2>&1 &
EMULATOR_PID=$!

echo "Emulator process: $EMULATOR_PID"
echo "Emulator log: $EMULATOR_LOG"

if [[ -z "$ADB" ]]; then
  echo "adb not found; emulator was started but boot status cannot be checked." >&2
  exit 0
fi

deadline=$((SECONDS + BOOT_TIMEOUT_SECS))
while (( SECONDS < deadline )); do
  SERIAL="$("$ADB" devices | awk '$1 ~ /^emulator-/ && $2 == "device" { print $1; exit }')"
  if [[ -n "$SERIAL" ]]; then
    BOOTED="$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
    if [[ "$BOOTED" == "1" ]]; then
      echo "Emulator ready: $SERIAL"
      exit 0
    fi
  fi
  if ! kill -0 "$EMULATOR_PID" 2>/dev/null; then
    echo "Emulator exited during startup. Last log lines:" >&2
    tail -40 "$EMULATOR_LOG" >&2 || true
    exit 1
  fi
  sleep 2
done

echo "Emulator is still booting after ${BOOT_TIMEOUT_SECS}s." >&2
echo "Check: $EMULATOR_LOG" >&2
exit 1
