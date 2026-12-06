package app.cncallguard;

import android.app.Application;

public final class CallGuardApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        OverlayWindowController.installActivityWatch(this);
    }
}
