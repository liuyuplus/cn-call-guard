package app.cncallguard;

import android.net.Uri;
import android.telecom.Call;
import android.telecom.CallScreeningService;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;

public class CallGuardScreeningService extends CallScreeningService {
    @Override
    public void onScreenCall(Call.Details callDetails) {
        DiagnosticsLog.info("onScreenCall invoked");
        if (callDetails == null) {
            DiagnosticsLog.warn("Call details are null; ignoring");
            return;
        }

        if (callDetails.getCallDirection() != Call.Details.DIRECTION_INCOMING) {
            respondAllow(callDetails, "non-incoming direction=" + callDetails.getCallDirection());
            return;
        }

        try {
            String rawNumber = readNumber(callDetails);
            DecisionResult result = CallDecisionEngine.evaluate(this, rawNumber);
            DiagnosticsLog.info(
                    "Decision: number=" + result.maskedNumber()
                            + ", action=" + result.action
                            + ", label=" + result.label
                            + ", source=" + result.source
            );
            AppSettings.saveLastDecision(this, result);
            AppSettings.saveActiveCallResult(this, result);

            if (result.shouldNotify()) {
                showOnSystemCallPage(result);
            } else {
                OverlayWindowController.dismiss();
                AppSettings.saveOverlayStatus(this, "无需提示：" + result.maskedNumber());
            }

            if (PrefixOnlineFallback.isEligibleForLookup(this, result)) {
                final String targetNormalized = result.normalizedNumber;
                PrefixOnlineFallback.lookupAsync(this, result.rawNumber, targetNormalized, updated -> {
                    AppSettings.saveLastDecision(this, updated);
                    DecisionResult active = AppSettings.activeCallResult(this);
                    if (active == null || !targetNormalized.equals(active.normalizedNumber)) {
                        return;
                    }
                    AppSettings.saveActiveCallResult(this, updated);
                    if (OverlayWindowController.isAccessibilityOverlayShowing()) {
                        OverlayWindowController.updateActiveOverlayContent(updated, "prefix online fallback resolved");
                    } else {
                        CallOverlayAccessibilityService.requestRefresh();
                    }
                    if (!OverlayWindowController.isDeviceLocked(this)
                            && !CallOverlayAccessibilityService.isActive()) {
                        NotificationHelper.showIncomingResult(this, updated);
                    }
                });
            }
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn(
                    "Screening failed; allowing call: "
                            + exception.getClass().getSimpleName()
                            + ": "
                            + exception.getMessage()
            );
        }

        respondAllow(callDetails, "incoming screened");
    }

    private void showOnSystemCallPage(DecisionResult result) {
        NotificationHelper.cancelIncomingCall(this);
        IncomingCallActivity.finishIfShowing();
        if (CallOverlayAccessibilityService.isActive()) {
            OverlayWindowController.dismiss();
            CallOverlayAccessibilityService.requestRefresh();
            boolean locked = OverlayWindowController.isDeviceLocked(this);
            AppSettings.saveOverlayStatus(this, locked
                    ? "等待锁屏来电悬浮窗：" + result.maskedNumber()
                    : "解锁来电：等待系统电话页无障碍悬浮窗 " + result.maskedNumber());
            DiagnosticsLog.info((locked ? "Locked" : "Unlocked")
                    + " incoming call accessibility overlay requested (skipping competing heads-up banner) for "
                    + result.maskedNumber());
            return;
        }
        OverlayWindowController.dismiss();
        NotificationHelper.showIncomingResult(this, result);
        AppSettings.saveOverlayStatus(this, "来电页限定服务未运行，已降级发送通知");
        DiagnosticsLog.warn("Accessibility service not active; posted fallback notification for " + result.maskedNumber());
    }

    private void respondAllow(Call.Details callDetails, String reason) {
        CallResponse response = new CallResponse.Builder().build();
        try {
            respondToCall(callDetails, response);
            DiagnosticsLog.info("respondToCall completed with allow-only response (" + reason + ")");
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn(
                    "respondToCall failed ("
                            + reason
                            + "): "
                            + exception.getClass().getSimpleName()
                            + ": "
                            + exception.getMessage()
            );
        }
    }

    private String readNumber(Call.Details details) {
        if (details.getHandle() != null) {
            return details.getHandle().getSchemeSpecificPart();
        }
        if (details.getGatewayInfo() != null && details.getGatewayInfo().getOriginalAddress() != null) {
            return details.getGatewayInfo().getOriginalAddress().getSchemeSpecificPart();
        }
        if (details.getIntentExtras() != null) {
            Uri uri = details.getIntentExtras().getParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS);
            if (uri == null) {
                uri = details.getIntentExtras().getParcelable(TelephonyManager.EXTRA_INCOMING_NUMBER);
            }
            if (uri != null) {
                return uri.getSchemeSpecificPart();
            }
        }
        return "";
    }
}
