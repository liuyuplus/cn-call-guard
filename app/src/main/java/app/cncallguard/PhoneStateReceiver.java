package app.cncallguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

public class PhoneStateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }

        String action = intent.getAction();
        if (Intent.ACTION_USER_PRESENT.equals(action)) {
            DecisionResult result = AppSettings.activeCallResult(context);
            if (result == null) {
                return;
            }
            if (result.shouldNotify() && !CallOverlayAccessibilityService.isActive()) {
                NotificationHelper.showIncomingResult(context, result);
            }
            CallOverlayAccessibilityService.requestRefresh();
            AppSettings.saveOverlayStatus(context, "已解锁：等待系统电话页无障碍悬浮窗");
            DiagnosticsLog.info("Device unlocked during ringing; waiting for call page before showing accessibility overlay");
            return;
        }

        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(action)) {
            return;
        }

        String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            DecisionResult result = AppSettings.activeCallResult(context);
            if (result == null) {
                result = fallbackDecisionFromPhoneState(context, intent);
            }
            boolean locked = OverlayWindowController.isDeviceLocked(context);
            DiagnosticsLog.info("Phone state RINGING received; locked="
                    + locked
                    + ", activeResult="
                    + (result == null ? "none" : result.maskedNumber() + "/" + result.action));
            if (result != null && result.shouldNotify()) {
                if (CallOverlayAccessibilityService.isActive()) {
                    CallOverlayAccessibilityService.requestRefresh();
                } else if (!locked) {
                    NotificationHelper.showIncomingResult(context, result);
                }
            } else if (result == null && CallOverlayAccessibilityService.isActive()) {
                // Saved contacts skip CallScreeningService on Android 10+; silently probe Samsung's
                // incoming call UI via accessibility to resolve attribution without extra permissions.
                CallOverlayAccessibilityService.requestCallPageProbe();
            }
        } else if (TelephonyManager.EXTRA_STATE_IDLE.equals(state)) {
            AppSettings.clearActiveCallResult(context);
            CallOverlayAccessibilityService.cancelCallPageProbe();
            NotificationHelper.cancelIncomingCall(context);
            IncomingCallActivity.finishIfShowing();
            OverlayWindowController.dismiss();
            CallOverlayAccessibilityService.requestRefresh();
            AppSettings.saveOverlayStatus(context, "已移除：通话空闲");
            DiagnosticsLog.info("Overlay dismissed because phone state is IDLE");
        } else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
            AppSettings.clearActiveCallResult(context);
            CallOverlayAccessibilityService.cancelCallPageProbe();
            NotificationHelper.cancelIncomingCall(context);
            if (CallGuardInCallService.hasLiveCall()) {
                IncomingCallActivity.refreshIfShowing();
            } else {
                IncomingCallActivity.finishIfShowing();
            }
            OverlayWindowController.dismissRetreat();
            CallOverlayAccessibilityService.requestRefresh();
            AppSettings.saveOverlayStatus(context, "已移除：已接听");
            DiagnosticsLog.info("Overlay dismissed with retreat because phone state is OFFHOOK");
        }
    }

    private DecisionResult fallbackDecisionFromPhoneState(Context context, Intent intent) {
        String rawNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
        if (rawNumber == null || rawNumber.trim().isEmpty()) {
            // Android 10+ skips CallScreeningService for saved contacts and withholds
            // EXTRA_INCOMING_NUMBER without READ_CALL_LOG. Do not fabricate an "unknown number"
            // alert or pollute the recent log; real hidden callers still arrive via CallScreeningService.
            DiagnosticsLog.info("Phone state RINGING without screening result or number; skipping bogus unknown fallback");
            return null;
        }
        DecisionResult result = CallDecisionEngine.evaluate(context, rawNumber);
        AppSettings.saveLastDecision(context, result);
        AppSettings.saveActiveCallResult(context, result);
        DiagnosticsLog.warn("Phone state fallback decision used: number="
                + result.maskedNumber()
                + ", action="
                + result.action
                + ", label="
                + result.label
                + ", source="
                + result.source);
        return result;
    }
}
