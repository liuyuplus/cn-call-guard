#!/usr/bin/env python3
import re
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
MAIN_DIR = ROOT / "app" / "src" / "main"
DECISION_RESULT = MAIN_DIR / "java" / "app" / "cncallguard" / "DecisionResult.java"
SCREENING_SERVICE = MAIN_DIR / "java" / "app" / "cncallguard" / "CallGuardScreeningService.java"

FORBIDDEN_JAVA_TOKENS = {
    "setDisallowCall": "would block a call",
    "setRejectCall": "would reject a call",
    "setSilenceCall": "would silence a call",
    "setSkipCallLog": "would alter the user's call log",
    "setSkipNotification": "would hide system call notification behavior",
    "endCall(": "would hang up a call",
    "ITelephony": "legacy hidden telephony hang-up API",
    "Intent.ACTION_CALL": "would initiate phone calls",
}

FORBIDDEN_DECISION_ACTIONS = {
    "reject",
    "block",
    "silence",
    "hangup",
    "hang_up",
}


def read_text(path):
    return path.read_text(encoding="utf-8")


def java_files():
    return sorted((MAIN_DIR / "java").rglob("*.java"))


def line_number(text, index):
    return text.count("\n", 0, index) + 1


def verify_forbidden_tokens():
    violations = []
    for path in java_files():
        text = read_text(path)
        for token, reason in FORBIDDEN_JAVA_TOKENS.items():
            start = 0
            while True:
                index = text.find(token, start)
                if index < 0:
                    break
                violations.append((path, line_number(text, index), token, reason))
                start = index + len(token)
    if violations:
        lines = ["Forbidden call policy code found:"]
        for path, line, token, reason in violations:
            lines.append(f"- {path.relative_to(ROOT)}:{line}: {token} ({reason})")
        raise AssertionError("\n".join(lines))


def verify_decision_actions():
    text = read_text(DECISION_RESULT)
    constants = dict(re.findall(r'static final String (ACTION_[A-Z_]+) = "([^"]+)";', text))
    expected = {
        "ACTION_ALLOW": "allow",
        "ACTION_NOTIFY": "notify",
    }
    if constants != expected:
        raise AssertionError(f"Decision actions must be exactly {expected}, got {constants}")
    forbidden = sorted(set(constants.values()) & FORBIDDEN_DECISION_ACTIONS)
    if forbidden:
        raise AssertionError(f"Forbidden decision actions present: {', '.join(forbidden)}")


def verify_allow_only_call_response():
    text = read_text(SCREENING_SERVICE)
    compact = re.sub(r"\s+", "", text)
    if "newCallResponse.Builder().build()" not in compact:
        raise AssertionError("CallScreeningService must build a default allow-only CallResponse")
    if re.search(r"CallResponse\.Builder\(\)\s*\.\s*set", text):
        raise AssertionError("CallResponse.Builder mutators are not allowed in notify-only mode")
    if "respondAllow(" not in text:
        raise AssertionError("CallScreeningService should route responses through respondAllow")


def main():
    verify_forbidden_tokens()
    verify_decision_actions()
    verify_allow_only_call_response()
    print("Call policy contract verified.")
    print("Actions: allow, notify")
    print("CallResponse: default allow-only")


if __name__ == "__main__":
    main()
