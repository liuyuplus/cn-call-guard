package app.cncallguard;

import android.graphics.Rect;

/**
 * Placement of the overlay relative to the system call window.
 * FULLSCREEN keeps the legacy centered card; POPUP docks the compact chip
 * inside the call popup; MINI docks the dark bar below the mini call banner.
 * Heights between popup and fullscreen are treated as gesture-transitional
 * and yield null so the caller hides the overlay.
 */
final class CallPagePlacement {
    static final int MODE_FULLSCREEN = 0;
    static final int MODE_POPUP = 1;
    static final int MODE_MINI = 2;

    private static final float FULLSCREEN_MODE_MIN_HEIGHT = 0.90f;
    private static final float POPUP_MODE_MAX_HEIGHT = 0.88f;
    private static final int MINI_MAX_HEIGHT_DP = 120;
    private static final float POPUP_CHIP_CENTER_FRACTION = 0.45f;
    private static final int POPUP_BAR_HEIGHT_DP = 28;
    /** Popup chip sits a little above the system location line at 0.45. */
    private static final int POPUP_CHIP_DOWN_DP = 4;
    private static final int MINI_SIDE_INSET_DP = 16;
    private static final int MINI_GAP_DP = 6;
    private static final int POSITION_TOLERANCE_PX = 8;

    final int mode;
    final int x;
    final int y;
    final int width;

    private CallPagePlacement(int mode, int x, int y, int width) {
        this.mode = mode;
        this.x = x;
        this.y = y;
        this.width = width;
    }

    static CallPagePlacement fullscreen() {
        return new CallPagePlacement(MODE_FULLSCREEN, 0, 0, 0);
    }

    static CallPagePlacement fullscreenAtY(int y) {
        return new CallPagePlacement(MODE_FULLSCREEN, 0, Math.max(0, y), 0);
    }

    static CallPagePlacement from(Rect bounds, int screenWidthPx, int screenHeightPx, float density) {
        int height = bounds.height();
        float heightRatio = (float) height / (float) Math.max(1, screenHeightPx);
        if (heightRatio >= FULLSCREEN_MODE_MIN_HEIGHT) {
            return fullscreen();
        }
        if (heightRatio > POPUP_MODE_MAX_HEIGHT) {
            // 手势过渡态：既非落定弹窗也非全屏，由调用方隐藏 overlay
            return null;
        }
        if (height <= Math.round(MINI_MAX_HEIGHT_DP * density)) {
            int inset = Math.round(MINI_SIDE_INSET_DP * density);
            int gap = Math.round(MINI_GAP_DP * density);
            return new CallPagePlacement(
                    MODE_MINI,
                    bounds.left + inset,
                    bounds.bottom + gap,
                    Math.max(0, bounds.width() - inset * 2)
            );
        }
        int barHalf = Math.round(POPUP_BAR_HEIGHT_DP * density) / 2;
        int down = Math.round(POPUP_CHIP_DOWN_DP * density);
        int centerY = bounds.top + Math.round(height * POPUP_CHIP_CENTER_FRACTION);
        return new CallPagePlacement(MODE_POPUP, bounds.left, centerY - barHalf + down, bounds.width());
    }

    /** Popup only: center the 28dp chip on a measured line (Samsung's location text). */
    CallPagePlacement alignedToCenterY(int centerY, float density) {
        if (mode != MODE_POPUP) {
            return this;
        }
        int barHalf = Math.round(POPUP_BAR_HEIGHT_DP * density) / 2;
        return new CallPagePlacement(mode, x, centerY - barHalf, width);
    }

    /**
     * Samsung's unlocked call popup slides down from negative top coordinates and settles
     * right below the status bar (e.g. top = -178 -> 81 -> 96 on a 97px status bar).
     * Reject off-screen / pre-landing bounds so the overlay never steps down in bursts.
     */
    static boolean isPopupSlidingIn(Rect bounds, int statusBarHeightPx, float density, boolean allowSettledHigh) {
        if (bounds == null || bounds.isEmpty()) {
            return true;
        }
        return isPopupSlidingIn(bounds.top, bounds.bottom, statusBarHeightPx, density, allowSettledHigh);
    }

    static boolean isPopupSlidingIn(int top, int bottom, int statusBarHeightPx, float density, boolean allowSettledHigh) {
        if (bottom <= top) {
            return true;
        }
        if (top < 0) {
            return true;
        }
        if (allowSettledHigh) {
            return false;
        }
        int landingFloor = Math.max(0, statusBarHeightPx - Math.round(3f * density));
        return landingFloor > 0 && top < landingFloor;
    }

    boolean samePosition(CallPagePlacement other) {
        return other != null
                && mode == other.mode
                && Math.abs(x - other.x) <= POSITION_TOLERANCE_PX
                && Math.abs(y - other.y) <= POSITION_TOLERANCE_PX
                && Math.abs(width - other.width) <= POSITION_TOLERANCE_PX;
    }
}
