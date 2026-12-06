#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PACKAGE="app.cncallguard"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="$ROOT_DIR/device-test/$STAMP"
INSTALL_FIRST="false"

if [[ "${1:-}" == "--install" ]]; then
  INSTALL_FIRST="true"
fi

find_adb() {
  local sdk_dir=""
  if [[ -f "$ROOT_DIR/local.properties" ]]; then
    sdk_dir="$(sed -n 's/^sdk.dir=//p' "$ROOT_DIR/local.properties" | head -1)"
  fi
  if [[ -n "$sdk_dir" && -x "$sdk_dir/platform-tools/adb" ]]; then
    echo "$sdk_dir/platform-tools/adb"
    return
  fi
  command -v adb || true
}

ADB="${ADB:-$(find_adb)}"
if [[ -z "$ADB" ]]; then
  echo "adb not found. Set ADB=/path/to/adb or install Android platform-tools." >&2
  exit 1
fi

"$ADB" start-server >/dev/null
DEVICE_COUNT="$("$ADB" devices | awk 'NR > 1 && $2 == "device" { count++ } END { print count + 0 }')"
if [[ "$DEVICE_COUNT" -eq 0 ]]; then
  echo "No authorized Android device found." >&2
  "$ADB" devices
  exit 1
fi
if [[ "$DEVICE_COUNT" -gt 1 && -z "${ANDROID_SERIAL:-}" ]]; then
  echo "Multiple devices found. Set ANDROID_SERIAL to choose one." >&2
  "$ADB" devices
  exit 1
fi

if [[ "$INSTALL_FIRST" == "true" ]]; then
  "$ROOT_DIR/scripts/install-debug-apk.sh"
fi

mkdir -p "$OUT_DIR"

run_capture() {
  local name="$1"
  shift
  {
    echo "$ $*"
    "$@" 2>&1 || true
  } > "$OUT_DIR/$name"
}

run_capture "adb-devices.txt" "$ADB" devices -l
run_capture "device-properties.txt" "$ADB" shell getprop
run_capture "package.txt" "$ADB" shell dumpsys package "$PACKAGE"
run_capture "role-before.txt" "$ADB" shell dumpsys role
run_capture "notification-permission.txt" "$ADB" shell cmd notification get_app_importance "$PACKAGE"

"$ADB" logcat -c || true
"$ADB" shell monkey -p "$PACKAGE" 1 >/dev/null || true

cat > "$OUT_DIR/README.txt" <<EOF
CN Call Guard device evidence

Folder: $OUT_DIR

Recommended manual steps before pressing Enter in this terminal:
1. Open CN Call Guard on the phone.
2. Open 设备自检 and confirm offline DB counts/build id.
3. Grant 来电筛选授权 if needed.
4. Allow notifications if prompted.
5. Use 测试号码.
6. Make a real incoming test call from another phone.

After pressing Enter, this script captures CNCallGuard logcat, role state, and a screenshot.
EOF

echo "Collecting device evidence in:"
echo "  $OUT_DIR"
echo
echo "On the phone, complete authorization and make a real incoming test call now."
echo "Press Enter here when the manual test is done."
if ! read -r _; then
  echo "No Enter received; collecting current device state."
fi

run_capture "logcat-CNCallGuard.txt" "$ADB" logcat -d -v time -s CNCallGuard
run_capture "role-after.txt" "$ADB" shell dumpsys role
run_capture "package-after.txt" "$ADB" shell dumpsys package "$PACKAGE"
"$ADB" exec-out screencap -p > "$OUT_DIR/screen.png" || true

cat > "$OUT_DIR/summary.txt" <<EOF
Evidence collected at: $STAMP
Package: $PACKAGE

Review these files first:
- logcat-CNCallGuard.txt
- role-after.txt
- package-after.txt
- screen.png
EOF

echo "Device evidence collected:"
echo "  $OUT_DIR"
