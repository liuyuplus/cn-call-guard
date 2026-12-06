package app.cncallguard;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.telephony.TelephonyManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

public class IncomingCallActivity extends Activity {
    private static final float TOP_STATUS_CENTER_Y = 0.081f;
    private static final float CALLER_TOP_Y = 0.162f;
    private static final float LOCATION_TOP_Y = 0.246f;
    private static final float RISK_CARD_TOP_Y = 0.390f;
    private static final float LAST_CALL_TOP_Y = 0.630f;
    private static final float ASSISTANT_TOP_Y = 0.724f;
    private static final float ACTION_CENTER_X_FRACTION = 0.219f;
    private static final float ACTION_CENTER_Y_FRACTION = 0.858f;
    private static final float MESSAGE_TOP_Y = 0.940f;

    private static final int RISK_CARD_HEIGHT_DP = 150;
    private static final int ACTION_SLOT_DP = 172;
    private static final int ACTION_KNOB_DP = 84;
    private static final int ACTION_TRIGGER_DP = 132;

    private static WeakReference<IncomingCallActivity> visibleActivity = new WeakReference<>(null);

    private FrameLayout simFrame;
    private ImageView simOneIcon;
    private SimCardIconView simTwoIcon;
    private TextView simLabelValue;
    private TextView callerValue;
    private TextView locationValue;
    private RiskCardView riskCardValue;
    private TextView statusValue;
    private TextView recordAction;
    private TextView assistantValue;
    private LinearLayout sendMessageContainer;
    private FrameLayout actionDock;
    private DragFieldOverlay dragFieldOverlay;
    private DragCallButton answerAction;
    private DragCallButton rejectAction;

    static void finishIfShowing() {
        IncomingCallActivity activity = visibleActivity.get();
        if (activity != null) {
            activity.finish();
        }
    }

    static void refreshIfShowing() {
        IncomingCallActivity activity = visibleActivity.get();
        if (activity != null) {
            activity.refreshDecision();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        visibleActivity = new WeakReference<>(this);
        configureWindow();
        setContentView(createContent());
        refreshDecision();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!shouldKeepShowing()) {
            NotificationHelper.cancelIncomingCall(this);
            finish();
            return;
        }
        refreshDecision();
    }

    @Override
    protected void onDestroy() {
        if (visibleActivity.get() == this) {
            visibleActivity = new WeakReference<>(null);
        }
        super.onDestroy();
    }

    private void configureWindow() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 28) {
            window.getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
    }

    private View createContent() {
        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.addView(new CallBackgroundView(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        root.addView(statusRow(), positionedWrap(
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(TOP_STATUS_CENTER_Y) - dp(18)
        ));

        callerValue = text("未知号码", 53, 0xFFFFFFFF, Typeface.BOLD);
        callerValue.setGravity(Gravity.CENTER);
        callerValue.setSingleLine(true);
        if (Build.VERSION.SDK_INT >= 26) {
            callerValue.setAutoSizeTextTypeUniformWithConfiguration(
                    31,
                    55,
                    1,
                    TypedValue.COMPLEX_UNIT_SP
            );
        }
        root.addView(callerValue, positioned(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(CALLER_TOP_Y)
        ));

        locationValue = text("", 21, 0xE8FFFFFF, Typeface.NORMAL);
        locationValue.setGravity(Gravity.CENTER);
        locationValue.setSingleLine(true);
        root.addView(locationValue, positioned(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
                ,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(LOCATION_TOP_Y)
        ));

        riskCardValue = new RiskCardView(this);
        FrameLayout.LayoutParams cardParams = positioned(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(RISK_CARD_HEIGHT_DP),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(RISK_CARD_TOP_Y)
        );
        cardParams.setMargins(dp(30), cardParams.topMargin, dp(30), 0);
        root.addView(riskCardValue, cardParams);

        TextView lastCallValue = text("☎\n您拒绝了上次通话：12:49", 18, 0xF4FFFFFF, Typeface.BOLD);
        lastCallValue.setGravity(Gravity.CENTER);
        lastCallValue.setLineSpacing(dp(10), 1f);
        root.addView(lastCallValue, positioned(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(LAST_CALL_TOP_Y)
        ));

        assistantValue = text("✦  通话助手", 21, 0xF6FFFFFF, Typeface.BOLD);
        assistantValue.setGravity(Gravity.CENTER);
        assistantValue.setPadding(dp(31), 0, dp(31), 0);
        assistantValue.setBackground(roundRect(0x43FFFFFF, 999));
        root.addView(assistantValue, positioned(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(46),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(ASSISTANT_TOP_Y)
        ));

        recordAction = text("●  通话录音", 15, 0xF4FFFFFF, Typeface.BOLD);
        recordAction.setGravity(Gravity.CENTER);
        recordAction.setPadding(dp(18), 0, dp(18), 0);
        recordAction.setBackground(strokeRoundRect(0x22FFFFFF, 0x40FFFFFF, 999, 1));
        recordAction.setOnClickListener(v -> CallGuardInCallService.toggleRecording(this));
        recordAction.setVisibility(View.GONE);
        root.addView(recordAction, positioned(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(38),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(ASSISTANT_TOP_Y)
        ));

        dragFieldOverlay = new DragFieldOverlay(this);
        dragFieldOverlay.setVisibility(View.GONE);
        root.addView(dragFieldOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        actionDock = new FrameLayout(this);
        actionDock.setClipChildren(false);
        actionDock.setClipToPadding(false);
        root.addView(actionDock, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        answerAction = new DragCallButton(this, true, () -> CallGuardInCallService.answer(this));
        rejectAction = new DragCallButton(this, false, () -> CallGuardInCallService.reject(this));
        actionDock.addView(answerAction, actionParams(true));
        actionDock.addView(rejectAction, actionParams(false));

        sendMessageContainer = sendMessageRow();
        root.addView(sendMessageContainer, positioned(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                0,
                yFromFraction(MESSAGE_TOP_Y)
        ));

        return root;
    }

    private LinearLayout statusRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);

        simFrame = new FrameLayout(this);
        simOneIcon = new ImageView(this);
        simOneIcon.setImageResource(R.drawable.oneui_contact_card);
        simOneIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        simFrame.addView(simOneIcon, new FrameLayout.LayoutParams(dp(31), dp(31), Gravity.CENTER));

        simTwoIcon = new SimCardIconView(this);
        simTwoIcon.setVisibility(View.GONE);
        simFrame.addView(simTwoIcon, new FrameLayout.LayoutParams(dp(31), dp(31), Gravity.CENTER));

        LinearLayout.LayoutParams simFrameParams = new LinearLayout.LayoutParams(dp(35), dp(35));
        simFrameParams.setMargins(0, 0, dp(7), 0);
        row.addView(simFrame, simFrameParams);

        simLabelValue = text("卡1", 13, 0xEFFFFFFF, Typeface.BOLD);
        simLabelValue.setGravity(Gravity.CENTER);
        simLabelValue.setPadding(dp(7), 0, dp(7), 0);
        simLabelValue.setBackground(roundRect(0x22FFFFFF, 999));
        LinearLayout.LayoutParams simLabelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(24)
        );
        simLabelParams.setMargins(0, 0, dp(8), 0);
        row.addView(simLabelValue, simLabelParams);

        TextView hd = text("HD", 16, 0xFFFFFFFF, Typeface.BOLD);
        hd.setGravity(Gravity.CENTER);
        hd.setBackground(strokeRoundRect(0x00FFFFFF, 0xFFFFFFFF, 8, 2));
        LinearLayout.LayoutParams hdParams = new LinearLayout.LayoutParams(dp(42), dp(30));
        hdParams.setMargins(0, 0, dp(11), 0);
        row.addView(hd, hdParams);

        statusValue = text("来电", 27, 0xFFFFFFFF, Typeface.NORMAL);
        row.addView(statusValue);
        return row;
    }

    private FrameLayout.LayoutParams actionParams(boolean start) {
        int centerX = Math.round(screenWidth() * ACTION_CENTER_X_FRACTION);
        int sideMargin = Math.max(0, centerX - dp(ACTION_SLOT_DP / 2));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(ACTION_SLOT_DP),
                dp(ACTION_SLOT_DP),
                Gravity.TOP | (start ? Gravity.START : Gravity.END)
        );
        params.topMargin = yFromFraction(ACTION_CENTER_Y_FRACTION) - dp(ACTION_SLOT_DP / 2);
        if (start) {
            params.leftMargin = sideMargin;
        } else {
            params.rightMargin = sideMargin;
        }
        return params;
    }

    private LinearLayout sendMessageRow() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setOnClickListener(v -> CallGuardInCallService.openMessage(this));

        View handle = new View(this);
        handle.setBackground(roundRect(0xE6FFFFFF, 999));
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(70), dp(5));
        handleParams.setMargins(0, 0, 0, dp(17));
        column.addView(handle, handleParams);

        TextView label = text("发送信息", 19, 0xFFFFFFFF, Typeface.BOLD);
        label.setGravity(Gravity.CENTER);
        column.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return column;
    }

    private void refreshDecision() {
        DecisionResult result = CallGuardInCallService.currentDecision(this);
        if (callerValue == null || result == null) {
            return;
        }
        boolean ongoing = isOngoingCall();
        callerValue.setText(primaryCallerText(result));
        locationValue.setText(ongoing ? "通话中" : secondaryCallerText(result));
        if (riskCardValue != null) {
            riskCardValue.setDecision(result, ongoing);
        }
        updateSimStatus(CallGuardInCallService.currentSimInfo(this));
        if (statusValue != null) {
            statusValue.setText(ongoing ? "通话中" : "来电");
        }
        if (answerAction != null) {
            answerAction.setVisibility(ongoing ? View.GONE : View.VISIBLE);
        }
        if (rejectAction != null) {
            setRejectCentered(ongoing);
        }
        if (recordAction != null) {
            recordAction.setVisibility(ongoing ? View.VISIBLE : View.GONE);
        }
        if (assistantValue != null) {
            assistantValue.setVisibility(ongoing ? View.GONE : View.VISIBLE);
        }
        if (sendMessageContainer != null) {
            sendMessageContainer.setVisibility(ongoing ? View.GONE : View.VISIBLE);
        }
    }

    private void updateSimStatus(CallGuardInCallService.SimInfo info) {
        if (info == null) {
            info = CallGuardInCallService.SimInfo.unknown();
        }
        boolean simTwo = info.slot == 2;
        boolean showSim = info.slot == 1 || info.slot == 2;
        if (simFrame != null) {
            simFrame.setVisibility(showSim ? View.VISIBLE : View.GONE);
        }
        if (simOneIcon != null) {
            simOneIcon.setVisibility(showSim && !simTwo ? View.VISIBLE : View.GONE);
        }
        if (simTwoIcon != null) {
            simTwoIcon.setVisibility(simTwo ? View.VISIBLE : View.GONE);
        }
        if (simLabelValue != null) {
            String label = simLabelText(info);
            simLabelValue.setText(label);
            simLabelValue.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private String simLabelText(CallGuardInCallService.SimInfo info) {
        if (info.slot == 2) {
            return "卡2";
        }
        if (info.slot == 1) {
            return "卡1";
        }
        String label = info.label == null ? "" : info.label.trim();
        if (label.contains("2")) {
            return "卡2";
        }
        if (label.contains("1")) {
            return "卡1";
        }
        return "";
    }

    private void setRejectCentered(boolean centered) {
        if (actionDock == null || rejectAction == null) {
            return;
        }
        rejectAction.resetDragState();
        FrameLayout.LayoutParams params = centered ? centeredActionParams() : actionParams(false);
        rejectAction.setLayoutParams(params);
    }

    private FrameLayout.LayoutParams centeredActionParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(ACTION_SLOT_DP),
                dp(ACTION_SLOT_DP),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        params.topMargin = yFromFraction(ACTION_CENTER_Y_FRACTION) - dp(ACTION_SLOT_DP / 2);
        return params;
    }

    private boolean shouldKeepShowing() {
        if (CallGuardInCallService.hasLiveCall()) {
            return true;
        }
        if (isPhoneRinging()) {
            return true;
        }
        return AppSettings.activeCallResult(this) != null;
    }

    private boolean isOngoingCall() {
        return CallGuardInCallService.hasLiveCall() && !CallGuardInCallService.hasIncomingCall();
    }

    @SuppressWarnings("deprecation")
    private boolean isPhoneRinging() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        TelephonyManager telephonyManager = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        if (telephonyManager == null) {
            return false;
        }
        try {
            return telephonyManager.getCallState() == TelephonyManager.CALL_STATE_RINGING;
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Read phone state failed in incoming UI: " + exception.getMessage());
            return false;
        }
    }

    private String primaryCallerText(DecisionResult result) {
        String number = result.displayNumber();
        if (number == null || number.trim().isEmpty()) {
            return "未知号码";
        }
        return number;
    }

    private String secondaryCallerText(DecisionResult result) {
        String label = result.label == null ? "" : result.label.trim();
        if (label.isEmpty()) {
            return "来源未知";
        }
        if (result.confidence > 0 && OverlayWindowController.isRisk(result)) {
            return label + " · 可信度 " + result.confidence + "%";
        }
        return label;
    }

    private String warningText(DecisionResult result) {
        String reason = result.reason == null ? "" : result.reason;
        reason = reason.replace("，当前默认策略为仅提示", "");
        reason = reason.replace("，仅展示不拦截", "");
        if (reason.trim().isEmpty()) {
            reason = "仅提示，不接管系统通话记录";
        }
        String prefix = OverlayWindowController.isRisk(result) ? "【风险提示】" : "【来源提示】";
        return prefix + " " + ensureChinesePeriod(reason.trim());
    }

    private String warningDetailText(DecisionResult result) {
        String reason = result.reason == null ? "" : result.reason.trim();
        reason = reason.replace("，当前默认策略为仅提示", "");
        reason = reason.replace("，仅展示不拦截", "");
        reason = reason.replace("。", "");
        if (reason.isEmpty()) {
            return OverlayWindowController.isRisk(result) ? "建议谨慎接听" : "已识别号码来源";
        }
        return reason;
    }

    private String ensureChinesePeriod(String value) {
        if (value.endsWith("。") || value.endsWith("！") || value.endsWith("？")) {
            return value;
        }
        return value + "。";
    }

    private View spacer(int dp) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, dp(dp)));
        return view;
    }

    private TextView text(String value, int sp, int argb, int typefaceStyle) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color(argb));
        view.setTypeface(Typeface.DEFAULT, typefaceStyle);
        view.setIncludeFontPadding(true);
        return view;
    }

    private GradientDrawable roundRect(int argb, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(argb));
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private GradientDrawable strokeRoundRect(int fill, int stroke, int radiusDp, int strokeDp) {
        GradientDrawable drawable = roundRect(fill, radiusDp);
        drawable.setStroke(dp(strokeDp), color(stroke));
        return drawable;
    }

    private FrameLayout.LayoutParams positioned(int width, int height, int gravity, int left, int top) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, gravity);
        params.leftMargin = left;
        params.topMargin = top;
        return params;
    }

    private FrameLayout.LayoutParams positionedWrap(int gravity, int left, int top) {
        return positioned(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                gravity,
                left,
                top
        );
    }

    private int yFromFraction(float fraction) {
        return Math.round(screenHeight() * fraction);
    }

    private int screenWidth() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenHeight() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }

    private int color(int argb) {
        return Color.argb(
                (argb >> 24) & 0xFF,
                (argb >> 16) & 0xFF,
                (argb >> 8) & 0xFF,
                argb & 0xFF
        );
    }

    private static final class CallBackgroundView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CallBackgroundView(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            paint.setShader(new LinearGradient(
                    0,
                    0,
                    w,
                    h,
                    new int[]{0xFF080912, 0xFF17162F, 0xFF69789D, 0xFFBBA98A},
                    new float[]{0f, 0.36f, 0.73f, 1f},
                    Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, w, h, paint);

            paint.setShader(new RadialGradient(
                    w * 0.82f,
                    h * 0.23f,
                    w * 0.74f,
                    new int[]{0x83411868, 0x00411968},
                    null,
                    Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(w * 0.82f, h * 0.23f, w * 0.74f, paint);

            paint.setShader(new RadialGradient(
                    w * 0.90f,
                    h * 0.70f,
                    w * 0.64f,
                    new int[]{0x94C8894C, 0x00C8894C},
                    null,
                    Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(w * 0.90f, h * 0.70f, w * 0.64f, paint);
            paint.setShader(null);
        }
    }

    private final class RiskCardView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private DecisionResult result;
        private boolean ongoing;

        RiskCardView(Context context) {
            super(context);
            setContentDescription("来电风险提示");
        }

        void setDecision(DecisionResult result, boolean ongoing) {
            this.result = result;
            this.ongoing = ongoing;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();

            rect.set(0, 0, w, h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color(0x54F3F2F8));
            canvas.drawRoundRect(rect, dp(34), dp(34), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(color(0x4CFFFFFF));
            canvas.drawRoundRect(rect, dp(34), dp(34), paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextSize(sp(13));
            paint.setColor(color(0xF0FFFFFF));
            canvas.drawText("C  CN Call Guard", dp(19), dp(43), paint);

            rect.set(w - dp(158), dp(25), w - dp(22), dp(64));
            paint.setColor(color(0x26FFFFFF));
            canvas.drawRoundRect(rect, dp(22), dp(22), paint);
            paint.setTextSize(sp(14));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(color(0xF2FFFFFF));
            canvas.drawText(ongoing ? "通话中" : "仅提示", rect.centerX(), dp(51), paint);
            paint.setTextAlign(Paint.Align.LEFT);

            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextSize(sp(25));
            paint.setColor(color(0xFFFFFFFF));
            canvas.drawText(cardTitle(), dp(19), dp(99), paint);

            paint.setColor(color(0xFFFF9652));
            canvas.drawCircle(dp(24), dp(126), dp(4), paint);
            paint.setTextSize(sp(15));
            paint.setColor(color(0xD8FFFFFF));
            canvas.drawText(cardDetail(), dp(38), dp(132), paint);
        }

        private String cardTitle() {
            if (ongoing) {
                return "通话已接通";
            }
            if (result == null) {
                return "来源未知";
            }
            String value = secondaryCallerText(result);
            if (value == null || value.trim().isEmpty()) {
                return "来源未知";
            }
            return value;
        }

        private String cardDetail() {
            if (ongoing) {
                return "可使用通话录音入口";
            }
            if (result == null) {
                return "等待号码识别结果";
            }
            return warningDetailText(result);
        }
    }

    private final class DragCallButton extends FrameLayout {
        private final boolean answer;
        private final Runnable action;
        private final DecelerateInterpolator decelerate = new DecelerateInterpolator();
        private final ImageView knob;
        private float startRawX;
        private float startRawY;
        private boolean dragging;
        private boolean triggered;

        DragCallButton(Context context, boolean answer, Runnable action) {
            super(context);
            this.answer = answer;
            this.action = action;
            setClickable(true);
            setFocusable(true);
            setContentDescription(answer ? "向外拖动接听" : "向外拖动挂断");
            setClipChildren(false);
            setClipToPadding(false);

            knob = new ImageView(context);
            knob.setScaleType(ImageView.ScaleType.FIT_CENTER);
            knob.setImageResource(answer
                    ? R.drawable.oneui_call_accept_plain
                    : R.drawable.oneui_call_reject_plain);
            addView(knob, new FrameLayout.LayoutParams(
                    dp(ACTION_KNOB_DP),
                    dp(ACTION_KNOB_DP),
                    Gravity.CENTER
            ));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (triggered) {
                return true;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startRawX = event.getRawX();
                    startRawY = event.getRawY();
                    dragging = true;
                    knob.animate().cancel();
                    beginActionDrag(this);
                    knob.animate()
                            .scaleX(1.025f)
                            .scaleY(1.025f)
                            .setDuration(90)
                            .setInterpolator(decelerate)
                            .start();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        return true;
                    }
                    updateDrag(event.getRawX() - startRawX, event.getRawY() - startRawY);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!dragging) {
                        return true;
                    }
                    dragging = false;
                    float dx = event.getRawX() - startRawX;
                    float dy = event.getRawY() - startRawY;
                    float distance = (float) Math.hypot(dx, dy);
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && distance >= dp(ACTION_TRIGGER_DP)) {
                        triggerAction();
                    } else {
                        animateHome();
                    }
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }

        private void updateDrag(float dx, float dy) {
            float distance = (float) Math.hypot(dx, dy);
            float progress = Math.min(1f, distance / dp(ACTION_TRIGGER_DP));
            float clampedDistance = Math.min(dp(ACTION_TRIGGER_DP), distance);
            float unitX = distance == 0f ? 0f : dx / distance;
            float unitY = distance == 0f ? 0f : dy / distance;
            knob.setTranslationX(unitX * clampedDistance);
            knob.setTranslationY(unitY * clampedDistance);
            knob.setScaleX(1.025f + progress * 0.035f);
            knob.setScaleY(1.025f + progress * 0.035f);
            updateActionDrag(this, progress);
            if (progress >= 1f && !triggered) {
                triggerAction();
            }
        }

        private void animateHome() {
            knob.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(170)
                    .setInterpolator(decelerate)
                    .withEndAction(() -> endActionDrag(this, false))
                    .start();
        }

        private void triggerAction() {
            triggered = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            updateActionDrag(this, 1f);
            knob.animate()
                    .scaleX(1.08f)
                    .scaleY(1.08f)
                    .alpha(0f)
                    .setDuration(120)
                    .setInterpolator(decelerate)
                    .withEndAction(() -> {
                        endActionDrag(this, false);
                        action.run();
                    })
                    .start();
        }

        void resetDragState() {
            triggered = false;
            dragging = false;
            knob.animate().cancel();
            knob.setTranslationX(0f);
            knob.setTranslationY(0f);
            knob.setScaleX(1f);
            knob.setScaleY(1f);
            knob.setAlpha(1f);
        }
    }

    private void beginActionDrag(DragCallButton active) {
        setDragChrome(active, 0f);
    }

    private void updateActionDrag(DragCallButton active, float progress) {
        setDragChrome(active, progress);
    }

    private void endActionDrag(DragCallButton active, boolean keepOverlay) {
        if (!keepOverlay && dragFieldOverlay != null) {
            dragFieldOverlay.hide();
        }
        if (answerAction != null) {
            answerAction.setAlpha(1f);
        }
        if (rejectAction != null) {
            rejectAction.setAlpha(1f);
        }
        if (assistantValue != null) {
            assistantValue.setAlpha(1f);
        }
        if (sendMessageContainer != null) {
            sendMessageContainer.setAlpha(1f);
        }
    }

    private void setDragChrome(DragCallButton active, float progress) {
        if (dragFieldOverlay != null) {
            float[] center = centerInOverlay(active);
            dragFieldOverlay.showAt(center[0], center[1], progress);
        }
        DragCallButton passive = active == answerAction ? rejectAction : answerAction;
        if (passive != null) {
            passive.setAlpha(0.34f);
        }
        active.setAlpha(1f);
        float faded = progress < 0.08f ? 0.52f : 0.22f;
        if (assistantValue != null) {
            assistantValue.setAlpha(faded);
        }
        if (sendMessageContainer != null) {
            sendMessageContainer.setAlpha(faded);
        }
    }

    private float[] centerInOverlay(View view) {
        if (dragFieldOverlay == null) {
            return new float[]{view.getX() + view.getWidth() / 2f, view.getY() + view.getHeight() / 2f};
        }
        int[] viewLocation = new int[2];
        int[] overlayLocation = new int[2];
        view.getLocationInWindow(viewLocation);
        dragFieldOverlay.getLocationInWindow(overlayLocation);
        return new float[]{
                viewLocation[0] - overlayLocation[0] + view.getWidth() / 2f,
                viewLocation[1] - overlayLocation[1] + view.getHeight() / 2f
        };
    }

    private final class DragFieldOverlay extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float centerX;
        private float centerY;
        private float progress;

        DragFieldOverlay(Context context) {
            super(context);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setClickable(false);
        }

        void showAt(float centerX, float centerY, float progress) {
            this.centerX = centerX;
            this.centerY = centerY;
            this.progress = Math.max(0f, Math.min(1f, progress));
            setVisibility(View.VISIBLE);
            invalidate();
        }

        void hide() {
            setVisibility(View.GONE);
            progress = 0f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (getVisibility() != View.VISIBLE) {
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color(progress < 0.08f ? 0x42D9E0EF : 0x56D9E0EF));
            canvas.drawRect(0, getHeight() * 0.56f, getWidth(), getHeight(), paint);

            float outerRadius = getWidth() * (0.41f + progress * 0.07f);
            paint.setColor(color(0x64F0F2FA));
            canvas.drawCircle(centerX, centerY, outerRadius, paint);

            if (progress > 0.12f) {
                float innerProgress = Math.min(1f, (progress - 0.12f) / 0.88f);
                float innerRadius = outerRadius * (0.58f + innerProgress * 0.10f);
                paint.setColor(color(0x6E2B2B2F));
                canvas.drawCircle(centerX, centerY, innerRadius, paint);
            }

            if (progress > 0.72f) {
                float strokeProgress = (progress - 0.72f) / 0.28f;
                float stroke = dp(26) - dp(8) * strokeProgress;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setColor(color(0xA8EEF1FA));
                canvas.drawCircle(centerX, centerY, outerRadius - stroke / 2f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    private final class SimCardIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        SimCardIconView(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            path.reset();
            float r = Math.min(w, h) * 0.18f;
            float cut = Math.min(w, h) * 0.28f;
            path.moveTo(r, 0);
            path.lineTo(w - cut, 0);
            path.lineTo(w, cut);
            path.lineTo(w, h - r);
            path.quadTo(w, h, w - r, h);
            path.lineTo(r, h);
            path.quadTo(0, h, 0, h - r);
            path.lineTo(0, r);
            path.quadTo(0, 0, r, 0);
            path.close();
            paint.setShader(new LinearGradient(0, 0, w, h, 0xFF8B5CF6, 0xFF6D3BDB, Shader.TileMode.CLAMP));
            canvas.drawPath(path, paint);
            paint.setShader(null);

            paint.setColor(0xFFFFFFFF);
            rect.set(w * 0.34f, h * 0.34f, w * 0.66f, h * 0.66f);
            canvas.drawOval(rect, paint);
        }
    }
}
