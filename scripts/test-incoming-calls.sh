#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CASES="$ROOT_DIR/data/emulator_incoming_calls.tsv"
RING_SECS="${RING_SECS:-8}"
START="${1:-1}"
END="${SEQ_END:-}"
JAVA_HOME_DEFAULT="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"

if [[ -z "${JAVA_HOME:-}" && -d "$JAVA_HOME_DEFAULT" ]]; then
  export JAVA_HOME="$JAVA_HOME_DEFAULT"
fi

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
  echo "adb not found. Set ADB=/path/to/adb or install Android platform-tools." >&2
  exit 1
fi

if [[ ! -f "$CASES" ]]; then
  echo "Missing case file: $CASES" >&2
  exit 1
fi

if ! [[ "$START" =~ ^[0-9]+$ ]]; then
  echo "Start index must be a number, got: $START" >&2
  exit 1
fi
if [[ -n "$END" ]] && ! [[ "$END" =~ ^[0-9]+$ ]]; then
  echo "SEQ_END must be a number, got: $END" >&2
  exit 1
fi

"$ADB" start-server >/dev/null
EMU="$("$ADB" devices | awk '$1 ~ /^emulator-/ && $2 == "device" { print $1; exit }')"
if [[ -z "$EMU" ]]; then
  echo "No running Android emulator found." >&2
  echo "These GSM incoming-call commands only work on the official emulator, not a real phone." >&2
  echo "Start one with: scripts/start-android-emulator.sh" >&2
  "$ADB" devices
  exit 1
fi

TOTAL="$(awk -F '\t' 'NR > 1 { count++ } END { print count + 0 }' "$CASES")"
if [[ -z "$END" ]]; then
  END="$TOTAL"
fi
if (( START < 1 || START > TOTAL )); then
  echo "Start index $START is outside 1..$TOTAL" >&2
  exit 1
fi
if (( END < START || END > TOTAL )); then
  echo "SEQ_END $END is outside $START..$TOTAL" >&2
  exit 1
fi

echo "Emulator: $EMU"
echo "Cases $START-$END of $TOTAL, each ringing $RING_SECS seconds"
echo "Look for CN Call Guard label, not the Muse concatenated string."
echo

prepare_app() {
  "$ADB" -s "$EMU" shell pm grant app.cncallguard android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
  "$ADB" -s "$EMU" shell pm grant app.cncallguard android.permission.READ_PHONE_STATE >/dev/null 2>&1 || true
  "$ADB" -s "$EMU" shell cmd role add-role-holder android.app.role.CALL_SCREENING app.cncallguard >/dev/null 2>&1 || true
}

prepare_app

matched=0
checked=0
failed=0

while IFS=$'\t' read -r seq number province city carrier muse_expected app_label; do
  echo "[$seq/$TOTAL] incoming: $number"
  echo "  Muse expected: $muse_expected"
  echo "  App label:     $app_label"
  echo "  Carrier in DB: ${carrier#中国}  ($carrier)"

  "$ADB" -s "$EMU" logcat -c >/dev/null </dev/null || true
  "$ADB" -s "$EMU" shell settings put secure immersive_mode_confirmations confirmed >/dev/null </dev/null 2>&1 || true
  "$ADB" -s "$EMU" shell input keyevent 223 >/dev/null </dev/null || true
  sleep 1
  if ! "$ADB" -s "$EMU" emu gsm call "$number" >/dev/null </dev/null; then
    echo "  gsm call failed, retrying once"
    sleep 2
    "$ADB" -s "$EMU" emu gsm call "$number" >/dev/null </dev/null || true
  fi
  sleep "$RING_SECS"
  "$ADB" -s "$EMU" emu gsm cancel "$number" >/dev/null </dev/null || true

  decision="$("$ADB" -s "$EMU" logcat -d -s CNCallGuard </dev/null 2>/dev/null | awk '/Decision:/{line=$0} END{print line}' || true)"
  if [[ -n "$decision" ]]; then
    echo "  Log: $decision"
    if [[ "$decision" == *"label=$app_label"* ]]; then
      echo "  Result: MATCH"
      matched=$((matched + 1))
    else
      echo "  Result: CHECK MANUALLY"
      checked=$((checked + 1))
    fi
  else
    echo "  Log: no CNCallGuard Decision line. Grant 来电筛选授权 if the app did not screen the call."
    failed=$((failed + 1))
  fi
  echo
  sleep 2
done < <(awk -F '\t' -v start="$START" -v end="$END" 'NR > 1 && $1+0 >= start && $1+0 <= end { print }' "$CASES")

echo "Done. MATCH=$matched CHECK=$checked NO_LOG=$failed"
echo "Open 最近判定 in the app for the latest masked records (keeps 20)."
