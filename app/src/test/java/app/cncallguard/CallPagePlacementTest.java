package app.cncallguard;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CallPagePlacementTest {
    @Test
    public void rejectsMidSlideInSamsungPopupBoundsAndAcceptsLandedPopup() {
        // Real SM-S9280 (1080x2340, density 2.8125, statusBar 97px) popup drop sequence:
        // top=-178 (off-screen) -> top=81 (still sliding) -> top=96 (landed)
        assertTrue(CallPagePlacement.isPopupSlidingIn(-178, 388, 97, 2.8125f, false));
        assertTrue(CallPagePlacement.isPopupSlidingIn(81, 648, 97, 2.8125f, false));
        assertFalse(CallPagePlacement.isPopupSlidingIn(96, 663, 97, 2.8125f, false));

        // Even after fallback timeout, negative top is still off-screen and must be rejected.
        assertTrue(CallPagePlacement.isPopupSlidingIn(-155, 411, 97, 2.8125f, true));
        assertFalse(CallPagePlacement.isPopupSlidingIn(40, 600, 97, 2.8125f, true));
    }
}
