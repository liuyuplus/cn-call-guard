package app.cncallguard;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.telephony.TelephonyManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CallOverlayAccessibilityService extends AccessibilityService {
    private static final long WAIT_REFRESH_MS = 40L;
    private static final long VISIBLE_REFRESH_MS = 40L;
    private static final long STEADY_OVERLAY_REFRESH_MS = 180L;
    private static final long UNLOCKED_REFRESH_MS = 500L;
    private static final long UNLOCKED_RINGING_REFRESH_MS = 40L;
    private static final long PLACEMENT_SETTLE_FALLBACK_MS = 1_500L;
    private static final long PLACEMENT_BOUNDS_QUIET_MS = 60L;
    private static final long PLACEMENT_MORPH_QUIET_MS = 80L;
    private static final long IN_CALL_GRACE_MS = 650L;
    private static final long FULLSCREEN_TRANSIENT_GRACE_MS = 280L;
    private static final long RECENT_IN_CALL_MS = 900L;
    private static final long UNLOCKED_CALL_PAGE_GRACE_MS = 350L;
    private static final long RECENT_SYSTEM_TRANSITION_MS = 900L;
    private static final long ABANDON_IDLE_MS = 20_000L;
    private static final long PROBE_TIMEOUT_MS = 12_000L;
    private static final long PROBE_RETRY_MS = 80L;
    private static final long DEBUG_LOG_MS = 2_000L;
    private static final long MISSING_PAGE_DEBUG_MS = 750L;
    private static final long MISSING_PAGE_STATUS_MS = 1_500L;
    private static final int MAX_CALL_PAGE_TEXTS = 80;
    private static final int MAX_CALL_PAGE_NODES = 160;
    private static final int MAX_CALL_PAGE_DEPTH = 8;
    private static final String CALL_PAGE_TEXT_SOURCE = "三星来电页无障碍";
    private static final String SAMSUNG_INCALL_UI = "com.samsung.android.incallui";
    private static final String SAMSUNG_DIALER = "com.samsung.android.dialer";
    private static final String SAMSUNG_TELEPHONY_UI = "com.samsung.android.app.telephonyui";
    private static final String AOSP_INCALL_UI = "com.android.incallui";
    private static final String TELECOM_UI = "com.android.server.telecom";
    private static final String ANDROID_SYSTEM = "android";
    private static final String ANDROID_SYSTEM_UI = "com.android.systemui";
    private static final String SAMSUNG_BIOMETRICS = "com.samsung.android.biometrics.app.setting";
    private static final String[] IDLE_PACKAGES = {
            SAMSUNG_INCALL_UI,
            AOSP_INCALL_UI,
            TELECOM_UI
    };

    private static WeakReference<CallOverlayAccessibilityService> activeService = new WeakReference<>(null);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable = this::refreshOverlay;
    private String activePackage = "";
    private long activePackageUpdatedAtMillis;
    private long activeResultFirstSeenMillis;
    private long lastInCallSeenMillis;
    private long lastSystemTransitionMillis;
    private long lastDebugLogMillis;
    private long lastMissingPageDebugMillis;
    private long lastMissingPageStatusMillis;
    private String lastInCallPackage = "";
    private String lastEnhancedOverlayKey = "";
    private Rect lastPlacementBounds;
    private Rect anchorWindowBounds;
    private Rect anchorBounds;
    private long lastBoundsChangeMillis;
    private long placementUnstableSinceMillis;
    private long fullscreenMissingSinceMillis;
    private long lastInCallPerturbMillis;
    private boolean leftCallPage;
    private boolean confirmedCallPageSeen;
    private boolean reattachedAfterCallPageConfirmed;
    private boolean trackingCall;
    private boolean probingCallPage;
    private long probingStartedAtMillis;
    private Boolean callEventsEnabled;
    private List<AccessibilityWindowInfo> cachedWindows;
    private Map<Integer, String> cachedWindowPackages;
    private String lastLoggedPlacementKey = "";

    static boolean isActive() {
        return activeService.get() != null;
    }

    static void requestRefresh() {
        CallOverlayAccessibilityService service = activeService.get();
        if (service != null) {
            service.scheduleRefresh(0L);
        }
    }

    /**
     * Silently wakes the accessibility service during RINGING when CallScreeningService was
     * skipped by Android (saved contacts), so we can read the displayed number from Samsung's
     * incoming call screen and show attribution without requesting Contacts or Call Log access.
     */
    static void requestCallPageProbe() {
        CallOverlayAccessibilityService service = activeService.get();
        if (service != null) {
            service.handler.post(service::startCallPageProbeOnMain);
        }
    }

    static void cancelCallPageProbe() {
        CallOverlayAccessibilityService service = activeService.get();
        if (service != null) {
            service.handler.post(() -> {
                service.probingCallPage = false;
                service.probingStartedAtMillis = 0L;
            });
        }
    }

    private void startCallPageProbeOnMain() {
        if (AppSettings.activeCallResult(this) != null) {
            scheduleRefresh(0L);
            return;
        }
        probingCallPage = true;
        probingStartedAtMillis = System.currentTimeMillis();
        applyEventSubscription(true);
        DiagnosticsLog.info("Silent call-page probe started for saved-contact ringing");
        scheduleRefresh(0L);
    }

    static boolean lockScreen() {
        CallOverlayAccessibilityService service = activeService.get();
        return service != null
                && service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeService = new WeakReference<>(this);
        callEventsEnabled = null;
        boolean hasActiveCall = AppSettings.activeCallResult(this) != null;
        applyEventSubscription(hasActiveCall);
        AppSettings.saveOverlayStatus(this, "来电页限定服务已启用");
        DiagnosticsLog.info("Call overlay accessibility service connected (idleMode=" + !hasActiveCall + ")");
        if (hasActiveCall) {
            scheduleRefresh(0L);
        }
    }

    /**
     * Dynamically toggles AccessibilityService event scope so idle battery drain stays near zero:
     * - Idle (no active call): listen only to TYPE_WINDOW_STATE_CHANGED on system in-call packages.
     *   Other apps (WeChat, launcher, keyboard, browser, etc.) never dispatch a single event to us.
     * - Active call: expand to all window/content events for instant call-page tracking & home retreat.
     */
    private void applyEventSubscription(boolean activeCall) {
        if (callEventsEnabled != null && callEventsEnabled == activeCall) {
            return;
        }
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) {
            return;
        }
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        if (activeCall) {
            info.packageNames = null;
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    | AccessibilityEvent.TYPE_WINDOWS_CHANGED
                    | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
            info.notificationTimeout = 0L;
        } else {
            info.packageNames = IDLE_PACKAGES;
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
            info.notificationTimeout = 50L;
        }
        setServiceInfo(info);
        callEventsEnabled = activeCall;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        // Fast-path zero-IPC guard when no incoming call is active.
        if (!trackingCall) {
            if (probingCallPage) {
                CharSequence pkg = event.getPackageName();
                int evType = event.getEventType();
                if (pkg != null && isInCallPackage(pkg.toString())
                        && (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        || evType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                        || evType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)) {
                    scheduleRefresh(0L);
                }
                return;
            }
            if (AppSettings.activeCallResult(this) == null) {
                applyEventSubscription(false);
                return;
            }
            trackingCall = true;
            applyEventSubscription(true);
        }
        CharSequence packageName = event.getPackageName();
        String eventPackage = packageName == null ? "" : packageName.toString();
        long now = System.currentTimeMillis();
        int type = event.getEventType();
        if (!eventPackage.isEmpty()) {
            if (trackingCall && !eventPackage.equals(activePackage)) {
                DiagnosticsLog.info("Foreground -> " + eventPackage);
            }
            activePackage = eventPackage;
            activePackageUpdatedAtMillis = now;
            if (isInCallPackage(activePackage)) {
                lastInCallPackage = activePackage;
                if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                    lastInCallPerturbMillis = now;
                    if (trackingCall) {
                        DiagnosticsLog.info("InCallEvent type=" + type + " pkg=" + activePackage);
                    }
                }
            } else if (trackingCall && isSystemTransitionPackage(activePackage)) {
                lastSystemTransitionMillis = now;
            }
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && !trackingCall) {
            return;
        }
        // While Samsung's popup->fullscreen expansion animation is running (~510ms), stay completely
        // silent to avoid saturating SCallUI's main thread with getWindows()/getRoot() Binder IPCs.
        if (OverlayWindowController.isAwaitingFullscreenReveal()) {
            if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                return;
            }
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && isExplicitNonCallPage(eventPackage)
                    && !getPackageName().equals(eventPackage)) {
                OverlayWindowController.cancelPendingFullscreenMorph();
                if (OverlayWindowController.isShowing()) {
                    OverlayWindowController.dismissRetreat();
                }
                scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
            if (OverlayWindowController.fullscreenExpandQuietRemainingMs() > 0L) {
                return;
            }
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                    || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                scheduleRefresh(0L);
            }
            return;
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            String currentPagePackage = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    ? foregroundWindowPackage()
                    : null;
            if (shouldMarkLeftCallPage(type, eventPackage, currentPagePackage)) {
                leftCallPage = true;
                DiagnosticsLog.info("A11y overlay dismissed because active page changed to "
                        + dismissPackageName(eventPackage, currentPagePackage));
                if (OverlayWindowController.isShowing()) {
                    OverlayWindowController.dismissRetreat();
                }
            } else if (trackingCall
                    && type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && OverlayWindowController.isShowingFullscreenCard()
                    && !OverlayWindowController.isMorphingToFullscreen()
                    && isExplicitNonCallPage(currentPagePackage)
                    && !getPackageName().equals(currentPagePackage)
                    && !isOnFullscreenCallPage()) {
                DiagnosticsLog.info("Fullscreen overlay retreating immediately on leave to " + currentPagePackage);
                OverlayWindowController.dismissRetreat();
                invalidatePlacementBaseline();
            }
            scheduleRefresh(0L);
        }
    }

    @Override
    public void onInterrupt() {
        OverlayWindowController.dismiss();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        OverlayWindowController.dismiss();
        if (activeService.get() == this) {
            activeService = new WeakReference<>(null);
        }
        DiagnosticsLog.info("Call overlay accessibility service destroyed");
        super.onDestroy();
    }

    private void scheduleRefresh(long delayMillis) {
        handler.removeCallbacks(refreshRunnable);
        handler.postDelayed(refreshRunnable, delayMillis);
    }

    private void refreshOverlay() {
        // Zero-IPC idle short-circuit: never call getWindows() when no incoming call is active.
        DecisionResult activeResult = AppSettings.activeCallResult(this);
        if (activeResult == null) {
            if (probingCallPage) {
                probeSavedContactCallPage();
                return;
            }
            if (OverlayWindowController.hasAttachedView() || OverlayWindowController.isFullscreenMorphHeld()) {
                OverlayWindowController.dismiss();
            }
            resetCallTracking();
            return;
        }
        probingCallPage = false;
        probingStartedAtMillis = 0L;
        if (!trackingCall) {
            trackingCall = true;
            applyEventSubscription(true);
        }
        // Fast path during Samsung's popup->fullscreen expand animation: zero getWindows()/getRoot()
        // Binder IPCs while the 510ms expansion runs, only checking local call state for hang-up.
        if (OverlayWindowController.isAwaitingFullscreenReveal()) {
            long quietRemaining = OverlayWindowController.fullscreenExpandQuietRemainingMs();
            if (quietRemaining > 0L) {
                int callState = OverlayWindowController.currentCallState(this);
                if (isCallLeaving(callState)) {
                    OverlayWindowController.cancelPendingFullscreenMorph();
                    OverlayWindowController.dismissNow();
                    return;
                }
                scheduleRefresh(quietRemaining);
                return;
            }
        }
        cachedWindows = getWindows();
        cachedWindowPackages = new HashMap<>();
        try {
            refreshOverlayWithSnapshot();
        } finally {
            cachedWindows = null;
            cachedWindowPackages = null;
        }
    }

    private void probeSavedContactCallPage() {
        long now = System.currentTimeMillis();
        int state = OverlayWindowController.currentCallState(this);
        if (state != TelephonyManager.CALL_STATE_RINGING
                || (probingStartedAtMillis > 0L && now - probingStartedAtMillis > PROBE_TIMEOUT_MS)) {
            DiagnosticsLog.info("Silent call-page probe ended without number (state="
                    + OverlayWindowController.callStateText(state) + ")");
            resetCallTracking();
            return;
        }
        cachedWindows = getWindows();
        cachedWindowPackages = new HashMap<>();
        DecisionResult resolved = null;
        try {
            CallPageTextExtractor.Result pageText = CallPageTextExtractor.extract(inCallWindowTexts());
            if (!pageText.numberText.isEmpty()) {
                DecisionResult evaluated = CallDecisionEngine.evaluate(this, pageText.numberText);
                if (evaluated.shouldNotify()) {
                    resolved = evaluated;
                }
            }
            if (resolved != null) {
                probingCallPage = false;
                probingStartedAtMillis = 0L;
                trackingCall = true;
                AppSettings.saveLastDecision(this, resolved);
                AppSettings.saveActiveCallResult(this, resolved);
                DiagnosticsLog.info("Silent call-page probe resolved saved-contact number="
                        + resolved.maskedNumber()
                        + ", label="
                        + resolved.label
                        + ", source="
                        + resolved.source);
                if (PrefixOnlineFallback.isEligibleForLookup(this, resolved)) {
                    final String targetNormalized = resolved.normalizedNumber;
                    PrefixOnlineFallback.lookupAsync(this, resolved.rawNumber, targetNormalized, updated -> {
                        if (updated == null) {
                            return;
                        }
                        AppSettings.saveLastDecision(this, updated);
                        DecisionResult currentActive = AppSettings.activeCallResult(this);
                        if (currentActive != null && targetNormalized.equals(currentActive.normalizedNumber)) {
                            AppSettings.saveActiveCallResult(this, updated);
                            OverlayWindowController.updateActiveOverlayContent(updated, "online prefix fallback");
                        }
                    });
                }
                refreshOverlayWithSnapshot();
                return;
            }
        } finally {
            cachedWindows = null;
            cachedWindowPackages = null;
        }
        scheduleRefresh(PROBE_RETRY_MS);
    }

    private List<AccessibilityWindowInfo> snapshotWindows() {
        return cachedWindows != null ? cachedWindows : getWindows();
    }

    private void refreshOverlayWithSnapshot() {
        DecisionResult result = AppSettings.activeCallResult(this);
        if (result == null) {
            OverlayWindowController.dismiss();
            resetCallTracking();
            return;
        }
        trackingCall = true;

        long now = System.currentTimeMillis();
        if (activeResultFirstSeenMillis == 0L) {
            activeResultFirstSeenMillis = now;
        }

        int state = OverlayWindowController.currentCallState(this);
        boolean locked = OverlayWindowController.isDeviceLocked(this);
        if (OverlayWindowController.isShowingFullscreenCard()
                && !OverlayWindowController.isMorphingToFullscreen()) {
            boolean fullscreenVisible = isOnFullscreenCallPage();
            if (fullscreenVisible) {
                fullscreenMissingSinceMillis = 0L;
            } else {
                // Only morph straight into a compact popup if the user did not swipe away to Launcher / another app.
                // Otherwise retreat the fullscreen card smoothly so it never drags across home-screen icons.
                CallPagePlacement compact = (!locked && !isForegroundAwayFromCall())
                        ? immediateCompactPlacement()
                        : null;
                if (compact != null) {
                    fullscreenMissingSinceMillis = 0L;
                    OverlayWindowController.updateAccessibilityPlacement(compact);
                    scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                    return;
                }
                boolean explicitNonCallCovering = isExplicitNonCallAppCoveringFullscreen();
                if (!OverlayLifecycleGuard.shouldRetreatFullscreenCard(
                        false,
                        isCallLeaving(state),
                        explicitNonCallCovering,
                        fullscreenMissingSinceMillis,
                        now,
                        FULLSCREEN_TRANSIENT_GRACE_MS
                )) {
                    if (fullscreenMissingSinceMillis == 0L) {
                        fullscreenMissingSinceMillis = now;
                    }
                    scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                    return;
                }
                fullscreenMissingSinceMillis = 0L;
                OverlayWindowController.dismissRetreat();
                AppSettings.saveOverlayStatus(this, locked ? "已移除：锁屏来电已收起" : "已移除：已离开来电页");
                DiagnosticsLog.info("Fullscreen card retreated because the call page is no longer in front, locked="
                        + locked + ", explicitApp=" + explicitNonCallCovering + ", windows=" + windowsSummary());
                invalidatePlacementBaseline();
                scheduleRefresh(locked ? VISIBLE_REFRESH_MS : UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
        } else {
            fullscreenMissingSinceMillis = 0L;
        }
        if (OverlayWindowController.isMorphingToFullscreen()) {
            if (isCallLeaving(state) && OverlayWindowController.hasAttachedView()) {
                OverlayWindowController.dismissNow();
                scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
            scheduleRefresh(locked ? VISIBLE_REFRESH_MS : UNLOCKED_RINGING_REFRESH_MS);
            return;
        }
        if (OverlayWindowController.isAwaitingFullscreenReveal()) {
            if (isCallLeaving(state) || !isOnFullscreenCallPage()) {
                OverlayWindowController.cancelPendingFullscreenMorph();
                if (OverlayWindowController.isShowing()) {
                    OverlayWindowController.dismissRetreat();
                }
                scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
            if (OverlayWindowController.shouldWaitForSystemExpand(hasCompactInCallWindow())) {
                scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
            // Reveal directly at the calibrated fullscreen slot without walking InCallActivity's
            // node tree on Frame 0 (fullscreen has no popup location anchor).
            OverlayWindowController.revealFullscreenAfterExpand(CallPagePlacement.fullscreen());
            scheduleRefresh(STEADY_OVERLAY_REFRESH_MS);
            return;
        }
        if (OverlayWindowController.isFullscreenMorphHeld()) {
            if (isCallLeaving(state) && OverlayWindowController.hasAttachedView()) {
                OverlayWindowController.cancelPendingFullscreenMorph();
                OverlayWindowController.dismissNow();
                scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
            if (!isOnFullscreenCallPage()) {
                OverlayWindowController.cancelPendingFullscreenMorph();
            } else {
                scheduleRefresh(locked ? VISIBLE_REFRESH_MS : UNLOCKED_RINGING_REFRESH_MS);
                return;
            }
        }
        CallPageMatch callPage = visibleInCallPackage(now);
        if (callPage.confirmed) {
            lastInCallSeenMillis = now;
            lastInCallPackage = callPage.packageName;
            confirmedCallPageSeen = true;
            leftCallPage = false;
            if (!OverlayWindowController.shouldSkipCallPageText()) {
                result = enhanceResultFromCallPage(result);
            }
        }
        logRefreshState(state, callPage.packageName, locked, now);

        if (!locked) {
            if ((state == TelephonyManager.CALL_STATE_OFFHOOK || state == TelephonyManager.CALL_STATE_IDLE)
                    && (OverlayWindowController.hasAttachedView() || OverlayWindowController.isFullscreenMorphHeld())) {
                OverlayWindowController.cancelPendingFullscreenMorph();
                OverlayWindowController.dismissNow();
                AppSettings.saveOverlayStatus(this, "已移除：电话状态 " + OverlayWindowController.callStateText(state));
                DiagnosticsLog.info("Unlocked overlay dismissed because call state is "
                        + OverlayWindowController.callStateText(state));
            }
            if (state == TelephonyManager.CALL_STATE_IDLE
                    && now - activeResultFirstSeenMillis > ABANDON_IDLE_MS) {
                AppSettings.clearActiveCallResult(this);
                resetCallTracking();
                return;
            }
            boolean keepDuringUnlockedTransition = state == TelephonyManager.CALL_STATE_RINGING
                    && OverlayWindowController.isAccessibilityOverlayShowing()
                    && confirmedCallPageSeen
                    && lastInCallSeenMillis > 0L
                    && now - lastInCallSeenMillis <= UNLOCKED_CALL_PAGE_GRACE_MS;
            if (state == TelephonyManager.CALL_STATE_RINGING
                    && result.shouldNotify()
                    && callPage.confirmed) {
                if (isForegroundAwayFromCall() && currentInCallWindowBounds() == null) {
                    if (OverlayWindowController.isAccessibilityOverlayShowing()
                            && !OverlayWindowController.isMorphingToFullscreen()) {
                        OverlayWindowController.dismissNow();
                        AppSettings.saveOverlayStatus(this, "已移除：已离开来电页");
                        DiagnosticsLog.info("Unlocked overlay dismissed: foreground left call page");
                    }
                    // 来电窗口已经没了才撤下。桌面或其他应用上系统来电卡还在时，
                    // 浮标跟着这个窗口，不能因为前台不是本应用就消失。
                    invalidatePlacementBaseline();
                    scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                    return;
                }
                CallPagePlacement placement = stableCallPagePlacement(now);
                if (placement == null) {
                    if (OverlayWindowController.isFullscreenMorphHeld()) {
                        OverlayWindowController.cancelPendingFullscreenMorph();
                    }
                    if (isForegroundAwayFromCall()
                            && OverlayWindowController.isShowingFullscreenCard()
                            && !OverlayWindowController.isMorphingToFullscreen()) {
                        OverlayWindowController.dismissNow();
                        AppSettings.saveOverlayStatus(this, "已移除：已离开来电页");
                        DiagnosticsLog.info("Unlocked overlay dismissed: fullscreen card was still up after leaving");
                        invalidatePlacementBaseline();
                        scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                        return;
                    }
                    // 窗口几何未稳定（含三星僵尸窗口抖动）：保持现状，
                    // 未显示的不抢显，已显示的不撤下，落定后再处理。
                    scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                    return;
                }
                if (placement.mode == CallPagePlacement.MODE_FULLSCREEN && !isOnFullscreenCallPage()) {
                    // Keep unlocked fullscreen show condition symmetric with the retreat check above
                    // so a covering window never causes a show->retreat strobe loop.
                    scheduleRefresh(UNLOCKED_RINGING_REFRESH_MS);
                    return;
                }
                if (!OverlayWindowController.hasAttachedView()) {
                    OverlayWindowController.showFromAccessibilityService(this, result, placement);
                    reattachedAfterCallPageConfirmed = true;
                    AppSettings.saveOverlayStatus(this, "解锁来电：已在系统电话页请求无障碍悬浮窗 " + result.maskedNumber());
                    DiagnosticsLog.info("Unlocked call page confirmed; accessibility overlay requested for " + result.maskedNumber());
                } else if (OverlayWindowController.isAccessibilityOverlayShowing()) {
                    if (!reattachedAfterCallPageConfirmed) {
                        OverlayWindowController.reattachAccessibilityOverlay(
                                this,
                                result,
                                "unlocked call page confirmed: " + callPage.packageName
                        );
                        reattachedAfterCallPageConfirmed = true;
                    }
                    if (OverlayWindowController.isShowingCompactChip()
                            && placement.mode == CallPagePlacement.MODE_FULLSCREEN) {
                        OverlayWindowController.beginFullscreenExpand(placement);
                    } else {
                        OverlayWindowController.updateAccessibilityPlacement(placement);
                    }
                }
            } else if (state == TelephonyManager.CALL_STATE_RINGING
                    && OverlayWindowController.isAccessibilityOverlayShowing()
                    && !keepDuringUnlockedTransition) {
                OverlayWindowController.dismissNow();
                AppSettings.saveOverlayStatus(this, "已移除：等待系统电话页回到前台");
                DiagnosticsLog.info("Accessibility overlay dismissed until unlocked call page is foreground");
                invalidatePlacementBaseline();
            } else if (state == TelephonyManager.CALL_STATE_RINGING
                    && !callPage.confirmed) {
                invalidatePlacementBaseline();
                logMissingCallPage(state, now);
                if (now - lastMissingPageStatusMillis >= MISSING_PAGE_STATUS_MS) {
                    lastMissingPageStatusMillis = now;
                    AppSettings.saveOverlayStatus(this, "等待系统电话页无障碍悬浮窗：" + result.maskedNumber());
                }
            }
            long nextDelay;
            if (state != TelephonyManager.CALL_STATE_RINGING) {
                nextDelay = UNLOCKED_REFRESH_MS;
            } else if (OverlayWindowController.isAwaitingFullscreenReveal()) {
                long quietRemaining = OverlayWindowController.fullscreenExpandQuietRemainingMs();
                nextDelay = quietRemaining > 0L ? quietRemaining : UNLOCKED_RINGING_REFRESH_MS;
            } else if (OverlayWindowController.isAccessibilityOverlayShowing()
                    && !OverlayWindowController.isMorphingToFullscreen()) {
                // Once settled on screen, rely on AccessibilityEvents for instant 0ms wakeups
                // instead of hammering Binder IPC every 40ms during system animations.
                nextDelay = STEADY_OVERLAY_REFRESH_MS;
            } else {
                nextDelay = UNLOCKED_RINGING_REFRESH_MS;
            }
            scheduleRefresh(nextDelay);
            return;
        }

        boolean holdDuringTransition = shouldHoldDuringTransition(now);
        if (state == TelephonyManager.CALL_STATE_RINGING
                && result.shouldNotify()
                && isOnFullscreenCallPage()) {
            if (!OverlayWindowController.hasAttachedView()) {
                OverlayWindowController.showFromAccessibilityService(this, result);
                if (callPage.confirmed) {
                    reattachedAfterCallPageConfirmed = true;
                }
            } else if (OverlayWindowController.isAccessibilityOverlayShowing()
                    && callPage.confirmed
                    && !reattachedAfterCallPageConfirmed) {
                OverlayWindowController.reattachAccessibilityOverlay(
                        this,
                        result,
                        "call page confirmed: " + callPage.packageName
                );
                reattachedAfterCallPageConfirmed = true;
            }
            scheduleRefresh(OverlayWindowController.isAccessibilityOverlayShowing()
                    ? STEADY_OVERLAY_REFRESH_MS
                    : VISIBLE_REFRESH_MS);
            return;
        }
        if (OverlayWindowController.isMorphingToFullscreen()) {
            if (isCallLeaving(state) && OverlayWindowController.hasAttachedView()) {
                OverlayWindowController.dismissNow();
            }
            scheduleRefresh(OverlayWindowController.isAccessibilityOverlayShowing()
                    ? STEADY_OVERLAY_REFRESH_MS
                    : VISIBLE_REFRESH_MS);
            return;
        }
        if (OverlayWindowController.isShowing()
                && !(holdDuringTransition && isOnFullscreenCallPage())) {
            OverlayWindowController.dismissRetreat();
            AppSettings.saveOverlayStatus(this, "已移除：锁屏来电已收起");
            DiagnosticsLog.info("Locked overlay retreated because the full call page is not in front");
            invalidatePlacementBaseline();
            scheduleRefresh(OverlayWindowController.isAccessibilityOverlayShowing()
                    ? STEADY_OVERLAY_REFRESH_MS
                    : VISIBLE_REFRESH_MS);
            return;
        }

        logMissingCallPage(state, now);
        OverlayWindowController.dismiss();
        if (state == TelephonyManager.CALL_STATE_IDLE && now - activeResultFirstSeenMillis > ABANDON_IDLE_MS) {
            AppSettings.clearActiveCallResult(this);
            resetCallTracking();
            return;
        }
        scheduleRefresh(WAIT_REFRESH_MS);
    }

    private CallPageMatch visibleInCallPackage(long now) {
        return visibleInCallPackageBody(now);
    }

    private boolean isCallLeaving(int state) {
        return state == TelephonyManager.CALL_STATE_OFFHOOK || state == TelephonyManager.CALL_STATE_IDLE;
    }

    private CallPageMatch visibleInCallPackageBody(long now) {
        String foregroundPackage = foregroundWindowPackage();
        if (isInCallPackage(foregroundPackage)) {
            return new CallPageMatch(foregroundPackage, true);
        }
        String anyWindowPackage = anyWindowInCallPackage();
        if (anyWindowPackage != null) {
            return new CallPageMatch(anyWindowPackage, true);
        }
        if (!OverlayWindowController.isDeviceLocked(this)
                && confirmedCallPageSeen
                && isExplicitNonCallPage(foregroundPackage)) {
            if (lastInCallSeenMillis > 0L
                    && now - lastInCallSeenMillis <= UNLOCKED_CALL_PAGE_GRACE_MS) {
                return new CallPageMatch(lastInCallPackage, false);
            }
            leftCallPage = true;
            return CallPageMatch.none();
        }
        if (leftCallPage) {
            return CallPageMatch.none();
        }
        if (recentSystemTransition(now)
                && !lastInCallPackage.isEmpty()
                && now - lastInCallSeenMillis <= RECENT_IN_CALL_MS) {
            return new CallPageMatch(lastInCallPackage, false);
        }
        return CallPageMatch.none();
    }

    private Rect currentInCallWindowBounds() {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return null;
        }
        Rect focusedFull = null;
        Rect anyFull = null;
        Rect focusedCompact = null;
        Rect largestCompact = null;
        int largestArea = 0;
        int candidateCount = 0;
        StringBuilder debug = null;
        boolean foregroundAway = isForegroundAwayFromCall();
        for (AccessibilityWindowInfo window : windows) {
            if (window == null || isOwnAccessibilityOverlay(window)) {
                continue;
            }
            String packageName = rootPackageName(window);
            if (!isInCallPackage(packageName)) {
                continue;
            }
            Rect bounds = new Rect();
            try {
                window.getBoundsInScreen(bounds);
            } catch (RuntimeException exception) {
                continue;
            }
            if (bounds.isEmpty()) {
                continue;
            }
            candidateCount++;
            if (debug == null) {
                debug = new StringBuilder();
            }
            debug.append('[').append(packageName).append(' ').append(bounds)
                    .append(window.isFocused() ? " F" : "")
                    .append(window.isActive() ? " A" : "").append(']');
            // 全屏页上会残留弹窗僵尸窗口，聚焦的全屏窗口优先。
            // 人已经回到桌面时，未聚焦的全屏窗口不能再把大卡留在屏幕上。
            boolean fullScreen = isNearlyFullscreen(bounds);
            boolean engaged = window.isFocused() || (window.isActive() && !foregroundAway);
            if (fullScreen) {
                if (anyFull == null) {
                    anyFull = new Rect(bounds);
                }
                if (focusedFull == null && engaged) {
                    focusedFull = new Rect(bounds);
                }
                continue;
            }
            if (window.isFocused() && focusedCompact == null) {
                focusedCompact = new Rect(bounds);
            }
            int area = bounds.width() * bounds.height();
            if (area > largestArea) {
                largestArea = area;
                largestCompact = new Rect(bounds);
            }
        }
        if (candidateCount > 1 && debug != null) {
            DiagnosticsLog.info("InCall windows: " + debug);
        }
        if (focusedFull != null) {
            return focusedFull;
        }
        if (focusedCompact != null) {
            return focusedCompact;
        }
        if (largestCompact != null) {
            return largestCompact;
        }
        if (anyFull != null && !foregroundAway) {
            return anyFull;
        }
        return null;
    }

    /**
     * Bounds of Samsung's own location line (e.g. "北京市") inside the popup call window,
     * so the chip sits on the same line instead of a height-ratio guess. Cached per window bounds.
     */
    private Rect popupLocationAnchor(Rect windowBounds) {
        if (windowBounds.equals(anchorWindowBounds)) {
            return anchorBounds;
        }
        anchorWindowBounds = new Rect(windowBounds);
        anchorBounds = null;
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return null;
        }
        for (AccessibilityWindowInfo window : windows) {
            if (window == null || isOwnAccessibilityOverlay(window)) {
                continue;
            }
            Rect bounds = new Rect();
            try {
                window.getBoundsInScreen(bounds);
                if (!bounds.equals(windowBounds)) {
                    continue;
                }
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || root.getPackageName() == null
                        || !isInCallPackage(root.getPackageName().toString())) {
                    continue;
                }
                anchorBounds = findLocationNode(root, new int[] {0}, 0);
            } catch (RuntimeException exception) {
                DiagnosticsLog.warn("Popup anchor lookup failed: " + exception.getMessage());
            }
            break;
        }
        DiagnosticsLog.info("Popup location anchor=" + anchorBounds + " window=" + windowBounds);
        return anchorBounds;
    }

    private Rect findLocationNode(AccessibilityNodeInfo node, int[] visits, int depth) {
        if (node == null || depth > MAX_CALL_PAGE_DEPTH || visits[0] >= MAX_CALL_PAGE_NODES) {
            return null;
        }
        visits[0]++;
        try {
            CharSequence text = node.getText();
            if (text != null && node.isVisibleToUser()
                    && CallPageTextExtractor.isLikelyLocationText(text.toString())) {
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                if (!bounds.isEmpty()) {
                    return bounds;
                }
            }
            for (int index = 0; index < node.getChildCount(); index++) {
                Rect found = findLocationNode(node.getChild(index), visits, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        } catch (RuntimeException ignored) {
            // Transient Samsung nodes can vanish mid-traversal.
        }
        return null;
    }

    private boolean isNearlyFullscreen(Rect bounds) {
        return bounds.width() >= screenWidthApprox() * 0.98f
                && bounds.height() >= screenHeightApprox() * 0.9f;
    }

    private boolean isOnFullscreenCallPage() {
        int screenWidth = screenWidthApprox();
        int screenHeight = screenHeightApprox();
        List<OverlayLifecycleGuard.WindowLayer> layers = collectLargeWindowLayers(screenWidth, screenHeight);
        return OverlayLifecycleGuard.isFullscreenCallPageVisible(layers, screenWidth, screenHeight);
    }

    private boolean isExplicitNonCallAppCoveringFullscreen() {
        int screenWidth = screenWidthApprox();
        int screenHeight = screenHeightApprox();
        List<OverlayLifecycleGuard.WindowLayer> layers = collectLargeWindowLayers(screenWidth, screenHeight);
        return OverlayLifecycleGuard.isExplicitNonCallAppCovering(layers, screenWidth, screenHeight);
    }

    private List<OverlayLifecycleGuard.WindowLayer> collectLargeWindowLayers(int screenWidth, int screenHeight) {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null || windows.isEmpty()) {
            return null;
        }
        int minWidth = (int) (Math.max(1, screenWidth) * 0.5f);
        int minHeight = (int) (Math.max(1, screenHeight) * 0.5f);
        ArrayList<OverlayLifecycleGuard.WindowLayer> layers = new ArrayList<>(windows.size());
        for (AccessibilityWindowInfo window : windows) {
            if (window == null) {
                continue;
            }
            Rect bounds = new Rect();
            try {
                window.getBoundsInScreen(bounds);
            } catch (RuntimeException exception) {
                continue;
            }
            if (bounds.width() < minWidth || bounds.height() < minHeight) {
                continue;
            }
            boolean isA11yOverlay = window.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY;
            boolean isOwnOverlay = isOwnAccessibilityOverlay(window);
            boolean isSystemWindow = window.getType() == AccessibilityWindowInfo.TYPE_SYSTEM;
            String pkg = (isA11yOverlay || isOwnOverlay) ? null : rootPackageName(window);
            layers.add(new OverlayLifecycleGuard.WindowLayer(
                    pkg,
                    bounds.width(),
                    bounds.height(),
                    isA11yOverlay,
                    isOwnOverlay,
                    isSystemWindow,
                    window.isFocused()
            ));
        }
        return layers;
    }

    private boolean hasCompactInCallWindow() {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return false;
        }
        for (AccessibilityWindowInfo window : windows) {
            if (window == null || window.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) {
                continue;
            }
            Rect bounds = new Rect();
            try {
                window.getBoundsInScreen(bounds);
            } catch (RuntimeException exception) {
                continue;
            }
            // Filter by geometry before calling getRoot() to avoid cross-process Binder IPC on
            // fullscreen / status / navigation windows.
            if (bounds.isEmpty() || isNearlyFullscreen(bounds) || bounds.height() < statusBarHeightPx() * 2) {
                continue;
            }
            if (isInCallPackage(rootPackageName(window))) {
                return true;
            }
        }
        return false;
    }

    private CallPagePlacement immediateCompactPlacement() {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return null;
        }
        Rect best = null;
        int bestArea = 0;
        for (AccessibilityWindowInfo window : windows) {
            if (window == null || isOwnAccessibilityOverlay(window)) {
                continue;
            }
            if (!isInCallPackage(rootPackageName(window))) {
                continue;
            }
            Rect bounds = new Rect();
            try {
                window.getBoundsInScreen(bounds);
            } catch (RuntimeException exception) {
                continue;
            }
            if (bounds.isEmpty() || isNearlyFullscreen(bounds)) {
                continue;
            }
            int area = bounds.width() * bounds.height();
            if (area > bestArea) {
                bestArea = area;
                best = bounds;
            }
        }
        if (best == null) {
            return null;
        }
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        return CallPagePlacement.from(best, metrics.widthPixels, metrics.heightPixels, metrics.density);
    }

    private int screenWidthApprox() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenHeightApprox() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    private int statusBarHeightPx() {
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            return getResources().getDimensionPixelSize(resId);
        }
        return Math.round(24f * getResources().getDisplayMetrics().density);
    }

    private long placementQuietMs() {
        // 显示中的形变/位置跟随用短静默，让切换紧跟窗口落定；
        // 未显示时在弹窗已越过状态栏落位后，用 60ms 确认不再移动即可原地淡入。
        return OverlayWindowController.isAccessibilityOverlayShowing()
                ? PLACEMENT_MORPH_QUIET_MS
                : PLACEMENT_BOUNDS_QUIET_MS;
    }

    private void invalidatePlacementBaseline() {
        lastPlacementBounds = null;
        lastBoundsChangeMillis = 0L;
        placementUnstableSinceMillis = 0L;
    }

    private CallPagePlacement stableCallPagePlacement(long now) {
        Rect bounds = currentInCallWindowBounds();
        if (bounds == null) {
            lastPlacementBounds = null;
            lastBoundsChangeMillis = 0L;
            placementUnstableSinceMillis = 0L;
            return null;
        }
        if (!bounds.equals(lastPlacementBounds)) {
            lastPlacementBounds = new Rect(bounds);
            lastBoundsChangeMillis = now;
            if (placementUnstableSinceMillis == 0L) {
                placementUnstableSinceMillis = now;
            }
        }
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        boolean nearlyFull = isNearlyFullscreen(bounds);
        if (!nearlyFull) {
            boolean showing = OverlayWindowController.isAccessibilityOverlayShowing();
            boolean entryTimedOut = placementUnstableSinceMillis > 0L
                    && now - placementUnstableSinceMillis >= 700L;
            if (CallPagePlacement.isPopupSlidingIn(
                    bounds,
                    statusBarHeightPx(),
                    metrics.density,
                    showing || entryTimedOut)) {
                // Keep waiting until Samsung's popup finishes sliding below the status bar.
                lastBoundsChangeMillis = now;
                return null;
            }
        }
        boolean quiet = lastBoundsChangeMillis > 0L
                && now - lastBoundsChangeMillis >= placementQuietMs();
        boolean settleFallback = placementUnstableSinceMillis > 0L
                && now - placementUnstableSinceMillis >= PLACEMENT_SETTLE_FALLBACK_MS;
        // 大卡还留在已经离开的桌面上时不等静默，马上改跟小窗或撤下。
        boolean leaveFullscreenNow = isForegroundAwayFromCall()
                && OverlayWindowController.isShowingFullscreenCard();
        // 点开来电弹窗展开全屏时，全屏窗口已获焦点就 0ms 立即交棒，绝不让小胶囊僵在全屏页顶部。
        boolean expandToFullscreenNow = nearlyFull
                && OverlayWindowController.isShowingCompactChip();
        if (!quiet && !settleFallback && !leaveFullscreenNow && !expandToFullscreenNow) {
            return null;
        }
        if (quiet || settleFallback || expandToFullscreenNow) {
            placementUnstableSinceMillis = 0L;
        }
        CallPagePlacement placement = CallPagePlacement.from(
                bounds, metrics.widthPixels, metrics.heightPixels, metrics.density);
        if (placement != null && placement.mode == CallPagePlacement.MODE_POPUP) {
            Rect anchor = popupLocationAnchor(bounds);
            if (anchor != null) {
                placement = placement.alignedToCenterY(anchor.centerY(), metrics.density);
            }
        }
        if (placement != null) {
            String key = placement.mode + "|" + placement.x + "|" + placement.y + "|" + placement.width + "|" + bounds;
            if (!key.equals(lastLoggedPlacementKey)) {
                lastLoggedPlacementKey = key;
                DiagnosticsLog.info(
                        "Placement mode=" + placement.mode
                                + " x=" + placement.x + " y=" + placement.y + " w=" + placement.width
                                + " bounds=" + bounds + " screen=" + metrics.widthPixels + "x" + metrics.heightPixels
                                + (settleFallback ? " fallback=settle" : "")
                );
            }
        } else {
            lastLoggedPlacementKey = "";
            DiagnosticsLog.info("Placement transitional, bounds=" + bounds);
        }
        return placement;
    }

    private boolean isForegroundAwayFromCall() {
        // 用当前聚焦窗口，不用最后一条事件的包名。来电窗口关掉后仍会继续发事件，
        // 包名会粘在 incallui 上，大卡就会在桌面上多停一两秒。
        String focused = foregroundWindowPackage();
        String pkg = focused != null && !focused.isEmpty() ? focused : activePackage;
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        return !isInCallPackage(pkg)
                && !getPackageName().equals(pkg)
                && !isSystemTransitionPackage(pkg);
    }

    private String foregroundWindowPackage() {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return null;
        }
        String activePackage = null;
        for (AccessibilityWindowInfo window : windows) {
            if (window == null
                    || window.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                    || isOwnAccessibilityOverlay(window)) {
                continue;
            }
            String packageName = rootPackageName(window);
            if (window.isFocused() && packageName != null && !packageName.isEmpty()) {
                return packageName;
            }
            if (activePackage == null && window.isActive() && packageName != null && !packageName.isEmpty()) {
                activePackage = packageName;
            }
        }
        return activePackage;
    }

    private boolean isOwnAccessibilityOverlay(AccessibilityWindowInfo window) {
        if (window == null || window.getType() != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) {
            return false;
        }
        String packageName = rootPackageName(window);
        return getPackageName().equals(packageName);
    }

    private String anyWindowInCallPackage() {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return null;
        }
        for (AccessibilityWindowInfo window : windows) {
            String packageName = rootPackageName(window);
            if (isInCallPackage(packageName)) {
                return packageName;
            }
        }
        return null;
    }

    private String rootPackageName(AccessibilityWindowInfo window) {
        if (window == null) {
            return null;
        }
        int windowId = window.getId();
        Map<Integer, String> cache = cachedWindowPackages;
        if (cache != null && cache.containsKey(windowId)) {
            return cache.get(windowId);
        }
        String resolved = null;
        try {
            AccessibilityNodeInfo root = window.getRoot();
            if (root != null) {
                CharSequence packageName = root.getPackageName();
                if (packageName != null) {
                    resolved = packageName.toString();
                }
            }
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Cannot inspect accessibility window: " + exception.getMessage());
        }
        if (cache != null) {
            cache.put(windowId, resolved);
        }
        return resolved;
    }

    private DecisionResult enhanceResultFromCallPage(DecisionResult result) {
        if (!shouldUseCallPageEnhancement(result)) {
            return result;
        }
        CallPageTextExtractor.Result pageText = CallPageTextExtractor.extract(inCallWindowTexts());
        if (pageText.isEmpty() || pageText.key().equals(lastEnhancedOverlayKey)) {
            return result;
        }

        DecisionResult enhanced = decisionFromCallPageText(pageText);
        lastEnhancedOverlayKey = pageText.key();
        if (enhanced == null) {
            return result;
        }

        AppSettings.saveLastDecision(this, enhanced);
        AppSettings.saveActiveCallResult(this, enhanced);
        AppSettings.saveOverlayStatus(this, "来电页文字已识别：" + enhanced.maskedNumber());
        DiagnosticsLog.info("Call page text enhanced result: number="
                + enhanced.maskedNumber()
                + ", source="
                + enhanced.source);
        if (OverlayWindowController.isAccessibilityOverlayShowing()) {
            OverlayWindowController.reattachAccessibilityOverlay(
                    this,
                    enhanced,
                    "call page text enhanced"
            );
            reattachedAfterCallPageConfirmed = true;
        }
        return enhanced;
    }

    private DecisionResult decisionFromCallPageText(CallPageTextExtractor.Result pageText) {
        if (!pageText.numberText.isEmpty()) {
            DecisionResult evaluated = CallDecisionEngine.evaluate(this, pageText.numberText);
            if (evaluated.shouldNotify()) {
                if (isLikelyContactName(pageText.displayText)) {
                    return DecisionResult.notify(
                            evaluated.rawNumber,
                            evaluated.normalizedNumber,
                            contactLabel(pageText.displayText),
                            "三星来电页显示联系人；号码规则：" + evaluated.label + "，仅本机提示",
                            Math.max(45, evaluated.confidence),
                            CALL_PAGE_TEXT_SOURCE
                    );
                }
                return evaluated;
            }
            return DecisionResult.notify(
                    evaluated.rawNumber,
                    evaluated.normalizedNumber,
                    fallbackLabelForPageText(pageText, evaluated),
                    fallbackReasonForPageText(pageText, evaluated),
                    45,
                    CALL_PAGE_TEXT_SOURCE
            );
        }
        if (!pageText.displayText.isEmpty()) {
            return DecisionResult.notify(
                    "",
                    "",
                    displayOnlyLabel(pageText.displayText),
                    "从三星来电页读取来电显示，仅本机提示",
                    45,
                    CALL_PAGE_TEXT_SOURCE
            );
        }
        return null;
    }

    private List<String> inCallWindowTexts() {
        ArrayList<String> texts = new ArrayList<>();
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return texts;
        }
        int[] nodeVisits = {0};
        for (AccessibilityWindowInfo window : windows) {
            if (texts.size() >= MAX_CALL_PAGE_TEXTS || isOwnAccessibilityOverlay(window)) {
                continue;
            }
            try {
                AccessibilityNodeInfo root = window == null ? null : window.getRoot();
                if (root == null) {
                    continue;
                }
                CharSequence packageName = root.getPackageName();
                if (packageName == null || !isInCallPackage(packageName.toString())) {
                    continue;
                }
                collectVisibleText(root, texts, nodeVisits, 0);
            } catch (RuntimeException exception) {
                DiagnosticsLog.warn("Cannot read call page text: " + exception.getMessage());
            }
        }
        return texts;
    }

    private void collectVisibleText(
            AccessibilityNodeInfo node,
            ArrayList<String> texts,
            int[] nodeVisits,
            int depth
    ) {
        if (node == null
                || depth > MAX_CALL_PAGE_DEPTH
                || nodeVisits[0] >= MAX_CALL_PAGE_NODES
                || texts.size() >= MAX_CALL_PAGE_TEXTS) {
            return;
        }
        nodeVisits[0]++;
        try {
            if (node.isVisibleToUser()) {
                addVisibleText(texts, node.getText());
                addVisibleText(texts, node.getContentDescription());
            }
            int childCount = node.getChildCount();
            for (int index = 0; index < childCount; index++) {
                collectVisibleText(node.getChild(index), texts, nodeVisits, depth + 1);
                if (texts.size() >= MAX_CALL_PAGE_TEXTS || nodeVisits[0] >= MAX_CALL_PAGE_NODES) {
                    return;
                }
            }
        } catch (RuntimeException ignored) {
            // Some transient Samsung call-page nodes disappear while being traversed.
        }
    }

    private void addVisibleText(ArrayList<String> texts, CharSequence value) {
        String clean = CallPageTextExtractor.sanitize(value == null ? "" : value.toString());
        if (clean.isEmpty()) {
            return;
        }
        if (clean.length() > 80) {
            clean = clean.substring(0, 80);
        }
        if (!texts.contains(clean)) {
            texts.add(clean);
        }
    }

    private static boolean shouldUseCallPageEnhancement(DecisionResult result) {
        return result != null
                && result.shouldNotify()
                && ("系统号码状态".equals(result.source)
                || containsUnknown(result.label)
                || containsUnknown(result.displayNumber()));
    }

    private static boolean containsUnknown(String value) {
        return value == null
                || value.contains("未知")
                || value.contains("隐藏");
    }

    private static boolean isLikelyContactName(String value) {
        return value != null
                && !value.isEmpty()
                && !CallPageTextExtractor.isLikelyLocationText(value);
    }

    private static String fallbackLabelForPageText(
            CallPageTextExtractor.Result pageText,
            DecisionResult evaluated
    ) {
        if (!pageText.displayText.isEmpty()) {
            return displayOnlyLabel(pageText.displayText);
        }
        if (!evaluated.label.isEmpty()
                && !"大陆手机号".equals(evaluated.label)
                && !"普通号码".equals(evaluated.label)) {
            return evaluated.label;
        }
        return "来电号码：" + evaluated.maskedNumber();
    }

    private static String fallbackReasonForPageText(
            CallPageTextExtractor.Result pageText,
            DecisionResult evaluated
    ) {
        if (!pageText.displayText.isEmpty()) {
            return "三星来电页显示联系人/号码，仅本机提示";
        }
        String reason = evaluated.reason == null || evaluated.reason.isEmpty()
                ? "三星来电页读取到号码"
                : evaluated.reason;
        return reason + "，仅本机提示";
    }

    private static String displayOnlyLabel(String value) {
        if (CallPageTextExtractor.isLikelyLocationText(value)) {
            return value;
        }
        return contactLabel(value);
    }

    private static String contactLabel(String value) {
        return "联系人：" + value;
    }

    private boolean shouldHoldDuringTransition(long now) {
        return OverlayWindowController.isShowing()
                && !leftCallPage
                && lastInCallSeenMillis > 0L
                && now - lastInCallSeenMillis <= IN_CALL_GRACE_MS;
    }

    private boolean recentSystemTransition(long now) {
        return lastSystemTransitionMillis > 0L
                && now - lastSystemTransitionMillis <= RECENT_SYSTEM_TRANSITION_MS;
    }

    private boolean shouldMarkLeftCallPage(int eventType, String eventPackage, String currentPagePackage) {
        if (!trackingCall) {
            return false;
        }
        if (!confirmedCallPageSeen) {
            return false;
        }
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return false;
        }
        if (OverlayWindowController.currentCallState(this) == TelephonyManager.CALL_STATE_RINGING) {
            return false;
        }
        if (OverlayWindowController.isDeviceLocked(this)) {
            return false;
        }
        if (currentPagePackage != null && !currentPagePackage.isEmpty()) {
            return !isInCallPackage(currentPagePackage) && !isSystemTransitionPackage(currentPagePackage);
        }
        if (eventPackage == null || eventPackage.isEmpty()) {
            return false;
        }
        if (getPackageName().equals(eventPackage)) {
            return false;
        }
        return !isInCallPackage(eventPackage) && !isSystemTransitionPackage(eventPackage);
    }

    private boolean isExplicitNonCallPage(String packageName) {
        return packageName != null
                && !packageName.isEmpty()
                && !isInCallPackage(packageName)
                && !isSystemTransitionPackage(packageName);
    }

    private String dismissPackageName(String eventPackage, String currentPagePackage) {
        if (currentPagePackage != null && !currentPagePackage.isEmpty()) {
            return currentPagePackage;
        }
        return eventPackage == null ? "" : eventPackage;
    }

    private void logRefreshState(int state, String inCallPackage, boolean locked, long now) {
        if (now - lastDebugLogMillis < DEBUG_LOG_MS) {
            return;
        }
        lastDebugLogMillis = now;
        DiagnosticsLog.info(
                "A11y overlay refresh: state="
                        + OverlayWindowController.callStateText(state)
                        + ", locked="
                        + locked
                        + ", activePackage="
                        + safe(activePackage)
                        + ", inCallPackage="
                        + safe(inCallPackage)
                        + ", lastInCallAgeMs="
                        + (lastInCallSeenMillis == 0L ? -1 : now - lastInCallSeenMillis)
                        + ", lastInCallPackage="
                        + safe(lastInCallPackage)
                        + ", recentSystemTransition="
                        + recentSystemTransition(now)
                        + ", confirmedCallPageSeen="
                        + confirmedCallPageSeen
                        + ", reattachedAfterCallPageConfirmed="
                        + reattachedAfterCallPageConfirmed
                        + ", leftCallPage="
                        + leftCallPage
                        + ", showing="
                        + OverlayWindowController.isShowing()
        );
    }

    private void logMissingCallPage(int state, long now) {
        if (now - lastMissingPageDebugMillis < MISSING_PAGE_DEBUG_MS) {
            return;
        }
        lastMissingPageDebugMillis = now;
        String foregroundPackage = foregroundWindowPackage();
        boolean locked = OverlayWindowController.isDeviceLocked(this);
        long activePackageAge = activePackageUpdatedAtMillis == 0L ? -1 : now - activePackageUpdatedAtMillis;
        long lastInCallAge = lastInCallSeenMillis == 0L ? -1 : now - lastInCallSeenMillis;
        DiagnosticsLog.info(
                "A11y call page missing: state="
                        + OverlayWindowController.callStateText(state)
                        + ", locked="
                        + locked
                        + ", foreground="
                        + safe(foregroundPackage)
                        + ", activePackage="
                        + safe(activePackage)
                        + ", activePackageAgeMs="
                        + activePackageAge
                        + ", lastInCallAgeMs="
                        + lastInCallAge
                        + ", lastInCallPackage="
                        + safe(lastInCallPackage)
                        + ", confirmedCallPageSeen="
                        + confirmedCallPageSeen
                        + ", leftCallPage="
                        + leftCallPage
                        + ", windows="
                        + windowsSummary()
        );
        if (state == TelephonyManager.CALL_STATE_RINGING
                && !OverlayWindowController.isShowing()
                && now - lastMissingPageStatusMillis >= MISSING_PAGE_STATUS_MS) {
            lastMissingPageStatusMillis = now;
            AppSettings.saveOverlayStatus(this, "等待来电页："
                    + (foregroundPackage == null || foregroundPackage.isEmpty()
                    ? safe(activePackage)
                    : foregroundPackage));
        }
    }

    private static String windowBoundsText(AccessibilityWindowInfo window) {
        if (window == null) {
            return "";
        }
        Rect bounds = new Rect();
        window.getBoundsInScreen(bounds);
        return bounds.toShortString();
    }

    private String windowsSummary() {
        List<AccessibilityWindowInfo> windows = snapshotWindows();
        if (windows == null) {
            return "null";
        }
        if (windows.isEmpty()) {
            return "[]";
        }
        StringBuilder builder = new StringBuilder("[");
        int count = Math.min(windows.size(), 8);
        for (int index = 0; index < count; index++) {
            AccessibilityWindowInfo window = windows.get(index);
            if (index > 0) {
                builder.append("; ");
            }
            builder.append("type=").append(window == null ? -1 : window.getType())
                    .append(",active=").append(window != null && window.isActive())
                    .append(",focused=").append(window != null && window.isFocused())
                    .append(",pkg=").append(safe(rootPackageName(window)))
                    .append(",title=").append(window == null ? "" : safe(String.valueOf(window.getTitle())))
                    .append(",bounds=").append(windowBoundsText(window));
        }
        if (windows.size() > count) {
            builder.append("; +").append(windows.size() - count).append(" more");
        }
        builder.append("]");
        return builder.toString();
    }

    private void resetCallTracking() {
        activeResultFirstSeenMillis = 0L;
        lastInCallSeenMillis = 0L;
        lastSystemTransitionMillis = 0L;
        lastDebugLogMillis = 0L;
        lastMissingPageDebugMillis = 0L;
        lastMissingPageStatusMillis = 0L;
        lastInCallPackage = "";
        lastEnhancedOverlayKey = "";
        lastLoggedPlacementKey = "";
        lastPlacementBounds = null;
        anchorWindowBounds = null;
        anchorBounds = null;
        lastBoundsChangeMillis = 0L;
        placementUnstableSinceMillis = 0L;
        fullscreenMissingSinceMillis = 0L;
        lastInCallPerturbMillis = 0L;
        leftCallPage = false;
        confirmedCallPageSeen = false;
        reattachedAfterCallPageConfirmed = false;
        trackingCall = false;
        probingCallPage = false;
        probingStartedAtMillis = 0L;
        handler.removeCallbacks(refreshRunnable);
        applyEventSubscription(false);
    }

    private static boolean isInCallPackage(String packageName) {
        return OverlayLifecycleGuard.isInCallPackage(packageName);
    }

    private static boolean isSystemTransitionPackage(String packageName) {
        return OverlayLifecycleGuard.isSystemTransitionPackage(packageName);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static final class CallPageMatch {
        final String packageName;
        final boolean confirmed;

        CallPageMatch(String packageName, boolean confirmed) {
            this.packageName = packageName;
            this.confirmed = confirmed;
        }

        static CallPageMatch none() {
            return new CallPageMatch(null, false);
        }
    }
}
