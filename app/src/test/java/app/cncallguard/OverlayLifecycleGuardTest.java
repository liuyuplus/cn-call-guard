package app.cncallguard;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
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
    public void ignoresTallNarrowEdgeHandlesAndUnfocusedSystemLayersAboveFullscreenCall() {
        int screenW = 1080;
        int screenH = 2340;
        // One Hand Operation+ / Samsung Edge Panel tall narrow gesture strip (width 47px, height 1600px)
        OverlayLifecycleGuard.WindowLayer tallEdgeHandle = new OverlayLifecycleGuard.WindowLayer(
                "com.samsung.android.sidegesturepad", 47, 1600, false, false, true, false);
        OverlayLifecycleGuard.WindowLayer unfocusedSamsungSystem = new OverlayLifecycleGuard.WindowLayer(
                "com.samsung.android.app.cocktailbarservice", screenW, screenH, false, false, true, false);
        OverlayLifecycleGuard.WindowLayer systemScrim = new OverlayLifecycleGuard.WindowLayer(
                "com.android.systemui", screenW, screenH, false, false, true, false);
        OverlayLifecycleGuard.WindowLayer thirdPartyA11y = new OverlayLifecycleGuard.WindowLayer(
                "com.example.filter", screenW, screenH, true, false, false, false);
        OverlayLifecycleGuard.WindowLayer nullPkgSurface = new OverlayLifecycleGuard.WindowLayer(
                null, screenW, screenH, false, false, true, false);
        OverlayLifecycleGuard.WindowLayer inCall = new OverlayLifecycleGuard.WindowLayer(
                "com.samsung.android.incallui", screenW, screenH, false, false, false, true);

        assertTrue(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Arrays.asList(tallEdgeHandle, thirdPartyA11y, unfocusedSamsungSystem, systemScrim, nullPkgSurface, inCall),
                screenW,
                screenH
        ));
        assertFalse(OverlayLifecycleGuard.isExplicitNonCallAppCovering(
                Arrays.asList(tallEdgeHandle, thirdPartyA11y, unfocusedSamsungSystem, systemScrim, nullPkgSurface, inCall),
                screenW,
                screenH
        ));
    }

    @Test
    public void distinguishesLauncherCoverFromTransientSystemFocus() {
        int screenW = 1080;
        int screenH = 2340;
        OverlayLifecycleGuard.WindowLayer launcher = new OverlayLifecycleGuard.WindowLayer(
                "com.sec.android.app.launcher", screenW, screenH, false, false, false, true);
        OverlayLifecycleGuard.WindowLayer focusedShade = new OverlayLifecycleGuard.WindowLayer(
                "com.android.systemui", screenW, screenH, false, false, true, true);
        OverlayLifecycleGuard.WindowLayer inCall = new OverlayLifecycleGuard.WindowLayer(
                "com.samsung.android.incallui", screenW, screenH, false, false, false, false);

        assertFalse(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Arrays.asList(launcher, inCall), screenW, screenH));
        assertTrue(OverlayLifecycleGuard.isExplicitNonCallAppCovering(
                Arrays.asList(launcher, inCall), screenW, screenH));

        // Focused SystemUI (biometrics / notification shade) is not visible as fullscreen call,
        // but is NOT classified as an explicit user app so transient flickers get debounced.
        assertFalse(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Arrays.asList(focusedShade, inCall), screenW, screenH));
        assertFalse(OverlayLifecycleGuard.isExplicitNonCallAppCovering(
                Arrays.asList(focusedShade, inCall), screenW, screenH));

        assertFalse(OverlayLifecycleGuard.isFullscreenCallPageVisible(
                Collections.singletonList(new OverlayLifecycleGuard.WindowLayer(
                        "com.android.systemui", screenW, screenH, false, false, true, false)),
                screenW,
                screenH
        ));
    }

    @Test
    public void retreatsImmediatelyOnCallExitOrLauncherAndDebouncesTransientSystemNoise() {
        long graceMs = 280L;
        assertFalse(OverlayLifecycleGuard.shouldRetreatFullscreenCard(true, false, false, 1000L, 2000L, graceMs));
        assertTrue(OverlayLifecycleGuard.shouldRetreatFullscreenCard(false, true, false, 0L, 1000L, graceMs));
        assertTrue(OverlayLifecycleGuard.shouldRetreatFullscreenCard(false, false, true, 0L, 1000L, graceMs));

        // Transient SystemUI / biometrics gap: hold until continuous absence >= graceMs.
        assertFalse(OverlayLifecycleGuard.shouldRetreatFullscreenCard(false, false, false, 0L, 1000L, graceMs));
        assertFalse(OverlayLifecycleGuard.shouldRetreatFullscreenCard(false, false, false, 1000L, 1200L, graceMs));
        assertTrue(OverlayLifecycleGuard.shouldRetreatFullscreenCard(false, false, false, 1000L, 1280L, graceMs));
    }

    @Test
    public void sanitizesLongPhoneNumbersInDiagnosticsTraceWhilePreservingBounds() {
        assertEquals(
                "DirectoryProvider query: content://app.cncallguard.directory/phone_lookup/138****8000, match=2",
                DiagnosticsLog.sanitizeForReport(
                        "DirectoryProvider query: content://app.cncallguard.directory/phone_lookup/13800138000, match=2")
        );
        assertEquals(
                "Placement mode=0 bounds=Rect(0, 0 - 1080, 2340) screen=1080x2340",
                DiagnosticsLog.sanitizeForReport(
                        "Placement mode=0 bounds=Rect(0, 0 - 1080, 2340) screen=1080x2340")
        );
    }
}
