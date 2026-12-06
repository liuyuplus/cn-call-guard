# CN Call Guard

CN Call Guard is an offline-first Android call identification and spam prompt app for mainland China number scenarios on overseas Android phones, especially Hong Kong Samsung / One UI devices.

The first milestone intentionally keeps the behavior conservative:

- Android package: `app.cncallguard`
- Minimum Android version: Android 10 / API 29
- Distribution: APK only, planned for GitHub Releases
- Default behavior: notify only, never auto-hang-up
- Lookup mode: offline-first database + optional 7-digit prefix-only (`<prefix7>0000`) fallback for newly issued prefixes
- Android backup: disabled for app data
- Not included: contacts permission, call log permission, full-number upload

## Current Prototype

Implemented:

- Basic Android project structure.
- `CallScreeningService` registration.
- Contact Directory Provider registration for dialer/contact lookup when supported by the device.
- `ROLE_CALL_SCREENING` authorization entry.
- Notification permission entry.
- Lock-screen incoming-call overlay pill through the accessibility call-page service.
- Unlocked incoming-call result notification plus the accessibility call-page overlay after Samsung Phone is foreground.
- Phone state permission entry so the lock-screen overlay can confirm ringing and disappear after answering or call end.
- One UI-inspired settings-style home screen.
- Number normalization for `+86`, `0086`, plain mainland numbers, 400/800 and 95 prefixes.
- Conservative offline decision engine.
- Bundled unified offline seed database: `cn_offline_seed.db`.
- Reproducible build script for converting PhoneNumber seed files into the app database.
- Automated policy check that allows only `allow` and `notify` decisions.
- Offline lookup and notification for marked spam labels, common service numbers, MVNO prefixes, and mainland mobile location prefixes.
- Offline lookup for mainland fixed-line area codes derived from the PhoneNumber seed data.
- Offline database self-check with actual bundled record counts.
- Device self-check screen for call screening role, notification permission, package/version, and offline database status.
- Copyable device diagnostics report for troubleshooting real phone tests.
- `CNCallGuard` logcat diagnostics for real incoming call testing.
- Editable local allowlist and blocklist with per-rule notes and enable toggles.
- Recent decision log with local-only masked records.
- Manual number test dialog.
- Debug APK build.

## Build

Configure your Android SDK path in `local.properties` (ignored by git):

```properties
sdk.dir=/path/to/android-sdk
```

Use JDK 17 when building:

```bash
./gradlew :app:assembleDebug
```

Debug APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To build, install, and launch on a connected Android phone:

```bash
scripts/install-debug-apk.sh
```

See [docs/DEVICE_TESTING.md](docs/DEVICE_TESTING.md).

To collect real-device troubleshooting evidence:

```bash
scripts/collect-device-test-evidence.sh --install
```

To simulate incoming calls on the official Android Emulator:

```bash
scripts/setup-android-emulator.sh
scripts/start-android-emulator.sh
SEQ_END=5 scripts/test-incoming-calls.sh
```

See [docs/EMULATOR_TESTING.md](docs/EMULATOR_TESTING.md). The 45 Muse location
numbers are in `data/emulator_incoming_calls.tsv`.

## Offline Database

The APK reads one runtime database:

```text
app/src/main/res/raw/cn_offline_seed.db
app/src/main/res/raw/cn_offline_seed_build_id.txt
```

It is generated from the PhoneNumber seed files stored outside the APK resource folder:

```text
data/phone_number_seed/
```

Regenerate it after updating the seed files:

```bash
python3 scripts/build-offline-seed-db.py
python3 scripts/verify-offline-seed-db.py
```

The generated build id is stored both in the SQLite `metadata` table and in
`cn_offline_seed_build_id.txt`. On app startup and lookup, CN Call Guard replaces
the copied on-device database when the bundled APK build id changes.

## Release APK

For a GitHub Release build, create a local release keystore first:

```bash
scripts/create-release-keystore.sh
```

Then build a signed release APK:

```bash
scripts/build-release-apk.sh
```

The script intentionally fails when `keystore.properties` is missing, so an unsigned APK is not uploaded by accident. See [docs/GITHUB_RELEASE.md](docs/GITHUB_RELEASE.md).

GitHub Actions can also build APK artifacts after the project is pushed to GitHub:

- Debug APK: built on pushes and pull requests.
- Signed release APK: built on tags or manual runs after signing secrets are configured.

See [docs/GITHUB_ACTIONS_SIGNING.md](docs/GITHUB_ACTIONS_SIGNING.md).

To prepare a local GitHub Release folder:

```bash
scripts/package-github-release.sh debug
```

## Next Milestone

1. Install the debug APK on the Hong Kong Samsung device.
2. Confirm the app can be selected as the system call screening app.
3. Confirm a real incoming call triggers `CallGuardScreeningService`.
4. Add GitHub Release database update flow with SHA-256 verification.
5. Add optional export/import for local user rules.
6. Add a safer versioned schema migration path for future offline database changes.

## Data Notice

The first prototype bundles a generated offline database derived from [`xdtianyu/PhoneNumber`](https://github.com/xdtianyu/PhoneNumber), licensed under Apache License 2.0. See [NOTICE.md](NOTICE.md).

Privacy notes are in [PRIVACY.md](PRIVACY.md).
