#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
AVD_NAME="${AVD_NAME:-cncallguard-api34}"
API="${API:-34}"
IMAGE="system-images;android-${API};google_apis;arm64-v8a"

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

if [[ ! -f "$ROOT_DIR/local.properties" ]]; then
  echo "Missing local.properties" >&2
  exit 1
fi

SDK_DIR="$(sed -n 's/^sdk.dir=//p' "$ROOT_DIR/local.properties" | head -1)"
if [[ -z "$SDK_DIR" || ! -d "$SDK_DIR" ]]; then
  echo "Android SDK not found. Check sdk.dir in local.properties." >&2
  exit 1
fi

export ANDROID_SDK_ROOT="$SDK_DIR"
export ANDROID_HOME="$SDK_DIR"
SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
AVDMANAGER="$SDK_DIR/cmdline-tools/latest/bin/avdmanager"

if [[ ! -x "$SDKMANAGER" || ! -x "$AVDMANAGER" ]]; then
  echo "sdkmanager/avdmanager not found in $SDK_DIR/cmdline-tools/latest/bin" >&2
  exit 1
fi

echo "SDK: $SDK_DIR"
echo "Installing emulator and $IMAGE"
"$SDKMANAGER" --sdk_root="$SDK_DIR" "emulator" "$IMAGE"

if [[ ! -x "$SDK_DIR/emulator/emulator" ]]; then
  echo "emulator binary was not installed at $SDK_DIR/emulator/emulator" >&2
  exit 1
fi

if "$AVDMANAGER" list avd | grep -q "Name: $AVD_NAME"; then
  echo "AVD $AVD_NAME already exists"
else
  echo "Creating AVD $AVD_NAME"
  echo no | "$AVDMANAGER" create avd \
    --name "$AVD_NAME" \
    --package "$IMAGE" \
    --device pixel_6 \
    --force
fi

CONFIG="$HOME/.android/avd/${AVD_NAME}.avd/config.ini"
if [[ -f "$CONFIG" ]]; then
  python3 - "$CONFIG" <<'PY'
from pathlib import Path
import sys
path = Path(sys.argv[1])
text = path.read_text()
updates = {
    "hw.keyboard": "yes",
    "hw.gpu.enabled": "yes",
    "hw.gpu.mode": "auto",
    "hw.ramSize": "4096",
    "hw.gsmModem": "yes",
}
lines = []
seen = set()
for line in text.splitlines():
    key = line.split("=", 1)[0] if "=" in line else None
    if key in updates:
        lines.append(f"{key}={updates[key]}")
        seen.add(key)
    else:
        lines.append(line)
for key, value in updates.items():
    if key not in seen:
        lines.append(f"{key}={value}")
path.write_text("\n".join(lines) + "\n")
PY
fi

echo
echo "Emulator is ready."
echo "Start it with: scripts/start-android-emulator.sh"
echo "Then install the app: scripts/install-debug-apk.sh"
echo "Then run incoming calls: SEQ_END=5 scripts/test-incoming-calls.sh"
