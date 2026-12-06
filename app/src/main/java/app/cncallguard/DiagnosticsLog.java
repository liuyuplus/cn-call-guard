package app.cncallguard;

import android.util.Log;

final class DiagnosticsLog {
    static final String TAG = "CNCallGuard";

    private DiagnosticsLog() {
    }

    static void info(String message) {
        Log.i(TAG, message);
    }

    static void warn(String message) {
        Log.w(TAG, message);
    }
}
