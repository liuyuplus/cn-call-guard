package app.cncallguard;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.telecom.Call;
import android.telecom.InCallService;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.widget.Toast;

import java.lang.ref.WeakReference;

public class CallGuardInCallService extends InCallService {
    private static WeakReference<CallGuardInCallService> activeService = new WeakReference<>(null);
    private static Call activeCall;
    private static DecisionResult activeDecision;
    private static String activeNumber = "";
    private static SimInfo activeSimInfo = SimInfo.unknown();

    private final Call.Callback callback = new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int state) {
            handleCallState(call, state);
        }

        @Override
        public void onDetailsChanged(Call call, Call.Details details) {
            updateDecision(call);
            IncomingCallActivity.refreshIfShowing();
        }
    };

    static boolean hasIncomingCall() {
        return activeCall != null && activeCall.getState() == Call.STATE_RINGING;
    }

    static boolean hasLiveCall() {
        if (activeCall == null) {
            return false;
        }
        int state = activeCall.getState();
        return state != Call.STATE_DISCONNECTED && state != Call.STATE_DISCONNECTING;
    }

    static DecisionResult currentDecision(Context context) {
        if (activeDecision != null) {
            return activeDecision;
        }
        DecisionResult storedResult = AppSettings.activeCallResult(context);
        if (storedResult != null) {
            return storedResult;
        }
        return CallDecisionEngine.evaluate(context, activeNumber);
    }

    static String currentNumber() {
        return activeNumber == null ? "" : activeNumber;
    }

    static SimInfo currentSimInfo(Context context) {
        if (activeSimInfo != null && !activeSimInfo.isUnknown()) {
            return activeSimInfo;
        }
        return SimInfo.unknown();
    }

    static void answer(Context context) {
        Toast.makeText(context, "请使用三星系统通话按钮接听", Toast.LENGTH_SHORT).show();
        DiagnosticsLog.info("Answer action ignored; Samsung Phone owns the call UI");
    }

    static void reject(Context context) {
        Toast.makeText(context, "请使用三星系统通话按钮挂断", Toast.LENGTH_SHORT).show();
        DiagnosticsLog.info("Reject action ignored; Samsung Phone owns the call UI");
    }

    static void toggleRecording(Context context) {
        String message = hasLiveCall()
                ? "录音入口已预留：三星系统录音需要厂商接口或无障碍接入"
                : "接通后可使用通话录音入口";
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        DiagnosticsLog.info("Recording action tapped; native call recording is not available through public Telecom API");
    }

    static void openMessage(Context context) {
        String number = currentNumber();
        if (number == null || number.trim().isEmpty()) {
            DecisionResult result = AppSettings.activeCallResult(context);
            if (result != null) {
                number = result.displayNumber();
            }
        }
        if (number == null || number.trim().isEmpty()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Open message composer failed: " + exception.getMessage());
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        activeService = new WeakReference<>(this);
        DiagnosticsLog.info("InCallService created");
    }

    @Override
    public void onCallAdded(Call call) {
        super.onCallAdded(call);
        if (call == null) {
            return;
        }
        activeCall = call;
        try {
            call.registerCallback(callback);
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Register call callback failed: " + exception.getMessage());
        }
        updateDecision(call);
        DiagnosticsLog.info("InCallService call added: state=" + callStateText(call.getState()));
        if (call.getState() == Call.STATE_RINGING) {
            showIncomingUi();
        }
    }

    @Override
    public void onCallRemoved(Call call) {
        if (call != null) {
            try {
                call.unregisterCallback(callback);
            } catch (RuntimeException ignored) {
                // Telecom may already have detached the callback while the call is closing.
            }
        }
        if (call == activeCall) {
            activeCall = null;
            activeDecision = null;
            activeNumber = "";
            activeSimInfo = SimInfo.unknown();
            AppSettings.clearActiveCallResult(this);
            NotificationHelper.cancelIncomingCall(this);
            IncomingCallActivity.finishIfShowing();
            DiagnosticsLog.info("InCallService call removed");
        }
        super.onCallRemoved(call);
    }

    @Override
    public void onDestroy() {
        if (activeService.get() == this) {
            activeService = new WeakReference<>(null);
        }
        super.onDestroy();
    }

    private void handleCallState(Call call, int state) {
        DiagnosticsLog.info("InCallService state changed: " + callStateText(state));
        if (call != activeCall) {
            return;
        }
        if (state == Call.STATE_RINGING) {
            updateDecision(call);
            showIncomingUi();
        } else if (state == Call.STATE_ACTIVE) {
            NotificationHelper.cancelIncomingCall(this);
            IncomingCallActivity.refreshIfShowing();
        } else if (state == Call.STATE_DISCONNECTED
                || state == Call.STATE_DISCONNECTING) {
            NotificationHelper.cancelIncomingCall(this);
            IncomingCallActivity.finishIfShowing();
        }
    }

    private void updateDecision(Call call) {
        activeNumber = readNumber(call);
        activeDecision = CallDecisionEngine.evaluate(this, activeNumber);
        activeSimInfo = readSimInfo(call);
        AppSettings.saveLastDecision(this, activeDecision);
        AppSettings.saveActiveCallResult(this, activeDecision);
    }

    private SimInfo readSimInfo(Call call) {
        if (call == null || call.getDetails() == null) {
            return SimInfo.unknown();
        }
        PhoneAccountHandle handle = call.getDetails().getAccountHandle();
        if (handle == null) {
            return SimInfo.unknown();
        }
        String label = "";
        try {
            TelecomManager telecomManager = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
            PhoneAccount account = telecomManager == null ? null : telecomManager.getPhoneAccount(handle);
            if (account != null && account.getLabel() != null) {
                label = account.getLabel().toString();
            }
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Read phone account failed: " + exception.getMessage());
        }
        int slot = inferSimSlot(label, handle.getId());
        if (label == null || label.trim().isEmpty()) {
            label = slot == 2 ? "卡2" : slot == 1 ? "卡1" : "电话卡";
        }
        return new SimInfo(label.trim(), slot);
    }

    private int inferSimSlot(String label, String handleId) {
        String value = ((label == null ? "" : label) + " " + (handleId == null ? "" : handleId)).toLowerCase();
        if (value.contains("sim2") || value.contains("sim 2")
                || value.contains("slot2") || value.contains("slot 2")
                || value.contains("sub2") || value.contains("sub 2")
                || value.contains("卡2") || value.contains("卡 2")) {
            return 2;
        }
        if (value.contains("sim1") || value.contains("sim 1")
                || value.contains("slot1") || value.contains("slot 1")
                || value.contains("sub1") || value.contains("sub 1")
                || value.contains("卡1") || value.contains("卡 1")) {
            return 1;
        }
        return 0;
    }

    private String readNumber(Call call) {
        if (call == null || call.getDetails() == null || call.getDetails().getHandle() == null) {
            return "";
        }
        return call.getDetails().getHandle().getSchemeSpecificPart();
    }

    private void showIncomingUi() {
        NotificationHelper.cancelIncomingCall(this);
        IncomingCallActivity.finishIfShowing();
        if (activeDecision == null || !activeDecision.shouldNotify()) {
            DiagnosticsLog.info("System InCallUI mode active; custom incoming activity suppressed");
            return;
        }
        if (!OverlayWindowController.isDeviceLocked(this)) {
            OverlayWindowController.dismiss();
            NotificationHelper.showIncomingResult(this, activeDecision);
            CallOverlayAccessibilityService.requestRefresh();
            AppSettings.saveOverlayStatus(this, "解锁来电：等待系统电话页无障碍悬浮窗 " + activeDecision.maskedNumber());
            DiagnosticsLog.info("System InCallUI mode active; unlocked incoming notification posted and waiting for call page accessibility overlay");
            return;
        }
        if (CallOverlayAccessibilityService.isActive()) {
            OverlayWindowController.dismiss();
            CallOverlayAccessibilityService.requestRefresh();
            AppSettings.saveOverlayStatus(this, "等待锁屏来电悬浮窗：" + activeDecision.maskedNumber());
            DiagnosticsLog.info("System InCallUI mode active; locked accessibility overlay refresh requested");
            return;
        }
        OverlayWindowController.dismiss();
        NotificationHelper.showIncomingResult(this, activeDecision);
        AppSettings.saveOverlayStatus(this, "锁屏未显示：来电页限定服务未开启，已发送通知");
        DiagnosticsLog.warn("System InCallUI mode active; locked-screen overlay skipped without accessibility service");
    }

    private static String callStateText(int state) {
        if (state == Call.STATE_RINGING) {
            return "RINGING";
        }
        if (state == Call.STATE_ACTIVE) {
            return "ACTIVE";
        }
        if (state == Call.STATE_DISCONNECTED) {
            return "DISCONNECTED";
        }
        if (state == Call.STATE_DISCONNECTING) {
            return "DISCONNECTING";
        }
        if (state == Call.STATE_DIALING) {
            return "DIALING";
        }
        if (state == Call.STATE_HOLDING) {
            return "HOLDING";
        }
        return "STATE_" + state;
    }

    static final class SimInfo {
        final String label;
        final int slot;

        SimInfo(String label, int slot) {
            this.label = label == null ? "电话卡" : label;
            this.slot = slot;
        }

        boolean isUnknown() {
            return slot == 0 && ("电话卡".equals(label) || label.trim().isEmpty());
        }

        static SimInfo unknown() {
            return new SimInfo("电话卡", 0);
        }
    }
}
