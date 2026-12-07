package app.cncallguard;

import java.util.List;

/**
 * Pure lifecycle and window-stack guards for the call overlay so they can be
 * verified directly with JVM unit tests.
 */
final class OverlayLifecycleGuard {
    private static final String SAMSUNG_INCALL_UI = "com.samsung.android.incallui";
    private static final String SAMSUNG_DIALER = "com.samsung.android.dialer";
    private static final String SAMSUNG_TELEPHONY_UI = "com.samsung.android.app.telephonyui";
    private static final String AOSP_INCALL_UI = "com.android.incallui";
    private static final String TELECOM_UI = "com.android.server.telecom";
    private static final String ANDROID_SYSTEM = "android";
    private static final String ANDROID_SYSTEM_UI = "com.android.systemui";
    private static final String SAMSUNG_BIOMETRICS = "com.samsung.android.biometrics.app.setting";

    private OverlayLifecycleGuard() {
    }

    static boolean shouldProceedWithShow(
            int expectedToken,
            int currentToken,
            boolean activeRingingCall
    ) {
        return expectedToken == currentToken && activeRingingCall;
    }

    static boolean shouldStartAppearAnimation(
            boolean alreadyStarted,
            int expectedToken,
            int currentToken,
            boolean dismissFadePending,
            boolean sameCurrentView,
            boolean attachedToWindow
    ) {
        return !alreadyStarted
                && expectedToken == currentToken
                && !dismissFadePending
                && sameCurrentView
                && attachedToWindow;
    }

    /**
     * Determines whether a fullscreen in-call UI window is visible to the user
     * in a top-to-bottom AccessibilityWindowInfo list.
     *
     * Skips non-blocking overlay layers (other accessibility overlays, transient
     * null-package surfaces, and unfocused system scrim/keyguard windows such as
     * One UI 9 lockscreen/blur layers), while immediately returning false when
     * another app (e.g. Launcher) or a focused system panel (e.g. Notification
     * Shade) covers the screen.
     */
    static boolean isFullscreenCallPageVisible(List<WindowLayer> topToBottom, int screenHeightPx) {
        if (topToBottom == null || topToBottom.isEmpty()) {
            return false;
        }
        int largeMin = (int) (Math.max(1, screenHeightPx) * 0.5f);
        for (WindowLayer layer : topToBottom) {
            if (layer == null || layer.ownOverlay || layer.accessibilityOverlay) {
                continue;
            }
            if (layer.heightPx < largeMin) {
                continue;
            }
            if (isInCallPackage(layer.packageName)) {
                return true;
            }
            if (layer.packageName == null || layer.packageName.isEmpty()) {
                continue;
            }
            if (layer.systemWindow && !layer.focused && isSystemTransitionPackage(layer.packageName)) {
                continue;
            }
            return false;
        }
        return false;
    }

    static boolean isInCallPackage(String packageName) {
        return SAMSUNG_INCALL_UI.equals(packageName)
                || SAMSUNG_DIALER.equals(packageName)
                || SAMSUNG_TELEPHONY_UI.equals(packageName)
                || AOSP_INCALL_UI.equals(packageName)
                || TELECOM_UI.equals(packageName);
    }

    static boolean isSystemTransitionPackage(String packageName) {
        return ANDROID_SYSTEM.equals(packageName)
                || ANDROID_SYSTEM_UI.equals(packageName)
                || SAMSUNG_BIOMETRICS.equals(packageName);
    }

    static final class WindowLayer {
        final String packageName;
        final int heightPx;
        final boolean accessibilityOverlay;
        final boolean ownOverlay;
        final boolean systemWindow;
        final boolean focused;

        WindowLayer(
                String packageName,
                int heightPx,
                boolean accessibilityOverlay,
                boolean ownOverlay,
                boolean systemWindow,
                boolean focused
        ) {
            this.packageName = packageName;
            this.heightPx = heightPx;
            this.accessibilityOverlay = accessibilityOverlay;
            this.ownOverlay = ownOverlay;
            this.systemWindow = systemWindow;
            this.focused = focused;
        }
    }
}
