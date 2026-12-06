package app.cncallguard;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import java.util.Collections;

/**
 * Drives the in-app simulated incoming-call test. Runs the same decision
 * pipeline as CallGuardScreeningService, then places a managed
 * (CALL_PROVIDER) ConnectionService call so the real Samsung InCallUI
 * incoming-call page rings, exactly like a carrier call.
 */
final class SimulatedCallController {
    private static final String PHONE_ACCOUNT_ID = "cncallguard_simulated_call_managed";
    private static final String LEGACY_PHONE_ACCOUNT_ID = "cncallguard_simulated_call";
    private static final long LOCK_SCREEN_SETTLE_MS = 1_800L;
    private static final long MANUAL_LOCK_FALLBACK_MS = 5_000L;
    private static final long WATCHDOG_MS = 90_000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Callback {
        void onStatus(String status);
    }

    private SimulatedCallController() {}

    static void ensurePhoneAccountRegistered(Context context) {
        TelecomManager telecom = context.getSystemService(TelecomManager.class);
        if (telecom == null) {
            return;
        }
        try {
            // Telecom forbids changing a registered account's kind in place, so the
            // managed account uses a new id; drop the legacy self-managed one.
            telecom.unregisterPhoneAccount(phoneAccountHandle(context, LEGACY_PHONE_ACCOUNT_ID));
            // Re-registering the same handle is a no-op update and keeps the
            // user's enabled state, so no getPhoneAccount() check is needed.
            // CALL_PROVIDER (managed) makes Telecom drive the call through the
            // real Samsung InCallUI; SELF_MANAGED gets no system UI on Samsung.
            PhoneAccount account = PhoneAccount
                    .builder(phoneAccountHandle(context, PHONE_ACCOUNT_ID), "CN Call Guard 模拟来电")
                    .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                    .setSupportedUriSchemes(Collections.singletonList(PhoneAccount.SCHEME_TEL))
                    .build();
            telecom.registerPhoneAccount(account);
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("registerPhoneAccount failed: " + exception.getMessage());
        }
    }

    /**
     * Whether "CN Call Guard 模拟来电" is switched on under 有效的通话账号.
     * Returns null when the system will not say (do not block the call on an unknown).
     * getPhoneAccount() needs READ_PHONE_NUMBERS on Samsung; the call-capable list only needs
     * READ_PHONE_STATE and contains enabled accounts only.
     */
    static Boolean isPhoneAccountEnabled(Context context) {
        TelecomManager telecom = context.getSystemService(TelecomManager.class);
        if (telecom == null) {
            return null;
        }
        try {
            return telecom.getCallCapablePhoneAccounts().contains(phoneAccountHandle(context, PHONE_ACCOUNT_ID));
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Phone account state unavailable: " + exception.getMessage());
            return null;
        }
    }

    static Intent phoneAccountSettingsIntent() {
        return new Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS);
    }

    static void simulate(Context context, String rawNumber, boolean lockFirst, Callback callback) {
        Context appContext = context.getApplicationContext();
        String number = rawNumber == null ? "" : rawNumber.trim();
        if (number.isEmpty()) {
            callback.onStatus("请先输入要模拟的号码");
            return;
        }
        if (SimulatedCallState.current() != null) {
            // Stale or invisible simulated call: end it (removes Telecom's call
            // and notification too) and continue with the new one.
            DiagnosticsLog.info("Replacing unfinished simulated call");
            SimulatedCallConnectionService.endActiveSimulatedCall(appContext, "被新模拟来电替换");
            MAIN.removeCallbacksAndMessages(null);
            callback.onStatus("已结束上一通模拟来电，正在重新拨出…");
            MAIN.postDelayed(() -> startSimulatedCall(appContext, number, lockFirst, callback), 600L);
            return;
        }

        startSimulatedCall(appContext, number, lockFirst, callback);
    }

    private static void startSimulatedCall(
            Context appContext,
            String number,
            boolean lockFirst,
            Callback callback
    ) {
        ensurePhoneAccountRegistered(appContext);

        DecisionResult result = CallDecisionEngine.evaluate(appContext, number);
        DiagnosticsLog.info("Simulated incoming call: number=" + result.maskedNumber()
                + ", lockFirst=" + lockFirst
                + ", action=" + result.action
                + ", label=" + result.label);
        AppSettings.saveLastDecision(appContext, result);
        AppSettings.saveActiveCallResult(appContext, result);

        if (lockFirst) {
            boolean locked = CallOverlayAccessibilityService.lockScreen();
            DiagnosticsLog.info("Simulated call lock screen requested, result=" + locked);
            if (locked) {
                callback.onStatus("已锁屏，即将模拟来电…");
                MAIN.postDelayed(
                        () -> dispatchSimulatedCall(appContext, number, result, callback),
                        LOCK_SCREEN_SETTLE_MS
                );
            } else {
                callback.onStatus("自动锁屏失败，请立即手动锁屏，即将模拟来电…");
                MAIN.postDelayed(
                        () -> dispatchSimulatedCall(appContext, number, result, callback),
                        MANUAL_LOCK_FALLBACK_MS
                );
            }
            return;
        }

        dispatchSimulatedCall(appContext, number, result, callback);
    }

    private static void dispatchSimulatedCall(
            Context context,
            String number,
            DecisionResult result,
            Callback callback
    ) {
        // Mirror CallGuardScreeningService.showOnSystemCallPage.
        NotificationHelper.cancelIncomingCall(context);
        IncomingCallActivity.finishIfShowing();
        if (!OverlayWindowController.isDeviceLocked(context)) {
            OverlayWindowController.dismiss();
            if (result.shouldNotify()) {
                NotificationHelper.showIncomingResult(context, result);
                CallOverlayAccessibilityService.requestRefresh();
                AppSettings.saveOverlayStatus(context, "模拟解锁来电：等待系统电话页无障碍悬浮窗 " + result.maskedNumber());
            } else {
                AppSettings.saveOverlayStatus(context, "模拟解锁来电：无需提示 " + result.maskedNumber());
            }
        } else if (CallOverlayAccessibilityService.isActive()) {
            OverlayWindowController.dismiss();
            CallOverlayAccessibilityService.requestRefresh();
            AppSettings.saveOverlayStatus(context, "模拟锁屏来电：等待锁屏悬浮窗 " + result.maskedNumber());
        } else {
            OverlayWindowController.dismiss();
            NotificationHelper.showIncomingResult(context, result);
            AppSettings.saveOverlayStatus(context, "模拟锁屏来电：无障碍服务未开启，已发送通知");
        }

        placeTelecomCall(context, number, result.maskedNumber(), callback);
    }

    private static void placeTelecomCall(Context context, String number, String maskedNumber, Callback callback) {
        TelecomManager telecom = context.getSystemService(TelecomManager.class);
        if (telecom == null) {
            callback.onStatus("无法获取 Telecom 服务");
            return;
        }
        SimulatedCallState.setRinging();
        try {
            Bundle extras = new Bundle();
            extras.putParcelable(
                    TelecomManager.EXTRA_INCOMING_CALL_ADDRESS,
                    Uri.fromParts("tel", number, null)
            );
            telecom.addNewIncomingCall(phoneAccountHandle(context, PHONE_ACCOUNT_ID), extras);
            callback.onStatus("模拟来电已拨出：" + maskedNumber);
            DiagnosticsLog.info("Simulated incoming call placed via Telecom: " + maskedNumber);
            MAIN.postDelayed(() -> watchdog(context), WATCHDOG_MS);
        } catch (SecurityException exception) {
            SimulatedCallState.clear();
            AppSettings.clearActiveCallResult(context);
            DiagnosticsLog.warn("Simulated incoming call rejected by Telecom: " + exception.getMessage());
            callback.onStatus("模拟通话账户未开通：请点「开通模拟通话账户」，在「有效的通话账号」中打开「CN Call Guard 模拟来电」");
        } catch (RuntimeException exception) {
            SimulatedCallState.clear();
            AppSettings.clearActiveCallResult(context);
            DiagnosticsLog.warn("Simulated incoming call failed: " + exception.getMessage());
            callback.onStatus("模拟来电失败：" + exception.getMessage());
        }
    }

    private static void watchdog(Context context) {
        if (SimulatedCallState.current() != null) {
            DiagnosticsLog.warn("Simulated call watchdog fired; cleaning up");
            SimulatedCallConnectionService.endActiveSimulatedCall(context, "超时未接听");
        }
    }

    private static PhoneAccountHandle phoneAccountHandle(Context context, String accountId) {
        return new PhoneAccountHandle(
                new ComponentName(context, SimulatedCallConnectionService.class),
                accountId
        );
    }
}
