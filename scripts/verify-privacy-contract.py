#!/usr/bin/env python3
import re
import xml.etree.ElementTree as ET
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "app" / "src" / "main" / "AndroidManifest.xml"
BUILD_GRADLE = ROOT / "app" / "build.gradle"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"

EXPECTED_APPLICATION_ID = "app.cncallguard"
EXPECTED_MIN_SDK = 29
ALLOWED_USES_PERMISSIONS = {
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.READ_PHONE_STATE",
    # Self-managed ConnectionService for the in-app simulated incoming-call test.
    "android.permission.MANAGE_OWN_CALLS",
    # Optional battery optimization exemption so Samsung does not kill the call overlay service.
    "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
    # Optional prefix-only (<prefix7>0000) online fallback when a newly issued mobile prefix misses offline DB.
    "android.permission.INTERNET",
}
FORBIDDEN_USES_PERMISSIONS = {
    "android.permission.READ_CONTACTS",
    "android.permission.WRITE_CONTACTS",
    "android.permission.GET_ACCOUNTS",
    "android.permission.READ_CALL_LOG",
    "android.permission.WRITE_CALL_LOG",
    "android.permission.READ_PHONE_NUMBERS",
    "android.permission.CALL_PHONE",
    "android.permission.ANSWER_PHONE_CALLS",
    "android.permission.READ_SMS",
    "android.permission.RECEIVE_SMS",
    "android.permission.SEND_SMS",
    "android.permission.PACKAGE_USAGE_STATS",
    "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
}


def read_text(path):
    return path.read_text(encoding="utf-8")


def gradle_string(name, text):
    match = re.search(rf'^\s*{name}\s+"([^"]+)"', text, re.MULTILINE)
    if not match:
        raise AssertionError(f"Missing Gradle string: {name}")
    return match.group(1)


def gradle_int(name, text):
    match = re.search(rf"^\s*{name}\s+([0-9]+)", text, re.MULTILINE)
    if not match:
        raise AssertionError(f"Missing Gradle int: {name}")
    return int(match.group(1))


def main():
    gradle = read_text(BUILD_GRADLE)
    application_id = gradle_string("applicationId", gradle)
    min_sdk = gradle_int("minSdk", gradle)
    if application_id != EXPECTED_APPLICATION_ID:
        raise AssertionError(f"applicationId must be {EXPECTED_APPLICATION_ID}, got {application_id}")
    if min_sdk != EXPECTED_MIN_SDK:
        raise AssertionError(f"minSdk must be {EXPECTED_MIN_SDK}, got {min_sdk}")

    tree = ET.parse(MANIFEST)
    root = tree.getroot()
    application = root.find("application")
    if application is None:
        raise AssertionError("Manifest has no application element")

    allow_backup = application.attrib.get(ANDROID_NS + "allowBackup")
    if allow_backup != "false":
        raise AssertionError(f"android:allowBackup must be false, got {allow_backup}")

    permissions = {
        item.attrib.get(ANDROID_NS + "name", "")
        for item in root.findall("uses-permission")
    }
    unexpected = sorted(permissions - ALLOWED_USES_PERMISSIONS)
    forbidden = sorted(permissions & FORBIDDEN_USES_PERMISSIONS)
    if unexpected:
        raise AssertionError(f"Unexpected uses-permission entries: {', '.join(unexpected)}")
    if forbidden:
        raise AssertionError(f"Forbidden permissions present: {', '.join(forbidden)}")

    print("Privacy contract verified.")
    print(f"Package: {application_id}")
    print(f"minSdk: {min_sdk}")
    print("allowBackup: false")
    print("uses-permission: " + ", ".join(sorted(permissions)))


if __name__ == "__main__":
    main()
