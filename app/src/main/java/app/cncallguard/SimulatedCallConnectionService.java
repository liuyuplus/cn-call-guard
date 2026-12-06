package app.cncallguard;

import android.content.Context;
import android.net.Uri;
import android.telecom.Connection;
import android.telecom.ConnectionRequest;
import android.telecom.ConnectionService;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import java.lang.ref.WeakReference;

/**
 * Self-managed ConnectionService used only by the in-app simulated
 * incoming-call test. Telecom rings the device and surfaces the system
 * incoming-call UI, so the overlay/notification chain can be exercised
 * without a real carrier call.
 */
public class SimulatedCallConnectionService extends ConnectionService {
    private static WeakReference<Connection> activeConnection = new WeakReference<>(null);

    @Override
    public Connection onCreateIncomingConnection(
            PhoneAccountHandle connectionManagerPhoneAccount,
            ConnectionRequest request
    ) {
        SimulatedConnection connection = new SimulatedConnection();
        Uri address = request == null ? null : request.getAddress();
        if (address != null) {
            connection.setAddress(address, TelecomManager.PRESENTATION_ALLOWED);
        }
        activeConnection = new WeakReference<>(connection);
        DiagnosticsLog.info("Simulated call connection created: ringing");
        connection.setRinging();
        return connection;
    }

    static void endActiveSimulatedCall(Context context, String reason) {
        Connection connection = activeConnection.get();
        if (connection != null) {
            activeConnection = new WeakReference<>(null);
            connection.setDisconnected(new DisconnectCause(DisconnectCause.LOCAL));
            connection.destroy();
        }
        endSimulatedCall(context, reason);
    }

    @Override
    public void onCreateIncomingConnectionFailed(
            PhoneAccountHandle connectionManagerPhoneAccount,
            ConnectionRequest request
    ) {
        DiagnosticsLog.warn("Simulated call connection creation failed");
        endSimulatedCall(this, "连接创建失败");
    }

    static void onSimulatedCallAnswered(Context context) {
        SimulatedCallState.setOffhook();
        AppSettings.clearActiveCallResult(context);
        NotificationHelper.cancelIncomingCall(context);
        OverlayWindowController.dismissAfterOffhookDelay();
        CallOverlayAccessibilityService.requestRefresh();
        AppSettings.saveOverlayStatus(context, "即将移除：模拟来电已接听");
        DiagnosticsLog.info("Simulated call answered; overlay scheduled for dismissal");
    }

    static void endSimulatedCall(Context context, String reason) {
        SimulatedCallState.clear();
        AppSettings.clearActiveCallResult(context);
        NotificationHelper.cancelIncomingCall(context);
        OverlayWindowController.dismiss();
        CallOverlayAccessibilityService.requestRefresh();
        AppSettings.saveOverlayStatus(context, "已移除：模拟来电结束（" + reason + "）");
        DiagnosticsLog.info("Simulated call ended: " + reason);
    }

    private final class SimulatedConnection extends Connection {
        @Override
        public void onAnswer() {
            setActive();
            onSimulatedCallAnswered(SimulatedCallConnectionService.this);
        }

        @Override
        public void onReject() {
            setDisconnected(new DisconnectCause(DisconnectCause.REJECTED));
            destroy();
            endSimulatedCall(SimulatedCallConnectionService.this, "已拒绝");
        }

        @Override
        public void onDisconnect() {
            setDisconnected(new DisconnectCause(DisconnectCause.LOCAL));
            destroy();
            endSimulatedCall(SimulatedCallConnectionService.this, "已挂断");
        }

        @Override
        public void onAbort() {
            setDisconnected(new DisconnectCause(DisconnectCause.CANCELED));
            destroy();
            endSimulatedCall(SimulatedCallConnectionService.this, "已取消");
        }
    }
}
