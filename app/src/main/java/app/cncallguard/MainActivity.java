package app.cncallguard;

import android.annotation.SuppressLint;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.telephony.TelephonyManager;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_CALL_SCREENING_ROLE = 10;
    private static final int REQ_POST_NOTIFICATIONS = 11;
    private static final int REQ_READ_PHONE_STATE = 12;
    // Settings guidance names only what to tap on the page we open, using Samsung One UI labels
    // verified on device. Full root paths were truncated by the two-line Toast.

    private TextView dialerValue;
    private TextView roleValue;
    private TextView notificationValue;
    private TextView overlayValue;
    private TextView phoneStateValue;
    private TextView accessibilityValue;
    private TextView batteryValue;
    private TextView modeValue;
    private TextView lastDecisionValue;
    private TextView onlineFallbackValue;
    private Switch onlineFallbackSwitch;

    private static final int STATUS_ITEM_COUNT = 7;
    private LinearLayout rootContainer;
    private LinearLayout statusCard;
    private LinearLayout summaryHeader;
    private Runnable dialogAccountRefresh;
    private ImageView summaryIcon;
    private TextView summaryTitle;
    private TextView summarySubtitle;
    private View summaryChevron;
    private Boolean permissionsExpanded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        NotificationHelper.ensureChannel(this);
        OfflineSeedRepository.warmUp(this);
        setContentView(createContent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        clearStaleIncomingNotification();
        refreshState();
        if (dialogAccountRefresh != null) {
            dialogAccountRefresh.run();
        }
    }

    private View createContent() {
        LinearLayout root = new LinearLayout(this);
        rootContainer = root;
        ScrollView scrollView = OneUi.page(this, root);

        TextView title = text("CN Call Guard", 28, OneUi.textColor(this), Typeface.BOLD);
        title.setPadding(dp(OneUi.ROW_START), dp(40), 0, 0);
        root.addView(title);

        TextView subtitle = text("离线来电识别与骚扰提示", 14, OneUi.textSecondary(this), Typeface.NORMAL);
        subtitle.setPadding(dp(OneUi.ROW_START), dp(4), 0, dp(24));
        root.addView(subtitle);

        // One clean surface card: summary row on top, the seven items unfold inside the same card below it.
        LinearLayout summaryCard = card();
        summaryCard.setPadding(0, 0, 0, 0);
        summaryHeader = new LinearLayout(this);
        summaryHeader.setOrientation(LinearLayout.VERTICAL);
        summaryHeader.setPadding(0, dp(6), 0, dp(6));
        summaryHeader.addView(summaryRow());
        summaryCard.addView(summaryHeader);

        statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setPadding(0, 0, 0, dp(6));
        statusCard.addView(divider());
        dialerValue = hintText("");
        statusCard.addView(hintRow("phone", "系统电话应用", dialerValue, this::openDefaultAppsSettings));
        statusCard.addView(divider());

        roleValue = hintText("");
        statusCard.addView(hintRow("screen", "来电筛选授权", roleValue, this::requestCallScreeningRole));
        statusCard.addView(divider());

        notificationValue = hintText("");
        statusCard.addView(hintRow("bell", "结果通知", notificationValue, this::requestNotificationPermission));
        statusCard.addView(divider());

        overlayValue = hintText("");
        statusCard.addView(hintRow("overlay", "备用普通悬浮窗", overlayValue, this::requestOverlayPermission));
        statusCard.addView(divider());

        phoneStateValue = hintText("");
        statusCard.addView(hintRow("phone2", "电话状态权限", phoneStateValue, this::requestPhoneStatePermission));
        statusCard.addView(divider());

        accessibilityValue = hintText("");
        statusCard.addView(hintRow("target", "来电页限定服务", accessibilityValue, this::requestAccessibilityService));
        statusCard.addView(divider());

        batteryValue = hintText("");
        statusCard.addView(hintRow("policy", "后台不受限制", batteryValue, this::requestBatteryOptimizationWhitelist));
        summaryCard.addView(statusCard);
        root.addView(summaryCard);

        LinearLayout toolsCard = card();
        toolsCard.addView(hintRow("search", "测试号码", hintText("输入号码查看离线判定"), this::showNumberTestDialog));
        toolsCard.addView(divider());
        toolsCard.addView(hintRow("rules", "名单与规则", hintText("编辑黑白名单"), this::openRules));
        root.addView(toolsCard);

        LinearLayout dataCard = card();
        dataCard.addView(hintRow("database", "离线数据库", hintText("种子库已内置"), this::showDatabaseInfo));
        dataCard.addView(divider());
        dataCard.addView(hintRow("check", "设备自检", hintText("检查角色和离线库"), this::openDiagnostics));
        root.addView(dataCard);

        LinearLayout logCard = card();
        lastDecisionValue = hintText("");
        lastDecisionValue.setSingleLine(true);
        lastDecisionValue.setEllipsize(TextUtils.TruncateAt.END);
        logCard.addView(hintRow("history", "最近判定", lastDecisionValue, this::showDecisionLog));
        logCard.addView(divider());
        modeValue = hintText("");
        logCard.addView(hintRow("shield", "默认处理模式", modeValue, null));
        logCard.addView(divider());
        logCard.addView(onlineFallbackRow());
        logCard.addView(divider());
        logCard.addView(hintRow("lock", "隐私模式", hintText("离线优先，补查仅传前 7 位号段"), this::showPrivacyNote));
        root.addView(logCard);

        refreshState();
        return scrollView;
    }

    private void refreshState() {
        int ready = 0;
        if (dialerValue != null) {
            boolean ok = !isDialerRoleHeld();
            setStatus(dialerValue, ok, ok ? "系统负责" : "需切回");
            ready += ok ? 1 : 0;
        }
        if (roleValue != null) {
            boolean ok = isCallScreeningRoleHeld();
            setStatus(roleValue, ok, ok ? "已启用" : "未启用");
            ready += ok ? 1 : 0;
        }
        if (notificationValue != null) {
            boolean granted = Build.VERSION.SDK_INT < 33
                    || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
            setStatus(notificationValue, granted, granted ? "已允许" : "未允许");
            ready += granted ? 1 : 0;
        }
        if (overlayValue != null) {
            boolean granted = OverlayWindowController.canDraw(this);
            setStatus(overlayValue, granted, granted ? "已允许" : "未允许");
            ready += granted ? 1 : 0;
        }
        if (phoneStateValue != null) {
            boolean granted = checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
            setStatus(phoneStateValue, granted, granted ? "已允许" : "未允许");
            ready += granted ? 1 : 0;
        }
        if (accessibilityValue != null) {
            boolean enabled = isAccessibilityServiceEnabled();
            boolean active = CallOverlayAccessibilityService.isActive();
            if (enabled && active) {
                setStatus(accessibilityValue, true, "运行中");
                ready += 1;
            } else if (enabled) {
                setStatus(accessibilityValue, false, "已开启但未运行，请重开");
            } else {
                setStatus(accessibilityValue, false, "未开启");
            }
        }
        if (batteryValue != null) {
            boolean ignoring = isIgnoringBatteryOptimizations();
            setStatus(batteryValue, ignoring, ignoring ? "不受限制" : "受电池优化限制");
            ready += ignoring ? 1 : 0;
        }
        updateSummary(ready, STATUS_ITEM_COUNT);
        if (modeValue != null) {
            modeValue.setText(AppSettings.notifyOnly(this) ? "仅提示，不自动挂断" : "仅提示，不自动挂断");
        }
        if (lastDecisionValue != null) {
            lastDecisionValue.setText(AppSettings.lastDecision(this));
        }
        if (onlineFallbackSwitch != null && onlineFallbackValue != null) {
            boolean enabled = AppSettings.prefixOnlineFallbackEnabled(this);
            if (onlineFallbackSwitch.isChecked() != enabled) {
                onlineFallbackSwitch.setChecked(enabled);
            }
            int cached = PrefixOnlineFallback.cachedCount(this);
            onlineFallbackValue.setText(enabled
                    ? "离线未命中时仅传前 7 位查归属地（已缓存 " + cached + " 条）"
                    : "已关闭，保持纯离线运行");
        }
    }

    private void openRules() {
        startActivity(new Intent(this, RulesActivity.class));
    }

    private void openDiagnostics() {
        startActivity(new Intent(this, DiagnosticsActivity.class));
    }

    private void clearStaleIncomingNotification() {
        if (!CallGuardInCallService.hasLiveCall() && !isPhoneRinging()) {
            NotificationHelper.cancelIncomingCall(this);
        }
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
            DiagnosticsLog.warn("Read phone state failed in main activity: " + exception.getMessage());
            return false;
        }
    }

    private void openDefaultAppsSettings() {
        openDefaultApps(isDialerRoleHeld()
                ? "请点「电话应用」，改回三星「电话」"
                : "电话应用由三星负责，无需更改");
    }

    private void openDefaultApps(String hint) {
        Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
        Intent intent = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
        try {
            startActivity(intent);
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Open default apps settings failed: " + exception.getMessage());
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private boolean isDialerRoleHeld() {
        RoleManager roleManager = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        return roleManager != null
                && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)
                && roleManager.isRoleHeld(RoleManager.ROLE_DIALER);
    }

    private void requestCallScreeningRole() {
        RoleManager roleManager = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            Toast.makeText(this, "当前系统不支持来电筛选角色", Toast.LENGTH_SHORT).show();
            return;
        }
        if (roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
            openDefaultApps("已启用。如需更改，点「来电显示和骚扰电话屏蔽应用」");
            return;
        }
        Intent intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING);
        startActivityForResult(intent, REQ_CALL_SCREENING_ROLE);
    }

    private boolean isCallScreeningRoleHeld() {
        RoleManager roleManager = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        return roleManager != null
                && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
                && roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "当前系统不需要单独授予通知权限", Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            openAppDetails("已允许。如需更改，点「通知」");
            return;
        }
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
    }

    private void requestOverlayPermission() {
        // Samsung opens the all-apps overlay list for MANAGE_OVERLAY_PERMISSION and ignores the package,
        // so go to this app's info page, where One UI shows the 悬浮窗 entry.
        openAppDetails(OverlayWindowController.canDraw(this)
                ? "已允许。如需更改，向下滑点「悬浮窗」"
                : "请向下滑，点「悬浮窗」并打开开关");
    }

    private void requestPhoneStatePermission() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            openAppDetails("已允许。如需更改，点「权限」");
            return;
        }
        requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE}, REQ_READ_PHONE_STATE);
    }

    private void requestAccessibilityService() {
        boolean enabled = isAccessibilityServiceEnabled();
        boolean active = CallOverlayAccessibilityService.isActive();
        // The per-service page needs the system-only OPEN_ACCESSIBILITY_DETAILS_SETTINGS permission,
        // so open the list and name the two taps.
        String hint = enabled && !active
                ? "点「已安装的应用程序」>「CN Call Guard 来电页限定」，先关闭再重新打开"
                : "点「已安装的应用程序」>「CN Call Guard 来电页限定」"
                + (enabled ? "，可查看或关闭" : "，打开开关");
        Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName());
    }

    @SuppressLint("BatteryLife")
    private void requestBatteryOptimizationWhitelist() {
        if (isIgnoringBatteryOptimizations()) {
            openAppDetails("已设为不受限制。如需更改，点「电池」");
            return;
        }
        try {
            Intent intent = new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
        } catch (RuntimeException exception) {
            DiagnosticsLog.warn("Direct battery whitelist dialog failed: " + exception.getMessage());
            openAppDetails("请点「电池」，选择「不受限制」以防后台掉线");
        }
    }

    private void openAppDetails(String hint) {
        Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (permissions.length == 0 || grantResults.length == 0
                || grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            refreshState();
            return;
        }
        // After repeated denials the system stops showing the dialog; send the user to app settings.
        if (!shouldShowRequestPermissionRationale(permissions[0])) {
            openAppDetails(Manifest.permission.POST_NOTIFICATIONS.equals(permissions[0])
                    ? "系统不再弹出授权框，请点「通知」允许"
                    : "系统不再弹出授权框，请点「权限」>「电话」允许");
        }
        refreshState();
    }

    private boolean isAccessibilityServiceEnabled() {
        String enabledServices = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (enabledServices == null) {
            return false;
        }
        String normalized = enabledServices.toLowerCase(Locale.US);
        String fullName = (getPackageName() + "/" + CallOverlayAccessibilityService.class.getName())
                .toLowerCase(Locale.US);
        String shortName = (getPackageName() + "/." + CallOverlayAccessibilityService.class.getSimpleName())
                .toLowerCase(Locale.US);
        return normalized.contains(fullName) || normalized.contains(shortName);
    }

    @SuppressLint("SetTextI18n")
    private void showNumberTestDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(8), dp(24), dp(8));

        EditText input = new EditText(this);
        input.setHint("例如 96110、075595555、13800138000");
        input.setTextColor(OneUi.textColor(this));
        input.setHintTextColor(OneUi.textSecondary(this));
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setSingleLine(true);
        content.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        TextView resultText = smallText("输入号码后点击测试");
        resultText.setPadding(0, dp(16), 0, dp(16));
        content.addView(resultText);

        Button testButton = OneUi.pillButton(this, "测试");
        content.addView(testButton, OneUi.fullWidth(this, 0));

        TextView simulateTitle = smallText("模拟来电：系统会真的响铃并弹出来电页");
        simulateTitle.setPadding(0, dp(16), 0, dp(4));
        content.addView(simulateTitle);

        TextView accountStatus = smallText("");
        TextView a11yStatus = smallText(overlayServiceStatusText());
        content.addView(accountStatus);
        content.addView(a11yStatus);

        Button accountButton = OneUi.pillButton(this, "");
        content.addView(accountButton, OneUi.fullWidth(this, 8));
        // Re-read on resume: the user comes back from the system 通话账号 page with the dialog still open.
        dialogAccountRefresh = () -> {
            Boolean state = SimulatedCallController.isPhoneAccountEnabled(this);
            boolean enabled = Boolean.TRUE.equals(state);
            accountStatus.setText(state == null ? "模拟通话账户：状态未知"
                    : enabled ? "模拟通话账户：已开通" : "模拟通话账户：未开通，开通后才能模拟来电");
            accountStatus.setTextColor(state == null ? OneUi.textSecondary(this)
                    : enabled ? OneUi.accent(this) : OneUi.danger(this));
            accountButton.setText(enabled ? "模拟通话账户已开通" : "开通模拟通话账户");
            a11yStatus.setText(overlayServiceStatusText());
        };
        SimulatedCallController.ensurePhoneAccountRegistered(this);
        dialogAccountRefresh.run();

        Button simulateButton = OneUi.pillButton(this, "模拟来电（当前状态）");
        content.addView(simulateButton, OneUi.fullWidth(this, 8));

        Button simulateLockedButton = OneUi.pillButton(this, "模拟锁屏来电");
        content.addView(simulateLockedButton, OneUi.fullWidth(this, 8));

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("号码测试")
                .setView(dialogScroll)
                .setNegativeButton("关闭", null)
                .create();

        testButton.setOnClickListener(v -> {
            String rawInput = input.getText().toString();
            NormalizedNumber normalized = NumberNormalizer.normalize(rawInput);
            DecisionResult result = CallDecisionEngine.evaluate(this, rawInput);
            AppSettings.saveLastDecision(this, result);
            NotificationHelper.showCallResult(this, result);
            AppSettings.saveOverlayStatus(this, "号码测试：已发送通知");
            refreshState();
            resultText.setText(formatTestResult(normalized, result));
            if (PrefixOnlineFallback.isEligibleForLookup(this, result)) {
                PrefixOnlineFallback.lookupAsync(this, result.rawNumber, result.normalizedNumber, updated -> {
                    AppSettings.saveLastDecision(this, updated);
                    refreshState();
                    resultText.setText(formatTestResult(normalized, updated));
                });
            }
        });

        accountButton.setOnClickListener(v -> {
            SimulatedCallController.ensurePhoneAccountRegistered(this);
            openPhoneAccounts(Boolean.TRUE.equals(SimulatedCallController.isPhoneAccountEnabled(this))
                    ? "已开通。如需关闭，点「有效的通话账号」"
                    : "点「有效的通话账号」，打开「CN Call Guard 模拟来电」");
        });

        simulateButton.setOnClickListener(v -> simulateIfReady(input, resultText, false));
        simulateLockedButton.setOnClickListener(v -> simulateIfReady(input, resultText, true));
        dialog.setOnDismissListener(d -> dialogAccountRefresh = null);

        dialog.show();
    }

    private void openPhoneAccounts(String hint) {
        Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
        startActivity(SimulatedCallController.phoneAccountSettingsIntent());
    }

    /** Most users tap 模拟来电 first; without the account Telecom rejects it, so guide them instead. */
    private void simulateIfReady(EditText input, TextView resultText, boolean lockFirst) {
        if (Boolean.FALSE.equals(SimulatedCallController.isPhoneAccountEnabled(this))) {
            resultText.setText("还不能模拟：请先开通模拟通话账户");
            openPhoneAccounts("点「有效的通话账号」，打开「CN Call Guard 模拟来电」");
            return;
        }
        SimulatedCallController.simulate(this, input.getText().toString(), lockFirst,
                status -> resultText.setText(status));
    }

    private String overlayServiceStatusText() {
        return CallOverlayAccessibilityService.isActive()
                ? "来电页悬浮窗服务：运行中"
                : "来电页悬浮窗服务：未运行！请到 设置 > 辅助功能 > 已安装的应用程序 中重开“CN Call Guard 来电页限定”（服务崩溃后系统不会自动恢复）";
    }

    private String displayRawNumber(String rawNumber) {
        if (rawNumber == null || rawNumber.trim().isEmpty()) {
            return "未提供";
        }
        return rawNumber.trim();
    }

    private void showDatabaseInfo() {
        OfflineSeedStatus status = OfflineSeedRepository.inspect(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(4), dp(24), dp(8));

        TextView state = text("状态：" + status.statusText(), 15, OneUi.accent(this), Typeface.BOLD);
        state.setPadding(0, 0, 0, dp(8));
        content.addView(state);

        content.addView(keyValueRow("统一离线库", formatBytes(status.databaseBytes)));
        content.addView(keyValueRow("库版本", "schema " + status.schemaVersion + " · " + status.shortBuildId()));
        content.addView(keyValueRow("手机号归属地", status.phonePrefixCount + " 个号段"));
        content.addView(keyValueRow("固定电话区号", status.areaCodeCount + " 个"));
        content.addView(keyValueRow("骚扰标记", status.markedCount + " 条"));
        content.addView(keyValueRow("常用号码", status.commonCount + " 条"));
        content.addView(keyValueRow("虚拟运营商", status.mvnoCount + " 条"));
        content.addView(keyValueRow("新号段补查缓存", PrefixOnlineFallback.cachedCount(this) + " 条"));

        TextView note = smallText("优先使用本机离线库；若开启「新号段联网补查」，仅在未命中时发送前 7 位号段查询并永久缓存。");
        note.setPadding(0, dp(12), 0, 0);
        content.addView(note);

        new AlertDialog.Builder(this)
                .setTitle("离线数据库")
                .setView(content)
                .setPositiveButton("知道了", null)
                .show();
    }

    private View keyValueRow(String key, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));
        row.addView(text(key, 15, OneUi.textColor(this), Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(text(value, 15, OneUi.textSecondary(this), Typeface.NORMAL));
        return row;
    }

    private String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        if (bytes < 1024 * 1024) {
            return (bytes / 1024) + " KB";
        }
        return String.format(Locale.CHINA, "%.1f MB", bytes / 1024f / 1024f);
    }

    private void showPrivacyNote() {
        new AlertDialog.Builder(this)
                .setTitle("隐私模式")
                .setMessage("默认优先本机离线识别，不读取联系人、短信或通话记录。若开启「新号段联网补查」，仅在离线库未命中新手机号时发送前 7 位号段（后 4 位补 0000，绝不上传完整 11 位号码）查归属地并永久缓存到本地；可随时关闭恢复纯离线模式。来电判定只保存在本机并默认脱敏显示。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private String formatTestResult(NormalizedNumber normalized, DecisionResult result) {
        return "原始号码：" + displayRawNumber(normalized.raw)
                + "\n标准号码：" + result.displayNumber()
                + "\n号码类型：" + normalized.typeLabel()
                + "\n处理动作：" + result.actionText()
                + "\n标签：" + result.label
                + "\n原因：" + result.reason
                + "\n来源：" + result.source;
    }

    private LinearLayout onlineFallbackRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(12), dp(OneUi.ROW_START), dp(12));
        row.setMinimumHeight(dp(64));

        row.addView(OneUi.icon(this, R.drawable.list_icon_database), OneUi.iconParams(this));

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.addView(text("新号段联网补查", 17, OneUi.textColor(this), Typeface.NORMAL));
        onlineFallbackValue = hintText("");
        onlineFallbackValue.setPadding(0, dp(2), 0, 0);
        textColumn.addView(onlineFallbackValue);
        row.addView(textColumn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        onlineFallbackSwitch = new Switch(this);
        onlineFallbackSwitch.setChecked(AppSettings.prefixOnlineFallbackEnabled(this));
        onlineFallbackSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            AppSettings.setPrefixOnlineFallbackEnabled(this, isChecked);
            refreshState();
        });
        row.addView(onlineFallbackSwitch);

        row.setClickable(true);
        row.setOnClickListener(v -> onlineFallbackSwitch.toggle());
        applyRipple(row);
        return row;
    }

    private void showDecisionLog() {
        List<String> entries = AppSettings.decisionLog(this);
        if (entries.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("最近判定")
                    .setMessage("还没有来电判定记录。真实来电或号码测试保存后会显示在这里。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(8), dp(24), dp(8));

        for (int i = 0; i < entries.size(); i++) {
            content.addView(logEntryView(entries.get(i)));
            if (i < entries.size() - 1) {
                content.addView(simpleDivider());
            }
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        new AlertDialog.Builder(this)
                .setTitle("最近判定")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .setNegativeButton("清空", (dialog, which) -> {
                    AppSettings.clearDecisionLog(this);
                    refreshState();
                })
                .show();
    }

    private View logEntryView(String entry) {
        String[] parts = entry.split("\t", 3);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        if (parts.length == 3) {
            String timeText = formatTime(parts[0]);
            String numberText = parts[1];
            String detailText = parts[2];

            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(text(numberText, 15, OneUi.textColor(this), Typeface.BOLD),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            header.addView(text(timeText, 12, OneUi.textSecondary(this), Typeface.NORMAL));
            row.addView(header);

            boolean isRiskEntry = detailText.contains("黑名单")
                    || detailText.contains("骚扰")
                    || detailText.contains("诈骗")
                    || detailText.contains("推销")
                    || detailText.contains("未知号码");
            TextView detail = text(detailText, 13,
                    isRiskEntry ? OneUi.danger(this) : OneUi.textSecondary(this),
                    Typeface.NORMAL);
            detail.setLineSpacing(dp(2), 1f);
            detail.setPadding(0, dp(3), 0, 0);
            row.addView(detail);

            if (!numberText.contains("*") && !numberText.contains("未知")) {
                row.setClickable(true);
                OneUi.pressable(row);
                row.setOnClickListener(v -> showQuickRuleAction(numberText));
            }
            return row;
        }

        TextView fallback = smallText(entry);
        row.addView(fallback);
        return row;
    }

    private void showQuickRuleAction(String number) {
        new AlertDialog.Builder(this)
                .setTitle(number)
                .setMessage("将该号码加入本地名单？")
                .setPositiveButton("加入黑名单", (d, w) -> {
                    AppSettings.addBlockRule(this, number, "来自最近判定");
                    Toast.makeText(this, "已加入黑名单：" + number, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("加入白名单", (d, w) -> {
                    AppSettings.addAllowRule(this, number, "来自最近判定");
                    Toast.makeText(this, "已加入白名单：" + number, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String formatTime(String millisText) {
        try {
            long millis = Long.parseLong(millisText);
            return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
        } catch (Exception ignored) {
            return millisText;
        }
    }

    /** One UI style summary row, like "正在使用 1 个辅助功能": tap to fold the setup list. */
    private View summaryRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(14), dp(OneUi.ROW_START), dp(14));
        row.setMinimumHeight(dp(64));
        row.setClickable(true);
        row.setOnClickListener(v -> {
            permissionsExpanded = statusCard.getVisibility() != View.VISIBLE;
            applyPermissionsExpanded(true);
        });
        applyRipple(row);

        summaryIcon = OneUi.icon(this, R.drawable.list_icon_policy);
        row.addView(summaryIcon, OneUi.iconParams(this));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        summaryTitle = text("", 17, OneUi.textColor(this), Typeface.BOLD);
        summarySubtitle = hintText("");
        summarySubtitle.setPadding(0, dp(2), 0, 0);
        column.addView(summaryTitle);
        column.addView(summarySubtitle);
        row.addView(column, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_expand);
        chevron.setColorFilter(OneUi.textSecondary(this));
        summaryChevron = chevron;
        row.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
        return row;
    }

    private void updateSummary(int ready, int total) {
        if (summaryTitle == null) {
            return;
        }
        boolean allReady = ready >= total;
        summaryTitle.setText(allReady ? "防护已就绪" : "还有 " + (total - ready) + " 项设置未完成");
        summarySubtitle.setText(ready + "/" + total + " 项授权与服务已开启");
        summarySubtitle.setTextColor(allReady ? OneUi.accent(this) : OneUi.danger(this));
        summaryIcon.setImageResource(allReady ? R.drawable.list_icon_policy : R.drawable.list_icon_block);
        if (permissionsExpanded == null || !allReady) {
            // Fold by default once everything is ready; always unfold while something is missing.
            permissionsExpanded = !allReady || Boolean.TRUE.equals(permissionsExpanded);
        }
        applyPermissionsExpanded(false);
    }

    private void applyPermissionsExpanded(boolean animate) {
        boolean expanded = Boolean.TRUE.equals(permissionsExpanded);
        if (animate && rootContainer != null) {
            AutoTransition transition = new AutoTransition();
            transition.setDuration(220L);
            TransitionManager.beginDelayedTransition(rootContainer, transition);
        }
        statusCard.setVisibility(expanded ? View.VISIBLE : View.GONE);
        summaryChevron.animate().rotation(expanded ? 180f : 0f).setDuration(200).start();
    }

    private void setStatus(TextView view, boolean ok, String label) {
        view.setText(ok ? label : label + "，点按处理");
        view.setTextColor(ok ? OneUi.accent(this) : OneUi.danger(this));
    }

    private LinearLayout card() {
        return OneUi.card(this);
    }

    private LinearLayout hintRow(String iconName, String label, TextView hint, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(12), dp(OneUi.ROW_START), dp(12));
        row.setMinimumHeight(dp(64));
        if (onClick != null) {
            row.setClickable(true);
            row.setOnClickListener(v -> onClick.run());
            applyRipple(row);
        }

        row.addView(OneUi.icon(this, iconDrawableRes(iconName)), OneUi.iconParams(this));

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setGravity(Gravity.CENTER_VERTICAL);
        TextView labelView = text(label, 17, OneUi.textColor(this), Typeface.NORMAL);
        labelView.setSingleLine(true);
        labelView.setEllipsize(TextUtils.TruncateAt.END);
        textColumn.addView(labelView);
        if (hint != null) {
            hint.setPadding(0, dp(2), 0, 0);
            textColumn.addView(hint);
        }
        row.addView(textColumn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void applyRipple(View view) {
        OneUi.pressable(view);
    }

    private int iconDrawableRes(String iconName) {
        switch (iconName) {
            case "phone": return R.drawable.list_icon_phone;
            case "screen": return R.drawable.list_icon_screen;
            case "bell": return R.drawable.list_icon_bell;
            case "overlay": return R.drawable.list_icon_overlay;
            case "phone2": return R.drawable.list_icon_phone_call;
            case "target": return R.drawable.list_icon_target;
            case "shield": return R.drawable.list_icon_shield;
            case "policy": return R.drawable.list_icon_policy;
            case "search": return R.drawable.list_icon_search;
            case "database": return R.drawable.list_icon_database;
            case "check": return R.drawable.list_icon_check;
            case "rules": return R.drawable.list_icon_rules;
            case "history": return R.drawable.list_icon_history;
            case "lock": return R.drawable.list_icon_lock;
            default: throw new IllegalArgumentException("Unknown icon: " + iconName);
        }
    }

    private View divider() {
        return OneUi.divider(this, true);
    }

    private View simpleDivider() {
        View divider = new View(this);
        divider.setBackgroundColor(OneUi.dividerColor(this));
        divider.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return divider;
    }

    private TextView text(String value, int sp, int color, int typefaceStyle) {
        return OneUi.text(this, value, sp, color, typefaceStyle);
    }

    private TextView smallText(String value) {
        TextView textView = text(value, 14, OneUi.textSecondary(this), Typeface.NORMAL);
        textView.setLineSpacing(dp(3), 1f);
        return textView;
    }

    private TextView hintText(String value) {
        return text(value, 14, OneUi.textSecondary(this), Typeface.NORMAL);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
