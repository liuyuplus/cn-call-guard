# CN Call Guard Privacy Notes

CN Call Guard is an offline-first Android APK designed for China mainland caller region and label display on Samsung One UI devices.

## Privacy Guarantees

- **Never uploads full incoming phone numbers.** All standard lookups run locally against the bundled offline database (`cn_offline_seed.db`).
- **Optional prefix-only online fallback (off by default):** When manually enabled by the user (home switch:「新号段联网补查」) and a newly issued mainland mobile prefix is missing from the offline database, the app queries `https://cx.shouji.360.cn/phonearea.php?number=<prefix7>0000`, transmitting **only the first 7-digit carrier prefix plus `0000`** and never the last 4 subscriber digits. Resolved prefixes are cached locally on the device. Users can turn this switch off at any time to stay strictly offline.
- **No contacts, call log, or SMS access:** Does not request contacts, call log, SMS, or account permissions.
- **Notify-only policy:** Never rejects, silences, blocks, or hangs up calls automatically.
- **No ads, analytics, or telemetry SDKs.**
- **Local-only storage & backup disabled:** Rules, settings, cached prefixes, and recent masked recognition records stay in app-private storage with `android:allowBackup="false"`. Uninstalling the app removes all local data. The optional diagnostics report includes only the last 40 in-memory trace lines with long digit sequences masked, and is exported only when the user manually taps copy.

## Permissions Declared

- `POST_NOTIFICATIONS`: fallback call-identification notification when the accessibility overlay is inactive.
- `SYSTEM_ALERT_WINDOW`: fallback overlay display permission on unlocked screens.
- `READ_PHONE_STATE`: detects incoming/answered/idle call transitions so the overlay appears and dismisses accurately.
- `MANAGE_OWN_CALLS`: powers the in-app managed (`CALL_PROVIDER`) simulated incoming call test.
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`: optional user-approved battery exemption to prevent One UI from terminating the call overlay service in the background.
- `INTERNET`: used strictly for the optional 7-digit prefix-only (`<prefix7>0000`) fallback lookup described above.
- `BIND_SCREENING_SERVICE`: required by Android to receive incoming call screening callbacks.
- `BIND_ACCESSIBILITY_SERVICE`: used solely during incoming calls to detect whether Samsung's incoming call UI is foreground and keep the overlay scoped strictly to the call screen.
- `BIND_DIRECTORY_SEARCH`: local Contact Directory Provider for compatible system dialers.

## Offline Data & Licenses

The bundled offline database is generated from open-source datasets (`pangongzi/phone`, `google/libphonenumber`, and `xdtianyu/PhoneNumber`). See [NOTICE.md](NOTICE.md).
