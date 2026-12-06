package app.cncallguard;

import android.telephony.TelephonyManager;

/**
 * Forced call state while a simulated incoming call (self-managed
 * ConnectionService) is active. VoIP-style calls do not change the real
 * TelephonyManager call state, so the overlay refresh loop reads this
 * instead. Always null during real carrier calls.
 */
final class SimulatedCallState {
    private static volatile Integer forcedState = null;

    private SimulatedCallState() {}

    static void setRinging() {
        forcedState = TelephonyManager.CALL_STATE_RINGING;
    }

    static void setOffhook() {
        forcedState = TelephonyManager.CALL_STATE_OFFHOOK;
    }

    static void clear() {
        forcedState = null;
    }

    static Integer current() {
        return forcedState;
    }
}
