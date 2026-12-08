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
     * Requires a blocking window to cover at least 50% of both screen width and
     * height so tall narrow edge-gesture strips (Samsung Edge Panel, One Hand
     * Operation+, sidebars) never falsely occlude the fullscreen call page.
     * Also skips other accessibility overlays, transient null-package surfaces,
     * and unfocused TYPE_SYSTEM layers (such as One UI 9 scrim/keyguard/helper
     * overlays), while returning false when another app (e.g. Launcher) or a
     * focused system panel (e.g. Notification Shade) covers the screen.
     */
    static boolean isFullscreenCallPageVisible(
            List<WindowLayer> topToBottom,
            int screenWidthPx,
            int screenHeightPx
    ) {
        if (topToBottom == null || topToBottom.isEmpty()) {
            return false;
        }
        int minWidth = (int) (Math.max(1, screenWidthPx) * 0.5f);
        int minHeight = (int) (Math.max(1, screenHeightPx) * 0.5f);
        for (WindowLayer layer : topToBottom) {
            if (layer == null || layer.ownOverlay || layer.accessibilityOverlay) {
                continue;
            }
            if (layer.widthPx < minWidth || layer.heightPx < minHeight) {
                continue;
            }
            if (isInCallPackage(layer.packageName)) {
                return true;
            }
            if (layer.packageName == null || layer.packageName.isEmpty()) {
                continue;
            }
            if (layer.systemWindow && !layer.focused) {
                continue;
            }
            return false;
        }
        return false;
    }

    /**
     * Returns true when a real non-call application window (such as Launcher or
     * another app) is covering the screen above any in-call window, warranting
     * an immediate 0ms retreat instead of waiting out transient system-UI noise.
     */
    static boolean isExplicitNonCallAppCovering(
            List<WindowLayer> topToBottom,
            int screenWidthPx,
            int screenHeightPx
    ) {
        if (topToBottom == null || topToBottom.isEmpty()) {
            return false;
        }
        int minWidth = (int) (Math.max(1, screenWidthPx) * 0.5f);
        int minHeight = (int) (Math.max(1, screenHeightPx) * 0.5f);
        for (WindowLayer layer : topToBottom) {
            if (layer == null || layer.ownOverlay || layer.accessibilityOverlay) {
                continue;
            }
            if (layer.widthPx < minWidth || layer.heightPx < minHeight) {
                continue;
            }
            if (isInCallPackage(layer.packageName)) {
                return false;
            }
            if (layer.packageName == null || layer.packageName.isEmpty()) {
                continue;
            }
            if (layer.systemWindow && !layer.focused) {
                continue;
            }
            return !isSystemTransitionPackage(layer.packageName);
        }
        return false;
    }

    /**
     * Decides whether an active fullscreen overlay card should retreat now.
     * Call exit or switching to Launcher/another app retreats immediately (0ms);
     * transient SystemUI / biometrics focus flickers must persist for at least
     * transientGraceMs before retreating to prevent rapid flashing.
     */
    static boolean shouldRetreatFullscreenCard(
            boolean fullscreenVisible,
            boolean callLeaving,
            boolean explicitNonCallCovering,
            long missingSinceMillis,
            long nowMillis,
            long transientGraceMs
    ) {
        if (fullscreenVisible) {
            return false;
        }
        if (callLeaving || explicitNonCallCovering) {
            return true;
        }
        return missingSinceMillis > 0L && nowMillis - missingSinceMillis >= transientGraceMs;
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
        final int widthPx;
        final int heightPx;
        final boolean accessibilityOverlay;
        final boolean ownOverlay;
        final boolean systemWindow;
        final boolean focused;

        WindowLayer(
                String packageName,
                int widthPx,
                int heightPx,
                boolean accessibilityOverlay,
                boolean ownOverlay,
                boolean systemWindow,
                boolean focused
        ) {
            this.packageName = packageName;
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.accessibilityOverlay = accessibilityOverlay;
            this.ownOverlay = ownOverlay;
            this.systemWindow = systemWindow;
            this.focused = focused;
        }
    }
}
