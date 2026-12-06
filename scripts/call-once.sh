#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CASES="$ROOT_DIR/data/emulator_incoming_calls.tsv"
NUMBER="${1:-13693282824}"
RING_SECS="${RING_SECS:-12}"

resolve_adb() {
  if [[ -n "${ADB:-}" ]]; then
    printf '%s\n' "$ADB"
    return
  fi
  if [[ -f "$ROOT_DIR/local.properties" ]]; then
    local sdk_dir
    sdk_dir="$(sed -n 's/^sdk.dir=//p' "$ROOT_DIR/local.properties" | head -1)"
    if [[ -n "$sdk_dir" && -x "$sdk_dir/platform-tools/adb" ]]; then
      printf '%s\n' "$sdk_dir/platform-tools/adb"
      return
    fi
  fi
  command -v adb
}

ADB="$(resolve_adb || true)"
if [[ -z "$ADB" ]]; then
  echo "adb not found." >&2
  exit 1
fi

"$ADB" start-server >/dev/null
EMU="$("$ADB" devices | awk '$1 ~ /^emulator-/ && $2 == "device" { print $1; exit }')"
if [[ -z "$EMU" ]]; then
  echo "No running emulator. Start one with: scripts/start-android-emulator.sh" >&2
  "$ADB" devices
  exit 1
fi

APP_LABEL="?"
MUSE_EXPECTED="?"
if [[ -f "$CASES" ]]; then
  while IFS=$'\t' read -r seq number province city carrier muse_expected app_label; do
    if [[ "$number" == "$NUMBER" ]]; then
      APP_LABEL="$app_label"
      MUSE_EXPECTED="$muse_expected"
      break
    fi
  done < <(awk -F '\t' 'NR > 1 { print }' "$CASES")
fi

echo "Emulator: $EMU"
echo "Incoming: $NUMBER"
echo "App label: $APP_LABEL"
echo "Muse expected: $MUSE_EXPECTED"
echo
echo "scripts/start-android-emulator.sh and scripts/install-debug-apk.sh do not place a call."
echo "Watch the emulator window. Unlocked home only shows a tiny badge; this script turns the screen off so Google Dialer opens a full incoming-call page."

"$ADB" -s "$EMU" shell pm grant app.cncallguard android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
"$ADB" -s "$EMU" shell pm grant app.cncallguard android.permission.READ_PHONE_STATE >/dev/null 2>&1 || true
"$ADB" -s "$EMU" shell cmd role add-role-holder android.app.role.CALL_SCREENING app.cncallguard >/dev/null 2>&1 || true
"$ADB" -s "$EMU" shell settings put secure immersive_mode_confirmations confirmed >/dev/null 2>&1 || true
"$ADB" -s "$EMU" emu gsm cancel "$NUMBER" >/dev/null || true
sleep 1
"$ADB" -s "$EMU" logcat -c >/dev/null || true
"$ADB" -s "$EMU" shell input keyevent 223 >/dev/null || true
sleep 1
"$ADB" -s "$EMU" emu gsm call "$NUMBER" >/dev/null

echo "Ringing for $RING_SECS seconds..."
sleep "$RING_SECS"

decision="$("$ADB" -s "$EMU" logcat -d -s CNCallGuard:I 2>/dev/null | awk '/Decision:/{line=$0} END{print line}')"
if [[ -n "$decision" ]]; then
  echo "Log: $decision"
else
  echo "No CNCallGuard Decision line. Open the app and tap 来电筛选授权."
fi

"$ADB" -s "$EMU" emu gsm cancel "$NUMBER" >/dev/null || true
echo "Done."
