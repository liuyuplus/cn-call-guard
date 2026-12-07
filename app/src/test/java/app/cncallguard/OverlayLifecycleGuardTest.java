package app.cncallguard;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayLifecycleGuardTest {
    @Test
    public void rejectsAppearAnimationOnceDismissFadeStartsOrTokenChanges() {
        assertTrue(OverlayLifecycleGuard.shouldStartAppearAnimation(
                false, 5, 5, false, true, true));

        // Issue #1 deadlock regression: delayed appear launch firing after dismiss starts
        // must not run and cancel the dismiss animation/removeCurrentView().
        assertFalse(OverlayLifecycleGuard.shouldStartAppearAnimation(
                false, 5, 5, true, true, true));
        assertFalse(OverlayLifecycleGuard.shouldStartAppearAnimation(
                false, 5, 6, false, true, true));
        assertFalse(OverlayLifecycleGuard.shouldStartAppearAnimation(
                true, 5, 5, false, true, true));
        assertFalse(OverlayLifecycleGuard.shouldStartAppearAnimation(
                false, 5, 5, false, false, true));
        assertFalse(OverlayLifecycleGuard.shouldStartAppearAnimation(
                false, 5, 5, false, true, false));
    }

    @Test
    public void rejectsStaleShowWhenCallEndedOrTokenAdvanced() {
        assertTrue(OverlayLifecycleGuard.shouldProceedWithShow(3, 3, true));
        assertFalse(OverlayLifecycleGuard.shouldProceedWithShow(3, 3, false));
        assertFalse(OverlayLifecycleGuard.shouldProceedWithShow(3, 4, true));
    }

    @Test
    public void detectsFullscreenCallUnderUnfocusedOneUiSystemLayerOrOtherA11yOverlay() {
        int screenH = 2340;
        // Unfocused One UI 9 SystemUI scrim / keyguard layer above InCallUI.
        OverlayLifecycleGuard.WindowLayer systemScrim = new OverlayLifecycleGuard.WindowLayer(
                "com.android.systemui", screenH, false, false, true, false);
        OverlayLifecycleGuard.WindowLayer thirdPartyA11y = new OverlayLifecycleGuard.WindowLayer(
                "com.example.filter", screenH, true, false, false, false);
        OverlayLifecycleGuard.WindowLayer nullPkgSurface = new OverlayLifecycleGuard.WindowLayer(
                null, screenH, false, false, true, false);
        OverlayLifecycleGuard.WindowLayer inCall = new OverlayLifecycleGuard.WindowLayer(
                "com.samsung.android.incallui", screenH, false, false, false, true);

        assertTrue(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Arrays.asList(thirdPartyA11y, systemScrim, nullPkgSurface, inCall), screenH));
    }

    @Test
    public void hidesFullscreenCallWhenLauncherOrFocusedNotificationShadeCoversIt() {
        int screenH = 2340;
        OverlayLifecycleGuard.WindowLayer launcher = new OverlayLifecycleGuard.WindowLayer(
                "com.sec.android.app.launcher", screenH, false, false, false, true);
        OverlayLifecycleGuard.WindowLayer focusedShade = new OverlayLifecycleGuard.WindowLayer(
                "com.android.systemui", screenH, false, false, true, true);
        OverlayLifecycleGuard.WindowLayer inCall = new OverlayLifecycleGuard.WindowLayer(
                "com.samsung.android.incallui", screenH, false, false, false, false);

        assertFalse(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Arrays.asList(launcher, inCall), screenH));
        assertFalse(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Arrays.asList(focusedShade, inCall), screenH));
        assertFalse(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Collections.singletonList(new OverlayLifecycleGuard.WindowLayer(
                        "com.android.systemui", screenH, false, false, true, false)),
                screenH));
    }
}
