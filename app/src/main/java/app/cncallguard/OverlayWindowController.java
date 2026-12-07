package app.cncallguard;

import android.accessibilityservice.AccessibilityService;
import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

final class OverlayWindowController {
    private static final long DEFAULT_DISMISS_MS = 60_000L;
    private static final long OFFHOOK_DISMISS_MS = 1_500L;
    private static final long STATE_POLL_MS = 400L;
    private static final int MAX_SHOW_RETRIES = 8;
    private static final long MOVE_DURATION_MS = 140L;
    private static final long APPEAR_DURATION_MS = 190L;
    private static final float APPEAR_START_SCALE = 0.97f;
    private static final int APPEAR_OFFSET_DP = 6;
    private static final long MORPH_OUT_DURATION_MS = 100L;
    private static final long MORPH_IN_DELAY_MS = 40L;
    private static final long FULLSCREEN_EXPAND_QUIET_MS = 540L;
    private static final long FULLSCREEN_EXPAND_MIN_WAIT_MS = 540L;
    private static final long FULLSCREEN_EXPAND_CAP_MS = 780L;
    private static final long FULLSCREEN_APPEAR_DURATION_MS = 240L;
    private static final long MORPH_DURATION_MS = 175L;
    private static final float MORPH_START_SCALE = 0.96f;
    private static final float MORPH_OUT_SCALE = 0.96f;
    private static final int MORPH_SHIFT_DP = 6;
    // Opening the full call page stops our activity on this same thread. A fixed delay
    // still overlaps that work; wait until onStop, and give up if it never arrives.
    private static final long FULLSCREEN_MORPH_HOLD_CAP_MS = 450L;
    private static final long FULLSCREEN_MORPH_AFTER_STOP_MS = 32L;
    private static final long DISMISS_FADE_MS = 135L;
    private static final float DISMISS_END_SCALE = 0.92f;
    private static final int DISMISS_RETREAT_DP = 12;
    private static final long ANIMATOR_STALL_GRACE_MS = 140L;
    private static final int SNAP_DISTANCE_DP = 160;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable DISMISS_RUNNABLE = () -> {
        DiagnosticsLog.info("Overlay dismissed by scheduled timer");
        dismissOnMain();
    };
    private static final Runnable DISMISS_HARD_CLEANUP_RUNNABLE =
            OverlayWindowController::forceRemoveStuckViewOnMain;
    private static final Runnable STATE_POLL_RUNNABLE = OverlayWindowController::pollStateOnMain;
    private static View currentView;
    private static WindowManager currentWindowManager;
    private static Context currentContext;
    private static DecisionResult currentResult;
    private static int currentMode = CallPagePlacement.MODE_FULLSCREEN;
    private static CallPagePlacement lastPlacement;
    private static boolean currentRequiresUnlocked;
    private static boolean currentRequiresRingingState;
    private static int currentWindowType;
    private static int requestToken;
    private static int morphGeneration;
    private static boolean morphRunning;
    private static int morphTargetMode = -1;
    private static Animator morphAnimator;
    private static CallPagePlacement pendingPlacement;
    private static boolean dismissFadePending;
    private static boolean awaitingFullscreenReveal;
    private static long fullscreenExpandStartedAtMillis;
    private static int activeMotionToken;
    private static View activeMotionTarget;
    private static Choreographer.FrameCallback activeFrameCallback;
    private static Runnable activeMotionWatchdog;
    private static int fullscreenHoldGeneration;
    private static CallPagePlacement heldFullscreenPlacement;
    private static View heldFullscreenRoot;
    private static final Runnable FULLSCREEN_MORPH_HOLD = OverlayWindowController::startHeldFullscreenMorph;
    private static boolean activityWatchInstalled;
    private static int startedActivities;
    private static int resumedActivities;

    private OverlayWindowController() {
    }

    static boolean canDraw(Context context) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context);
    }

    static void show(Context context, DecisionResult result) {
        Context appContext = context.getApplicationContext();
        MAIN.post(() -> {
            int token = ++requestToken;
            showWhenRinging(appContext, result, 0, token);
        });
    }

    static void dismiss() {
        MAIN.post(() -> {
            requestToken++;
            dismissOnMain();
        });
    }

    static void dismissNow() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            requestToken++;
            dismissOnMain(false);
            return;
        }
        dismiss();
    }

    /** Smooth upward-retreating dismiss used when leaving the call page or returning to Home. */
    static void dismissRetreat() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            requestToken++;
            dismissOnMain(true);
            return;
        }
        MAIN.post(() -> {
            requestToken++;
            dismissOnMain(true);
        });
    }

    static void dismissImmediately() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            requestToken++;
            dismissOnMainImmediately();
            return;
        }
        MAIN.post(() -> {
            requestToken++;
            dismissOnMainImmediately();
        });
    }

    static void dismissAfterOffhookDelay() {
        MAIN.post(() -> {
            requestToken++;
            MAIN.postDelayed(DISMISS_RUNNABLE, OFFHOOK_DISMISS_MS);
        });
    }

    private static void showWhenRinging(Context context, DecisionResult result, int attempt, int token) {
        if (token != requestToken) {
            return;
        }
        if (!canDraw(context)) {
            AppSettings.saveOverlayStatus(context, "未显示：悬浮窗权限未开启");
            DiagnosticsLog.warn("Overlay skipped because SYSTEM_ALERT_WINDOW is not granted");
            return;
        }
        if (!hasPhoneStatePermission(context)) {
            AppSettings.saveOverlayStatus(context, "未显示：电话状态权限未开启");
            DiagnosticsLog.warn("Overlay skipped because READ_PHONE_STATE is not granted");
            return;
        }
        if (isDeviceLocked(context)) {
            dismissOnMain();
            AppSettings.saveOverlayStatus(context, "锁屏未显示：普通悬浮窗会污染全局");
            DiagnosticsLog.warn("Overlay skipped because device is locked");
            return;
        }

        int state = currentCallState(context);
        if (state == TelephonyManager.CALL_STATE_RINGING) {
            showOnMain(context, result, token, overlayWindowType(), true, true, true, null);
            return;
        }
        if (state == TelephonyManager.CALL_STATE_OFFHOOK || state == TelephonyManager.CALL_STATE_IDLE) {
            if (attempt >= MAX_SHOW_RETRIES || state == TelephonyManager.CALL_STATE_OFFHOOK) {
                dismissOnMain();
                String stateText = callStateText(state);
                AppSettings.saveOverlayStatus(context, "未显示：电话状态不是响铃(" + stateText + ")");
                DiagnosticsLog.warn("Overlay skipped because call state is " + stateText);
                return;
            }
        }
        if (attempt >= MAX_SHOW_RETRIES) {
            dismissOnMain();
            AppSettings.saveOverlayStatus(context, "未显示：未确认响铃状态");
            DiagnosticsLog.warn("Overlay skipped because RINGING state was not observed");
            return;
        }

        MAIN.postDelayed(() -> showWhenRinging(context, result, attempt + 1, token), STATE_POLL_MS);
    }

    static void showFromAccessibilityService(AccessibilityService service, DecisionResult result) {
        showFromAccessibilityService(service, result, false, "", null);
    }

    static void showFromAccessibilityService(
            AccessibilityService service,
            DecisionResult result,
            CallPagePlacement placement
    ) {
        showFromAccessibilityService(service, result, false, "", placement);
    }

    static void reattachAccessibilityOverlay(AccessibilityService service, DecisionResult result, String reason) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            reattachAccessibilityOverlayOnMain(service, result, reason);
            return;
        }
        MAIN.post(() -> reattachAccessibilityOverlayOnMain(service, result, reason));
    }

    private static void reattachAccessibilityOverlayOnMain(
            AccessibilityService service,
            DecisionResult result,
            String reason
    ) {
        if (!hasActiveRingingCall(service)) {
            DiagnosticsLog.info("Accessibility overlay reattach skipped: call no longer ringing");
            return;
        }
        if (isAccessibilityOverlayShowing() && currentView != null && !dismissFadePending) {
            bindOverlayContent(currentView, result);
            currentResult = result;
            DiagnosticsLog.info("Accessibility overlay content updated: " + safe(reason));
            return;
        }
        int token = ++requestToken;
        showFromAccessibilityServiceOnMain(service, result, true, reason, null, token);
    }

    /** Updates the live overlay text/icon in place without needing an AccessibilityService handle. */
    static void updateActiveOverlayContent(DecisionResult result, String reason) {
        if (result == null) {
            return;
        }
        MAIN.post(() -> {
            if (isAccessibilityOverlayShowing() && currentView != null && !dismissFadePending) {
                bindOverlayContent(currentView, result);
                currentResult = result;
                DiagnosticsLog.info("Active overlay updated in place: " + safe(reason));
            }
        });
    }

    private static void showFromAccessibilityService(
            AccessibilityService service,
            DecisionResult result,
            boolean force,
            String reason,
            CallPagePlacement placement
    ) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            int token = ++requestToken;
            showFromAccessibilityServiceOnMain(service, result, force, reason, placement, token);
            return;
        }
        MAIN.post(() -> {
            int token = ++requestToken;
            showFromAccessibilityServiceOnMain(service, result, force, reason, placement, token);
        });
    }

    private static void showFromAccessibilityServiceOnMain(
            AccessibilityService service,
            DecisionResult result,
            boolean force,
            String reason,
            CallPagePlacement placement,
            int token
    ) {
        if (!OverlayLifecycleGuard.shouldProceedWithShow(
                token,
                requestToken,
                hasActiveRingingCall(service)
        )) {
            DiagnosticsLog.info("Accessibility overlay show skipped: stale token or call no longer ringing");
            return;
        }
        if (!force && isAccessibilityOverlayShowing()) {
            return;
        }
        if (force) {
            DiagnosticsLog.info("Accessibility overlay reattach requested: " + safe(reason));
        }
        showOnMain(
                service,
                result,
                token,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                false,
                true,
                !force,
                placement
        );
    }

    static void updateAccessibilityPlacement(CallPagePlacement placement) {
        if (placement == null) {
            return;
        }
        MAIN.post(() -> updatePlacementOnMain(placement));
    }

    /**
     * Phase 1 of popup -> fullscreen expansion: hide the compact chip immediately (80ms)
     * so it gets out of the way, while keeping the window attached and holding the fullscreen
     * card invisible until Samsung's fullscreen expand transition actually finishes.
     */
    static void beginFullscreenExpand(CallPagePlacement fullscreenPlacement) {
        if (fullscreenPlacement == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            beginFullscreenExpandOnMain(fullscreenPlacement);
            return;
        }
        MAIN.post(() -> beginFullscreenExpandOnMain(fullscreenPlacement));
    }

    /**
     * Phase 2 of popup -> fullscreen expansion: reveal the fullscreen card once Samsung's
     * popup transition window has closed (or the cap timeout fires).
     */
    static void revealFullscreenAfterExpand(CallPagePlacement fullscreenPlacement) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            revealFullscreenAfterExpandOnMain(fullscreenPlacement);
            return;
        }
        MAIN.post(() -> revealFullscreenAfterExpandOnMain(fullscreenPlacement));
    }

    static boolean isAwaitingFullscreenReveal() {
        return awaitingFullscreenReveal;
    }

    static long fullscreenExpandElapsedMs() {
        if (!awaitingFullscreenReveal || fullscreenExpandStartedAtMillis <= 0L) {
            return 0L;
        }
        return Math.max(0L, System.currentTimeMillis() - fullscreenExpandStartedAtMillis);
    }

    /**
     * Remaining quiet time while Samsung's InCallActivityExpansionAnimator runs (~510ms).
     * During this window, the AccessibilityService avoids getWindows()/getRoot() Binder IPCs
     * so SCallUI's main thread and live blur expansion stay completely uninterrupted.
     */
    static long fullscreenExpandQuietRemainingMs() {
        if (!awaitingFullscreenReveal || fullscreenExpandStartedAtMillis <= 0L) {
            return 0L;
        }
        long remaining = FULLSCREEN_EXPAND_QUIET_MS - fullscreenExpandElapsedMs();
        return Math.max(0L, remaining);
    }

    static boolean shouldWaitForSystemExpand(boolean popupWindowStillPresent) {
        if (!awaitingFullscreenReveal) {
            return false;
        }
        long elapsed = fullscreenExpandElapsedMs();
        if (elapsed >= FULLSCREEN_EXPAND_CAP_MS) {
            return false;
        }
        if (elapsed < FULLSCREEN_EXPAND_MIN_WAIT_MS) {
            return true;
        }
        return popupWindowStillPresent;
    }

    private static void beginFullscreenExpandOnMain(CallPagePlacement placement) {
        if (dismissFadePending || !isAccessibilityOverlayShowing() || currentView == null) {
            return;
        }
        if (currentContext != null && !hasActiveRingingCall(currentContext)) {
            DiagnosticsLog.info("Fullscreen expand aborted: call no longer ringing");
            dismissOnMain(false);
            return;
        }
        if (awaitingFullscreenReveal) {
            heldFullscreenPlacement = placement;
            return;
        }
        View root = currentView;
        View compact = root.findViewById(R.id.overlay_compact_holder);
        View full = root.findViewById(R.id.overlay_full_holder);
        if (compact == null || full == null) {
            return;
        }
        morphGeneration++;
        cancelMorphAnimator();
        morphRunning = false;
        morphTargetMode = CallPagePlacement.MODE_FULLSCREEN;
        awaitingFullscreenReveal = true;
        fullscreenExpandStartedAtMillis = System.currentTimeMillis();
        heldFullscreenRoot = root;
        heldFullscreenPlacement = placement;
        fullscreenHoldGeneration++;
        int holdGen = fullscreenHoldGeneration;

        compact.animate().cancel();
        full.animate().cancel();
        full.setVisibility(View.INVISIBLE);
        full.setAlpha(0f);

        if (compact.getWidth() > 0 && compact.getHeight() > 0) {
            compact.setPivotX(compact.getWidth() / 2f);
            compact.setPivotY(compact.getHeight() / 2f);
        }
        // Start dissolving immediately (0ms delay, 110ms smooth ease-out) so the chip finishes
        // disappearing right as Samsung's expansion animation starts moving (~100ms after tap).
        runFrameMotion(
                compact,
                MORPH_OUT_DURATION_MS,
                motionInterpolator(),
                0f,
                MORPH_OUT_SCALE,
                0f,
                0f,
                () -> {
                    if (root == currentView) {
                        resetHolder(compact, View.INVISIBLE);
                    }
                }
        );

        DiagnosticsLog.info("Compact chip cleared; waiting for Samsung fullscreen expansion to finish");
        MAIN.removeCallbacks(FULLSCREEN_MORPH_HOLD);
        MAIN.postDelayed(() -> {
            if (holdGen == fullscreenHoldGeneration && awaitingFullscreenReveal) {
                DiagnosticsLog.info("Fullscreen expand cap reached; revealing fullscreen card");
                revealFullscreenAfterExpandOnMain(heldFullscreenPlacement);
            }
        }, FULLSCREEN_EXPAND_CAP_MS);
    }

    private static void revealFullscreenAfterExpandOnMain(CallPagePlacement placement) {
        if (!awaitingFullscreenReveal || dismissFadePending || !isAccessibilityOverlayShowing() || currentView == null) {
            return;
        }
        if (currentContext != null && !hasActiveRingingCall(currentContext)) {
            DiagnosticsLog.info("Fullscreen reveal aborted: call no longer ringing");
            dismissOnMain(false);
            return;
        }
        CallPagePlacement target = placement != null ? placement : heldFullscreenPlacement;
        if (target == null) {
            target = CallPagePlacement.fullscreen();
        }
        View root = currentView;
        View compact = root.findViewById(R.id.overlay_compact_holder);
        View full = root.findViewById(R.id.overlay_full_holder);
        if (compact == null || full == null) {
            return;
        }
        awaitingFullscreenReveal = false;
        fullscreenExpandStartedAtMillis = 0L;
        heldFullscreenRoot = null;
        heldFullscreenPlacement = null;
        fullscreenHoldGeneration++;
        MAIN.removeCallbacks(FULLSCREEN_MORPH_HOLD);

        lastPlacement = target;
        currentMode = CallPagePlacement.MODE_FULLSCREEN;
        morphTargetMode = -1;
        applyPlacement(root, target);
        compact.animate().cancel();
        resetHolder(compact, View.INVISIBLE);

        full.animate().cancel();
        full.setAlpha(0f);
        full.setScaleX(APPEAR_START_SCALE);
        full.setScaleY(APPEAR_START_SCALE);
        full.setTranslationY(dp(root.getContext(), APPEAR_OFFSET_DP));
        full.setVisibility(View.VISIBLE);
        final int token = requestToken;
        DiagnosticsLog.info("Revealing fullscreen card synced after system expansion");
        // Yield one VSync frame so any same-process Activity WindowStopped/destroySurfaces
        // burst finishes before Frame 0 of the 120Hz hardware-layered reveal begins.
        root.postOnAnimation(() -> {
            if (OverlayLifecycleGuard.shouldStartAppearAnimation(
                    false,
                    token,
                    requestToken,
                    dismissFadePending,
                    root == currentView,
                    root.isAttachedToWindow()
            ) && currentMode == CallPagePlacement.MODE_FULLSCREEN) {
                startAppearAnimation(root, CallPagePlacement.MODE_FULLSCREEN, FULLSCREEN_APPEAR_DURATION_MS, revealInterpolator());
            }
        });
    }

    private static void updatePlacementOnMain(CallPagePlacement placement) {
        if (dismissFadePending) {
            return;
        }
        if (!isAccessibilityOverlayShowing()
                || currentView == null
                || currentWindowManager == null
                || currentContext == null
                || currentResult == null) {
            return;
        }
        if (awaitingFullscreenReveal) {
            if (placement.mode == CallPagePlacement.MODE_FULLSCREEN) {
                heldFullscreenPlacement = placement;
                return;
            }
            cancelFullscreenMorphHold();
        }
        // Finish one morph before starting another. Restarting margin and scale mid-animation drops frames.
        if (morphRunning) {
            pendingPlacement = placement;
            return;
        }
        if (heldFullscreenPlacement != null) {
            if (placement.mode == CallPagePlacement.MODE_FULLSCREEN) {
                heldFullscreenPlacement = placement;
                return;
            }
            cancelFullscreenMorphHold();
        }
        boolean modeChanged = placement.mode != currentMode;
        if (!modeChanged && placement.samePosition(lastPlacement)) {
            return;
        }
        CallPagePlacement previousPlacement = lastPlacement;
        int previousMode = currentMode;
        lastPlacement = placement;
        currentMode = placement.mode;
        if (!modeChanged || bothCompact(previousMode, placement.mode)) {
            slideToPlacement(currentView, previousPlacement, placement);
            return;
        }
        morphToMode(currentView, placement);
    }

    private static boolean bothCompact(int previousMode, int nextMode) {
        return previousMode != CallPagePlacement.MODE_FULLSCREEN
                && nextMode != CallPagePlacement.MODE_FULLSCREEN;
    }

    private static void scheduleFullscreenMorphHold(View root, CallPagePlacement placement) {
        if (root == null) {
            return;
        }
        heldFullscreenRoot = root;
        heldFullscreenPlacement = placement;
        fullscreenHoldGeneration++;
        MAIN.removeCallbacks(FULLSCREEN_MORPH_HOLD);
        if (startedActivities <= 0) {
            DiagnosticsLog.info("Overlay fullscreen morph immediate");
            MAIN.post(FULLSCREEN_MORPH_HOLD);
            return;
        }
        DiagnosticsLog.info("Overlay fullscreen morph waiting for activity stop");
        MAIN.postDelayed(FULLSCREEN_MORPH_HOLD, FULLSCREEN_MORPH_HOLD_CAP_MS);
    }

    static void installActivityWatch(Application application) {
        if (activityWatchInstalled || application == null) {
            return;
        }
        activityWatchInstalled = true;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(Activity activity) {
                startedActivities++;
            }

            @Override
            public void onActivityStopped(Activity activity) {
                if (startedActivities > 0) {
                    startedActivities--;
                }
                if (startedActivities == 0) {
                    releaseFullscreenMorphAfterStop();
                }
            }

            @Override
            public void onActivityResumed(Activity activity) {
                resumedActivities++;
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (resumedActivities > 0) {
                    resumedActivities--;
                }
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    private static void releaseFullscreenMorphAfterStop() {
        // Popup -> fullscreen expand is now driven solely by Samsung's window transition
        // (beginFullscreenExpand / revealFullscreenAfterExpand); ignore activity stop so it never double-fires.
        if (awaitingFullscreenReveal || heldFullscreenPlacement == null) {
            return;
        }
        MAIN.removeCallbacks(FULLSCREEN_MORPH_HOLD);
        DiagnosticsLog.info("Overlay fullscreen morph released by activity stop");
        MAIN.postDelayed(FULLSCREEN_MORPH_HOLD, FULLSCREEN_MORPH_AFTER_STOP_MS);
    }

    private static void startHeldFullscreenMorph() {
        int generation = fullscreenHoldGeneration;
        View root = heldFullscreenRoot;
        CallPagePlacement target = heldFullscreenPlacement;
        heldFullscreenRoot = null;
        heldFullscreenPlacement = null;
        if (generation != fullscreenHoldGeneration || target == null || root == null || root != currentView) {
            return;
        }
        if (!isAccessibilityOverlayShowing() || dismissFadePending) {
            return;
        }
        if (morphRunning) {
            pendingPlacement = target;
            return;
        }
        if (currentMode == CallPagePlacement.MODE_FULLSCREEN) {
            return;
        }
        lastPlacement = target;
        currentMode = target.mode;
        morphToMode(root, target);
    }

    private static void cancelFullscreenMorphHold() {
        fullscreenHoldGeneration++;
        awaitingFullscreenReveal = false;
        fullscreenExpandStartedAtMillis = 0L;
        heldFullscreenRoot = null;
        heldFullscreenPlacement = null;
        MAIN.removeCallbacks(FULLSCREEN_MORPH_HOLD);
    }

    private static void applyPlacement(View root, CallPagePlacement placement) {
        Context context = root.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int screenW = screenWidth(context);
        int screenH = screenHeight(context);

        int cardWidth = OverlayPresentation.maxWidthPx(screenW, density);
        int cardX = Math.max(0, (screenW - cardWidth) / 2);
        int cardY = (placement != null && placement.mode == CallPagePlacement.MODE_FULLSCREEN && placement.y > 0)
                ? placement.y
                : OverlayPresentation.topOffsetPx(screenH, density);
        setHolderGeometry(root.findViewById(R.id.overlay_full_holder), cardWidth, cardX, cardY);

        int chipWidth = placement != null && placement.width > 0 ? placement.width : screenW;
        int chipX = placement != null ? placement.x : 0;
        int chipY = placement != null ? placement.y : cardY;
        setHolderGeometry(root.findViewById(R.id.overlay_compact_holder), chipWidth, chipX, chipY);
    }

    private static void setHolderGeometry(View holder, int width, int x, int y) {
        if (holder == null) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) holder.getLayoutParams();
        if (lp.width == width && lp.leftMargin == x && lp.topMargin == y) {
            return;
        }
        lp.width = width;
        lp.leftMargin = x;
        lp.topMargin = y;
        holder.setLayoutParams(lp);
    }

    private static void morphToMode(View root, CallPagePlacement placement) {
        View compact = root.findViewById(R.id.overlay_compact_holder);
        View full = root.findViewById(R.id.overlay_full_holder);
        if (compact == null || full == null) {
            return;
        }
        morphGeneration++;
        int generation = morphGeneration;
        cancelMorphAnimator();
        morphRunning = true;
        morphTargetMode = placement.mode;
        compact.animate().cancel();
        full.animate().cancel();
        applyPlacement(root, placement);
        final View incoming = placement.mode != CallPagePlacement.MODE_FULLSCREEN ? compact : full;
        final View outgoing = incoming == compact ? full : compact;
        final boolean[] started = new boolean[] {false};

        clearHolderLayer(incoming);
        clearHolderLayer(outgoing);
        outgoing.setScaleX(1f);
        outgoing.setScaleY(1f);
        outgoing.setTranslationX(0f);
        outgoing.setTranslationY(0f);
        outgoing.setAlpha(1f);
        outgoing.setVisibility(View.VISIBLE);
        incoming.setAlpha(0f);
        incoming.setScaleX(MORPH_START_SCALE);
        incoming.setScaleY(MORPH_START_SCALE);
        // Stay hidden until the chip pose is applied, or the first draw flashes the finished card.
        incoming.setVisibility(View.INVISIBLE);
        incoming.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (started[0] || generation != morphGeneration || dismissFadePending
                        || root != currentView || incoming.getParent() == null) {
                    removePreDrawListener(incoming, this);
                    return true;
                }
                if (incoming.getWidth() <= 0 || outgoing.getWidth() <= 0) {
                    return true;
                }
                removePreDrawListener(incoming, this);
                startHolderMorph(incoming, outgoing, generation, started);
                return true;
            }
        });
        root.requestLayout();
        // After the layout traversal. Do not start here: this runnable itself is before draw.
        root.post(() -> root.postOnAnimation(() -> {
            if (generation != morphGeneration || started[0] || dismissFadePending || root != currentView) {
                return;
            }
            if (incoming.getParent() == null) {
                morphRunning = false;
                morphTargetMode = -1;
                return;
            }
            if (incoming.getWidth() > 0 && outgoing.getWidth() > 0) {
                startHolderMorph(incoming, outgoing, generation, started);
                return;
            }
            started[0] = true;
            morphRunning = false;
            morphTargetMode = -1;
            incoming.setScaleX(1f);
            incoming.setScaleY(1f);
            incoming.setTranslationX(0f);
            incoming.setTranslationY(0f);
            incoming.setAlpha(1f);
            incoming.setVisibility(View.VISIBLE);
            outgoing.setVisibility(View.INVISIBLE);
        }));
        DiagnosticsLog.info("Overlay mode morphed to " + placement.mode);
    }

    private static void removePreDrawListener(View view, ViewTreeObserver.OnPreDrawListener listener) {
        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(listener);
        }
    }

    private static void clearHolderLayer(View holder) {
        if (holder.getLayerType() != View.LAYER_TYPE_NONE) {
            holder.setLayerType(View.LAYER_TYPE_NONE, null);
        }
    }

    private static void startHolderMorph(View incoming, View outgoing, int generation, boolean[] started) {
        if (started[0] || generation != morphGeneration || dismissFadePending || incoming.getParent() == null) {
            return;
        }
        started[0] = true;
        FrameLayout.LayoutParams inLp = (FrameLayout.LayoutParams) incoming.getLayoutParams();
        FrameLayout.LayoutParams outLp = (FrameLayout.LayoutParams) outgoing.getLayoutParams();
        int inWidth = Math.max(incoming.getWidth(), inLp.width);
        int inHeight = Math.max(incoming.getHeight(), 1);
        int outWidth = Math.max(outgoing.getWidth(), outLp.width);
        int outHeight = Math.max(outgoing.getHeight(), 1);
        float shiftPx = dp(incoming.getContext(), MORPH_SHIFT_DP);
        float verticalDirection = outLp.topMargin < inLp.topMargin ? -shiftPx : shiftPx;

        boolean expandingToFullscreen = incoming.getId() == R.id.overlay_full_holder;
        long enterDelayMs = MORPH_IN_DELAY_MS;
        float startY = expandingToFullscreen ? shiftPx : verticalDirection;

        outgoing.setPivotX(Math.max(1, outWidth) / 2f);
        outgoing.setPivotY(outHeight / 2f);
        incoming.setPivotX(Math.max(1, inWidth) / 2f);
        incoming.setPivotY(inHeight / 2f);
        incoming.setTranslationX(0f);
        incoming.setTranslationY(startY);
        incoming.setScaleX(MORPH_START_SCALE);
        incoming.setScaleY(MORPH_START_SCALE);
        incoming.setAlpha(0f);
        incoming.setVisibility(View.VISIBLE);

        // Phase 1: outgoing chip clears out immediately (80ms) so it never freezes over Samsung's expanding call page.
        // Phase 2: fullscreen card fades & floats cleanly into place right as Samsung's expansion settles.
        Animator outgoingExit = ObjectAnimator.ofPropertyValuesHolder(
                outgoing,
                PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f),
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, MORPH_OUT_SCALE),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, MORPH_OUT_SCALE)
        );
        outgoingExit.setDuration(MORPH_OUT_DURATION_MS);
        outgoingExit.setInterpolator(exitInterpolator());

        Animator incomingEnter = ObjectAnimator.ofPropertyValuesHolder(
                incoming,
                PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, startY, 0f),
                PropertyValuesHolder.ofFloat(View.SCALE_X, MORPH_START_SCALE, 1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, MORPH_START_SCALE, 1f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f)
        );
        incomingEnter.setStartDelay(enterDelayMs);
        incomingEnter.setDuration(MORPH_DURATION_MS);
        incomingEnter.setInterpolator(motionInterpolator());

        AnimatorSet morph = new AnimatorSet();
        morph.playTogether(outgoingExit, incomingEnter);
        final boolean[] cancelled = new boolean[] {false};
        morph.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled[0] = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (morphAnimator == morph) {
                    morphAnimator = null;
                }
                if (cancelled[0] || generation != morphGeneration) {
                    return;
                }
                resetHolder(outgoing, View.INVISIBLE);
                incoming.setAlpha(1f);
                incoming.setScaleX(1f);
                incoming.setScaleY(1f);
                incoming.setTranslationX(0f);
                incoming.setTranslationY(0f);
                finishMorph(generation);
            }
        });
        morphAnimator = morph;
        morph.start();
        // Same background-animator stall guard: jump to the end state instead of leaving alpha < 1.
        incoming.postDelayed(() -> {
            if (morphAnimator == morph && morph.isRunning() && generation == morphGeneration
                    && incoming.getAlpha() < 1f) {
                DiagnosticsLog.info("Overlay morph stalled; forced to end");
                morph.end();
            }
        }, enterDelayMs + MORPH_DURATION_MS + ANIMATOR_STALL_GRACE_MS);
    }

    private static void cancelMorphAnimator() {
        Animator running = morphAnimator;
        morphAnimator = null;
        if (running != null) {
            running.cancel();
        }
    }

    private static void finishMorph(int generation) {
        if (generation != morphGeneration) {
            return;
        }
        morphRunning = false;
        morphTargetMode = -1;
        CallPagePlacement next = pendingPlacement;
        pendingPlacement = null;
        if (next != null && isAccessibilityOverlayShowing() && !dismissFadePending) {
            updatePlacementOnMain(next);
        }
    }

    private static void slideToPlacement(View root, CallPagePlacement previous, CallPagePlacement placement) {
        View compact = root.findViewById(R.id.overlay_compact_holder);
        View full = root.findViewById(R.id.overlay_full_holder);
        if (compact == null || full == null) {
            applyPlacement(root, placement);
            return;
        }
        morphGeneration++;
        cancelMorphAnimator();
        compact.animate().cancel();
        full.animate().cancel();
        morphRunning = false;
        morphTargetMode = -1;
        View active = placement.mode == CallPagePlacement.MODE_FULLSCREEN ? full : compact;
        View inactive = active == compact ? full : compact;
        float oldX = holderVisualX(active);
        float oldY = holderVisualY(active);
        applyPlacement(root, placement);
        resetHolder(inactive, View.INVISIBLE);
        active.setVisibility(View.VISIBLE);
        active.setAlpha(1f);
        active.setScaleX(1f);
        active.setScaleY(1f);
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) active.getLayoutParams();
        float dx = oldX - layoutParams.leftMargin;
        float dy = oldY - layoutParams.topMargin;
        float distance = (float) Math.hypot(dx, dy);
        active.animate().cancel();
        if (previous == null || distance < 1f || distance > dp(root.getContext(), SNAP_DISTANCE_DP)) {
            active.setTranslationX(0f);
            active.setTranslationY(0f);
            return;
        }
        active.setTranslationX(dx);
        active.setTranslationY(dy);
        runFrameMotion(active, MOVE_DURATION_MS, motionInterpolator(), 1f, 1f, 0f, 0f, null);
    }

    private static float holderVisualX(View holder) {
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) holder.getLayoutParams();
        return layoutParams.leftMargin + holder.getTranslationX();
    }

    private static float holderVisualY(View holder) {
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) holder.getLayoutParams();
        return layoutParams.topMargin + holder.getTranslationY();
    }

    private static void resetHolder(View holder, int visibility) {
        holder.setVisibility(visibility);
        holder.setAlpha(1f);
        holder.setScaleX(1f);
        holder.setScaleY(1f);
        holder.setTranslationX(0f);
        holder.setTranslationY(0f);
    }

    private static android.view.animation.Interpolator motionInterpolator() {
        return new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f);
    }

    private static android.view.animation.Interpolator revealInterpolator() {
        return new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f);
    }

    private static android.view.animation.Interpolator exitInterpolator() {
        return new android.view.animation.PathInterpolator(0.4f, 0f, 1f, 1f);
    }

    static boolean isShowing() {
        return currentView != null && !dismissFadePending;
    }

    static boolean hasAttachedView() {
        return currentView != null;
    }

    static boolean isAccessibilityOverlayShowing() {
        return currentView != null
                && !dismissFadePending
                && currentWindowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
    }

    static boolean isShowingFullscreenCard() {
        return isAccessibilityOverlayShowing() && currentMode == CallPagePlacement.MODE_FULLSCREEN;
    }

    static boolean isShowingCompactChip() {
        return isAccessibilityOverlayShowing() && currentMode != CallPagePlacement.MODE_FULLSCREEN;
    }

    static boolean isMorphingToFullscreen() {
        return morphRunning && morphTargetMode == CallPagePlacement.MODE_FULLSCREEN;
    }

    static boolean shouldSkipCallPageText() {
        return isFullscreenMorphHeld()
                || isMorphingToFullscreen()
                || startedActivities > resumedActivities;
    }

    static boolean isFullscreenMorphHeld() {
        return awaitingFullscreenReveal || heldFullscreenPlacement != null;
    }

    static void cancelPendingFullscreenMorph() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cancelFullscreenMorphHold();
            return;
        }
        MAIN.post(OverlayWindowController::cancelFullscreenMorphHold);
    }

    private static void showOnMain(
            Context context,
            DecisionResult result,
            int token,
            int windowType,
            boolean requiresUnlocked,
            boolean requiresRingingState,
            boolean animate,
            CallPagePlacement placement
    ) {
        if (token != requestToken) {
            return;
        }
        dismissOnMainImmediately();

        WindowManager windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (windowManager == null) {
            AppSettings.saveOverlayStatus(context, "未显示：WindowManager 不可用");
            DiagnosticsLog.warn("Overlay skipped because WindowManager is unavailable");
            return;
        }

        int mode = placement == null ? CallPagePlacement.MODE_FULLSCREEN : placement.mode;
        View view = createOverlayView(context, result, animate, placement);
        WindowManager.LayoutParams params = buildParams(context, placement, windowType);

        try {
            windowManager.addView(view, params);
            currentView = view;
            currentWindowManager = windowManager;
            currentContext = context.getApplicationContext();
            currentResult = result;
            currentMode = mode;
            lastPlacement = placement;
            currentRequiresUnlocked = requiresUnlocked;
            currentRequiresRingingState = requiresRingingState;
            currentWindowType = windowType;
            if (animate) {
                startAppearAnimation(view, mode);
            }
            AppSettings.saveOverlayStatus(context, "已显示：" + result.maskedNumber());
            DiagnosticsLog.info("Overlay shown: " + result.maskedNumber() + ", mode=" + mode);
            MAIN.postDelayed(() -> logPose(view, "after show"), 400L);
            // The accessibility overlay follows the call page from the service's refresh loop.
            // A blind timer here made it vanish mid-ring, so it is only a fallback-window safety net.
            if (windowType != WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
                MAIN.postDelayed(DISMISS_RUNNABLE, DEFAULT_DISMISS_MS);
            }
            if (requiresRingingState) {
                MAIN.postDelayed(STATE_POLL_RUNNABLE, STATE_POLL_MS);
            }
        } catch (RuntimeException exception) {
            AppSettings.saveOverlayStatus(
                    context,
                    "未显示：" + exception.getClass().getSimpleName() + ": " + safe(exception.getMessage())
            );
            DiagnosticsLog.warn(
                    "Overlay failed: "
                            + exception.getClass().getSimpleName()
                            + ": "
                            + exception.getMessage()
            );
        }
    }

    /** Diagnostic: what the overlay actually draws, so "shown but invisible" is visible in logs. */
    static void logPose(View root, String tag) {
        if (root == null || root != currentView) {
            return;
        }
        DiagnosticsLog.info("Overlay pose " + tag
                + ": root[a=" + root.getAlpha() + " attached=" + root.isAttachedToWindow()
                + " " + root.getWidth() + "x" + root.getHeight() + "]"
                + " full" + holderPose(root.findViewById(R.id.overlay_full_holder))
                + " compact" + holderPose(root.findViewById(R.id.overlay_compact_holder)));
    }

    private static String holderPose(View holder) {
        if (holder == null) {
            return "[null]";
        }
        return "[vis=" + holder.getVisibility() + " a=" + holder.getAlpha()
                + " s=" + holder.getScaleX() + " ty=" + holder.getTranslationY()
                + " y=" + holder.getTop() + " h=" + holder.getHeight() + "]";
    }

    private static WindowManager.LayoutParams buildParams(
            Context context,
            CallPagePlacement placement,
            int windowType
    ) {
        // 全屏透明窗口：位置与形变全部通过 holder 的 margin/translation/scale 完成，
        // 窗口参数永不动画，避免逐帧 Surface 重分配导致的掉帧。
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = 0;
        params.y = 0;
        params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return params;
    }

    private static void dismissOnMain() {
        dismissOnMain(false);
    }

    private static void dismissOnMain(boolean retreatUpward) {
        cancelFullscreenMorphHold();
        MAIN.removeCallbacks(DISMISS_RUNNABLE);
        MAIN.removeCallbacks(STATE_POLL_RUNNABLE);
        if (currentView == null || currentWindowManager == null) {
            MAIN.removeCallbacks(DISMISS_HARD_CLEANUP_RUNNABLE);
            currentView = null;
            currentWindowManager = null;
            dismissFadePending = false;
            resetCurrentState();
            return;
        }
        if (dismissFadePending) {
            // Never allow a second dismiss to silently drop if the earlier fade was interrupted.
            if (!retreatUpward) {
                removeCurrentView();
            }
            return;
        }
        View fadingRoot = currentView;
        View target = activeHolder(fadingRoot, currentMode);
        if (target == null) {
            target = fadingRoot;
        }
        dismissFadePending = true;
        morphGeneration++;
        cancelMorphAnimator();
        cancelFrameMotion();
        fadingRoot.animate().cancel();
        target.animate().cancel();
        if (target.getWidth() > 0 && target.getHeight() > 0) {
            target.setPivotX(target.getWidth() / 2f);
            target.setPivotY(target.getHeight() / 2f);
        }
        float endTranslationY = retreatUpward
                ? -dp(fadingRoot.getContext(), 10)
                : 0f;
        float endScale = retreatUpward ? 0.93f : 0.95f;
        long durationMs = retreatUpward ? DISMISS_FADE_MS : 120L;
        MAIN.removeCallbacks(DISMISS_HARD_CLEANUP_RUNNABLE);
        MAIN.postDelayed(DISMISS_HARD_CLEANUP_RUNNABLE, durationMs + 160L);
        runFrameMotion(
                target,
                durationMs,
                exitInterpolator(),
                0f,
                endScale,
                target.getTranslationX(),
                endTranslationY,
                () -> {
                    if (currentView != fadingRoot) {
                        return;
                    }
                    removeCurrentView();
                }
        );
    }

    private static View activeHolder(View root, int mode) {
        if (root == null) {
            return null;
        }
        return root.findViewById(mode == CallPagePlacement.MODE_FULLSCREEN
                ? R.id.overlay_full_holder
                : R.id.overlay_compact_holder);
    }

    private static void startAppearAnimation(View root, int mode) {
        startAppearAnimation(root, mode, APPEAR_DURATION_MS, motionInterpolator());
    }

    private static void startAppearAnimation(
            View root,
            int mode,
            long durationMs,
            android.view.animation.Interpolator interpolator
    ) {
        View target = activeHolder(root, mode);
        if (target == null) {
            root.setAlpha(1f);
            return;
        }
        final int token = requestToken;
        final boolean[] started = new boolean[] {false};
        Runnable launch = () -> {
            if (!OverlayLifecycleGuard.shouldStartAppearAnimation(
                    started[0],
                    token,
                    requestToken,
                    dismissFadePending,
                    root == currentView,
                    root.isAttachedToWindow()
            )) {
                return;
            }
            started[0] = true;
            if (target.getWidth() > 0 && target.getHeight() > 0) {
                target.setPivotX(target.getWidth() / 2f);
                target.setPivotY(target.getHeight() / 2f);
            }
            target.animate().cancel();
            runFrameMotion(target, durationMs, interpolator, 1f, 1f, 0f, 0f, null);
        };
        target.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                removePreDrawListener(target, this);
                launch.run();
                return true;
            }
        });
        root.postOnAnimation(launch);
        // Backup trigger in case postOnAnimation is delayed while app process is backgrounded.
        MAIN.postDelayed(launch, 32L);
    }

    /**
     * 120Hz VSync-locked motion driver via Choreographer:
     * - Anchors frame 0 directly on the first VSync frameTimeNanos so there is never a jump on frame 1.
     * - Promotes target to a temporary hardware layer during motion for zero-redraw GPU compositing.
     * - Pairs with a lightweight watchdog so animations never stall if Android pauses VSync in background.
     */
    private static void runFrameMotion(
            View target,
            long durationMs,
            android.view.animation.Interpolator interpolator,
            float toAlpha,
            float toScale,
            float toTx,
            float toTy,
            Runnable onEnd
    ) {
        cancelFrameMotion();
        final int token = ++activeMotionToken;
        final float fromAlpha = target.getAlpha();
        final float fromScale = target.getScaleX();
        final float fromTx = target.getTranslationX();
        final float fromTy = target.getTranslationY();
        final long safeDuration = Math.max(1L, durationMs);
        final float durationNanos = safeDuration * 1_000_000f;
        final long[] startNanos = new long[] {0L};
        final Choreographer choreographer = Choreographer.getInstance();

        activeMotionTarget = target;
        if (target.isAttachedToWindow()) {
            target.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        final Runnable finish = () -> {
            if (token != activeMotionToken) {
                return;
            }
            cancelFrameMotion();
            target.setAlpha(toAlpha);
            target.setScaleX(toScale);
            target.setScaleY(toScale);
            target.setTranslationX(toTx);
            target.setTranslationY(toTy);
            if (onEnd != null) {
                onEnd.run();
            }
        };

        Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                if (token != activeMotionToken) {
                    return;
                }
                if (startNanos[0] == 0L) {
                    startNanos[0] = frameTimeNanos;
                }
                float raw = Math.min(1f, Math.max(0f, (frameTimeNanos - startNanos[0]) / durationNanos));
                float p = interpolator != null ? interpolator.getInterpolation(raw) : raw;
                target.setAlpha(fromAlpha + (toAlpha - fromAlpha) * p);
                float s = fromScale + (toScale - fromScale) * p;
                target.setScaleX(s);
                target.setScaleY(s);
                target.setTranslationX(fromTx + (toTx - fromTx) * p);
                target.setTranslationY(fromTy + (toTy - fromTy) * p);
                if (raw < 1f) {
                    choreographer.postFrameCallback(this);
                } else {
                    finish.run();
                }
            }
        };
        activeFrameCallback = frameCallback;
        activeMotionWatchdog = finish;
        choreographer.postFrameCallback(frameCallback);
        MAIN.postDelayed(finish, safeDuration + 100L);
    }

    private static void cancelFrameMotion() {
        activeMotionToken++;
        if (activeFrameCallback != null) {
            Choreographer.getInstance().removeFrameCallback(activeFrameCallback);
            activeFrameCallback = null;
        }
        if (activeMotionWatchdog != null) {
            MAIN.removeCallbacks(activeMotionWatchdog);
            activeMotionWatchdog = null;
        }
        if (activeMotionTarget != null) {
            clearHolderLayer(activeMotionTarget);
            activeMotionTarget = null;
        }
    }

    private static void dismissOnMainImmediately() {
        cancelFullscreenMorphHold();
        MAIN.removeCallbacks(DISMISS_RUNNABLE);
        MAIN.removeCallbacks(DISMISS_HARD_CLEANUP_RUNNABLE);
        MAIN.removeCallbacks(STATE_POLL_RUNNABLE);
        if (currentView != null) {
            currentView.animate().cancel();
        }
        dismissFadePending = false;
        removeCurrentView();
    }

    private static void forceRemoveStuckViewOnMain() {
        if (currentView != null && dismissFadePending) {
            DiagnosticsLog.warn("Overlay dismiss fade watchdog fired; removing stuck view");
            removeCurrentView();
        }
    }

    private static void removeCurrentView() {
        MAIN.removeCallbacks(DISMISS_HARD_CLEANUP_RUNNABLE);
        dismissFadePending = false;
        if (currentView == null || currentWindowManager == null) {
            currentView = null;
            currentWindowManager = null;
            resetCurrentState();
            return;
        }
        try {
            currentWindowManager.removeView(currentView);
        } catch (RuntimeException ignored) {
            // The system may already have removed the window while the call UI is closing.
        } finally {
            morphGeneration++;
            cancelMorphAnimator();
            cancelFrameMotion();
            currentView = null;
            currentWindowManager = null;
            resetCurrentState();
        }
    }

    private static void resetCurrentState() {
        currentContext = null;
        currentResult = null;
        currentMode = CallPagePlacement.MODE_FULLSCREEN;
        lastPlacement = null;
        currentRequiresUnlocked = false;
        currentRequiresRingingState = false;
        currentWindowType = 0;
        morphRunning = false;
        morphTargetMode = -1;
        pendingPlacement = null;
        cancelFullscreenMorphHold();
    }

    private static void pollStateOnMain() {
        if (currentView == null || currentContext == null) {
            dismissOnMain();
            return;
        }
        if (currentRequiresUnlocked && isDeviceLocked(currentContext)) {
            AppSettings.saveOverlayStatus(currentContext, "已移除：设备已锁定");
            DiagnosticsLog.info("Overlay dismissed because device is locked");
            dismissOnMain();
            return;
        }
        if (currentRequiresRingingState) {
            int state = currentCallState(currentContext);
            boolean activeMissing = currentWindowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    && AppSettings.activeCallResult(currentContext) == null;
            if (state != TelephonyManager.CALL_STATE_RINGING || activeMissing) {
                String stateText = callStateText(state);
                AppSettings.saveOverlayStatus(currentContext, "已移除：电话状态 " + stateText);
                DiagnosticsLog.info("Overlay dismissed because polled call state is " + stateText
                        + (activeMissing ? " (active result cleared)" : ""));
                dismissOnMain();
                return;
            }
        }
        MAIN.postDelayed(STATE_POLL_RUNNABLE, STATE_POLL_MS);
    }

    private static boolean hasActiveRingingCall(Context context) {
        return context != null
                && AppSettings.activeCallResult(context) != null
                && currentCallState(context) == TelephonyManager.CALL_STATE_RINGING;
    }

    static View createOverlayView(Context context, DecisionResult result) {
        return createOverlayView(context, result, true);
    }

    static View createOverlayView(Context context, DecisionResult result, boolean animate) {
        return createOverlayView(context, result, animate, null);
    }

    static View createOverlayView(Context context, DecisionResult result, boolean animate, CallPagePlacement placement) {
        int mode = placement == null ? CallPagePlacement.MODE_FULLSCREEN : placement.mode;
        View root = LayoutInflater.from(context).inflate(R.layout.overlay_unified, null, false);
        root.findViewById(R.id.overlay_compact_inner).setClipToOutline(true);
        root.findViewById(R.id.overlay_full_inner).setClipToOutline(true);
        bindOverlayContent(root, result);

        applyPlacement(root, placement);
        boolean compactMode = mode != CallPagePlacement.MODE_FULLSCREEN;
        View compactHolder = root.findViewById(R.id.overlay_compact_holder);
        View fullHolder = root.findViewById(R.id.overlay_full_holder);
        // Keep the hidden holder invisible instead of gone so the next morph does not measure it on the first frame.
        compactHolder.setVisibility(compactMode ? View.VISIBLE : View.INVISIBLE);
        fullHolder.setVisibility(compactMode ? View.INVISIBLE : View.VISIBLE);

        root.setAlpha(1f);
        View active = compactMode ? compactHolder : fullHolder;
        if (animate) {
            // Only prepare the start pose here; animation starts in showOnMain() after addView().
            // Popup/mini chips appear strictly in place (no vertical slide) so they feel native to the card.
            active.setAlpha(0f);
            active.setScaleX(APPEAR_START_SCALE);
            active.setScaleY(APPEAR_START_SCALE);
            active.setTranslationY(compactMode ? 0f : dp(context, APPEAR_OFFSET_DP));
        } else {
            resetHolder(active, View.VISIBLE);
        }
        return root;
    }

    private static void bindOverlayContent(View root, DecisionResult result) {
        Context context = root.getContext();
        boolean risk = OverlayPresentation.isRisk(result);
        boolean dark = OneUi.isDark(context);
        int iconRes = iconDrawableRes(OverlayPresentation.iconKind(result));

        View compactInner = root.findViewById(R.id.overlay_compact_inner);
        compactInner.setBackgroundResource(risk ? R.drawable.overlay_compact_risk : R.drawable.overlay_compact_normal);
        ImageView compactIcon = root.findViewById(R.id.overlay_compact_icon);
        compactIcon.setImageResource(iconRes);
        if (risk) {
            compactIcon.clearColorFilter();
        } else {
            compactIcon.setColorFilter(dark ? 0xB8FFFFFF : 0xFF5C5C66);
        }
        TextView compactText = root.findViewById(R.id.overlay_compact_text);
        compactText.setText(OverlayPresentation.compactText(result));
        compactText.setTextColor(risk ? 0xFFFFFFFF : (dark ? 0xFFF5F5F7 : 0xFF1A1A1E));

        View fullInner = root.findViewById(R.id.overlay_full_inner);
        fullInner.setBackgroundResource(risk ? R.drawable.overlay_pill_risk : R.drawable.overlay_pill_normal);
        ((TextView) root.findViewById(R.id.overlay_title)).setText(OverlayPresentation.title(result));
        ImageView fullIcon = root.findViewById(R.id.overlay_icon);
        fullIcon.setImageResource(iconRes);
        if (risk) {
            fullIcon.clearColorFilter();
        } else {
            fullIcon.setColorFilter(0xD1FFFFFF);
        }
        ((TextView) root.findViewById(R.id.overlay_detail)).setText(OverlayPresentation.detail(result));
    }

    private static int iconDrawableRes(int iconKind) {
        switch (iconKind) {
            case OverlayPresentation.ICON_ALERT:
                return R.drawable.overlay_icon_alert;
            case OverlayPresentation.ICON_CHECK:
                return R.drawable.overlay_icon_check;
            case OverlayPresentation.ICON_GLOBE:
                return R.drawable.overlay_icon_globe;
            default:
                return R.drawable.overlay_icon_pin;
        }
    }

    static boolean isRisk(DecisionResult result) {
        return OverlayPresentation.isRisk(result);
    }

    static String overlayTitle(DecisionResult result) {
        return OverlayPresentation.title(result);
    }

    static String overlayDetail(DecisionResult result) {
        return OverlayPresentation.detail(result);
    }

    private static int overlayWindowType() {
        if (Build.VERSION.SDK_INT >= 26) {
            return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        }
        return WindowManager.LayoutParams.TYPE_PHONE;
    }

    private static boolean hasPhoneStatePermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean isDeviceLocked(Context context) {
        KeyguardManager manager = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return manager != null && manager.isKeyguardLocked();
    }

    static int currentCallState(Context context) {
        Integer simulatedState = SimulatedCallState.current();
        if (simulatedState != null) {
            return simulatedState;
        }
        TelephonyManager manager = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
        if (manager == null) {
            return TelephonyManager.CALL_STATE_IDLE;
        }
        try {
            return manager.getCallState();
        } catch (SecurityException exception) {
            DiagnosticsLog.warn("Cannot read call state: " + exception.getMessage());
            return TelephonyManager.CALL_STATE_IDLE;
        }
    }

    static String callStateText(int state) {
        if (state == TelephonyManager.CALL_STATE_RINGING) {
            return "RINGING";
        }
        if (state == TelephonyManager.CALL_STATE_OFFHOOK) {
            return "OFFHOOK";
        }
        if (state == TelephonyManager.CALL_STATE_IDLE) {
            return "IDLE";
        }
        return "UNKNOWN";
    }

    private static int screenWidth(Context context) {
        return context.getResources().getDisplayMetrics().widthPixels;
    }

    private static int screenHeight(Context context) {
        return context.getResources().getDisplayMetrics().heightPixels;
    }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
