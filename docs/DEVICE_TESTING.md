# Device Testing Checklist

Use this checklist on the Hong Kong Samsung / One UI device.
For official-emulator GSM incoming calls, see [EMULATOR_TESTING.md](EMULATOR_TESTING.md).

## Install

With USB debugging enabled:

```bash
scripts/install-debug-apk.sh
```

The script builds the debug APK, installs it with `adb install -r`, and launches CN Call Guard.

## In-App Checks

1. Open `设备自检`.
2. Confirm:
   - Package: `app.cncallguard`
   - Android: API 29 or newer
   - Call screening role: available
   - Notification permission: allowed, if Android 13+
   - Phone state permission: allowed, so the call-page overlay can confirm ringing and dismiss cleanly
   - Call page gate service: enabled, so locked and unlocked call-page overlays can appear
   - Backup overlay permission: optional; the call page now prefers the accessibility overlay
   - Offline database: normal
   - Offline database schema and build id are visible
   - Phone prefixes: `517405`
   - Area codes: `325`
   - Marked numbers: `25547`
   - Common numbers: `2067`
   - MVNO prefixes: `7141`
3. Tap `复制自检报告` and keep the copied text for troubleshooting.

## Authorization

1. Return to the home screen.
2. Tap `来电筛选授权`.
3. Select CN Call Guard as the call screening app.
4. Tap `结果通知` and allow notifications if Android asks.
5. Optional: tap `备用普通悬浮窗` and allow CN Call Guard to display over other apps.
6. Tap `电话状态权限` and allow it so the overlays can confirm ringing and dismiss on answer/end.
7. Tap `来电页限定服务` and enable `CN Call Guard 来电页限定`.
8. Return to `设备自检`.
9. Confirm the role says CN Call Guard is enabled and the call page gate service is enabled.

## Number Test Samples

Use `测试号码`:

```text
95188
4008001018
075512345678
13800138000
+8613800138000
+85212345678
0085212345678
```

Expected behavior:

- The result action should be `仅提示` for recognized offline/prefix hits.
- `075512345678` should show `固定电话或区号号码` and a Shenzhen/Guangdong label.
- Whitelist rules should show `放行`.
- `+85212345678` and `0085212345678` should both show the type as `境外号码`.
- No result should say it will hang up or reject the call.

## Local Rule Test

1. Open `名单与规则`.
2. Add a whitelist rule:
   - Number or prefix: `13800138000`
   - Note: `test whitelist`
   - Enabled: on
3. Return to `测试号码` and test `+8613800138000`.
4. Confirm the result is `放行` and the label is `白名单`.
5. Edit the whitelist rule and turn it off.
6. Test `+8613800138000` again. It should no longer be handled as a whitelist hit.
7. Add a blocklist rule:
   - Number or prefix: `123456`
   - Note: `test blocklist`
   - Enabled: on
8. Test `123456789`.
9. Confirm the result is `仅提示` and the label is `黑名单`.
10. Turn the blocklist rule off and test `123456789` again. It should return to the ordinary offline decision.

## Real Incoming Call Test

1. Keep notification permission enabled.
2. Call the Samsung device from another phone.
3. Confirm the call is not rejected.
4. Locked screen: if the number is identified, confirm the CN Call Guard pill appears between the caller identity and the answer/reject controls, not over the buttons.
5. Unlocked screen: if the number is identified, confirm CN Call Guard posts a notification and shows the accessibility overlay in the same band after Samsung Phone is foreground.
6. Answer or end the call and confirm the lock-screen pill disappears. If phone state permission is not allowed, confirm it disappears by timeout.
7. Open `最近判定` and confirm the record is present and masked.

## Collect Test Evidence

Use this when a real device is connected with USB debugging:

```bash
scripts/collect-device-test-evidence.sh --install
```

The script installs the debug APK, opens CN Call Guard, waits while you complete
authorization and make a real incoming test call, then saves device state,
`CNCallGuard` logcat, role information, package information, and a screenshot in:

```text
device-test/<timestamp>/
```

Attach that folder when troubleshooting compatibility problems.

## Useful ADB Commands

```bash
adb devices
adb logcat -s CNCallGuard
adb shell dumpsys role | grep -i call
```

Useful log lines during a real incoming call:

```text
onScreenCall invoked
Decision: number=...
Notification requested for ...
Overlay shown: ...
respondToCall completed with allow-only response
```

If the role cannot be selected, capture screenshots of:

- The role picker screen.
- CN Call Guard `设备自检`.
- Android Settings page where default call screening apps are configured.
