# Emulator Incoming-Call Testing

Use this when you need GSM incoming calls, not a real Samsung phone.
`adb emu gsm call` only works on the official Android Emulator.

This Mac did not have Android Studio or an AVD. The project SDK can install
the emulator and one ARM64 system image without installing the full IDE.

## One-time setup

```bash
scripts/setup-android-emulator.sh
```

This installs into the SDK configured in `local.properties`, for example:

```text
/path/to/android-sdk
```

It creates AVD `cncallguard-api34` from:

```text
system-images;android-34;google_apis;arm64-v8a
```

## Run a test

```bash
scripts/start-android-emulator.sh
scripts/install-debug-apk.sh
python3 scripts/verify-incoming-call-cases.py
SEQ_END=5 scripts/test-incoming-calls.sh
```

`start-android-emulator.sh` and `install-debug-apk.sh` only boot the AVD and
install the APK. They do not place an incoming call.

On an unlocked home screen, Google Dialer does not open a full incoming-call
page. You only get a tiny badge on Phone / CN Call Guard. Pull down the shade,
or use `call-once.sh`, which turns the screen off first so the Dialer page
appears with the location name.

Single number:

```bash
scripts/call-once.sh 13693282824
```

Batch:

```bash
python3 scripts/verify-incoming-call-cases.py
SEQ_END=5 scripts/test-incoming-calls.sh
scripts/test-incoming-calls.sh 10
```

## What to compare

The Muse table expected strings like `北京北京 中国移动`. CN Call Guard does not
render that concatenated format.

On this app, check the overlay/notification/log label:

- Municipality: `北京市`
- Other provinces: `广东省广州市`
- Carrier is stored in the offline DB, but the current UI label is location only

The 45 Muse numbers are in `data/emulator_incoming_calls.tsv`. They all match
the bundled `phone.dat` prefix database.

Before the first GSM call:

1. Open CN Call Guard.
2. Tap `来电筛选授权` and select CN Call Guard.
3. Allow notifications if Android 13+ asks.

The emulator is AOSP/Google APIs, not One UI. Samsung call-page overlay placement
still needs a real Hong Kong Samsung device. Use the emulator for number
coverage, screening logs, notifications, and `最近判定`.

## Useful logs

```bash
adb -s emulator-5554 logcat -s CNCallGuard
```
