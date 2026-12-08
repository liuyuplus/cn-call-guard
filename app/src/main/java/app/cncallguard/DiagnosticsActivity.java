package app.cncallguard;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class DiagnosticsActivity extends Activity {
    private LinearLayout body;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        body = new LinearLayout(this);
        setContentView(OneUi.subPage(this, "设备自检", body));
        renderContent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderContent();
    }

    private void renderContent() {
        body.removeAllViews();

        TextView subtitle = smallText("确认三星系统电话页和 CN Call Guard 提示是否打通；点按状态项可直达设置");
        subtitle.setPadding(dp(OneUi.ROW_START), dp(4), dp(OneUi.ROW_START), dp(16));
        body.addView(subtitle);

        body.addView(OneUi.subheader(this, "授权与服务"));
        LinearLayout roleCard = card();
        roleCard.addView(statusRow("系统电话应用", dialerRoleStatus(), this::openDefaultApps));
        roleCard.addView(divider());
        roleCard.addView(statusRow("来电筛选授权", roleStatus(), this::openDefaultApps));
        roleCard.addView(divider());
        roleCard.addView(statusRow("通知权限", notificationStatus(), this::openAppDetails));
        roleCard.addView(divider());
        roleCard.addView(statusRow("备用普通悬浮窗", overlayPermissionStatus(), this::openAppDetails));
        roleCard.addView(divider());
        roleCard.addView(statusRow("电话状态权限", phoneStatePermissionStatus(), this::openAppDetails));
        roleCard.addView(divider());
        roleCard.addView(statusRow("来电页限定服务", accessibilityServiceStatus(), this::openAccessibilitySettings));
        roleCard.addView(divider());
        roleCard.addView(statusRow("后台不受限制", batteryOptimizationStatus(), this::requestBatteryWhitelist));
        roleCard.addView(divider());
        roleCard.addView(infoRow("最近悬浮窗", AppSettings.overlayStatus(this)));
        roleCard.addView(divider());
        roleCard.addView(infoRow("处理策略", "仅提示，不自动挂断"));
        body.addView(roleCard);

        OfflineSeedStatus status = OfflineSeedRepository.inspect(this);
        body.addView(OneUi.subheader(this, "离线库"));
        LinearLayout offlineCard = card();
        offlineCard.addView(infoRow("离线库状态", status.statusText()));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("统一离线库", formatBytes(status.databaseBytes)));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("库版本", "schema " + status.schemaVersion + " · " + status.shortBuildId()));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("手机号段", status.phonePrefixCount + " 个"));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("固定电话区号", status.areaCodeCount + " 个"));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("骚扰标记", status.markedCount + " 条"));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("常用号码", status.commonCount + " 条"));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("虚拟运营商", status.mvnoCount + " 条"));
        offlineCard.addView(divider());
        offlineCard.addView(valueRow("新号段补查",
                AppSettings.prefixOnlineFallbackEnabled(this)
                        ? "已开启（缓存 " + PrefixOnlineFallback.cachedCount(this) + " 条）"
                        : "已关闭（纯离线）"));
        body.addView(offlineCard);

        body.addView(OneUi.subheader(this, "设备"));
        LinearLayout systemCard = card();
        systemCard.addView(valueRow("设备", deviceLabel()));
        systemCard.addView(divider());
        systemCard.addView(valueRow("Android", Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT));
        systemCard.addView(divider());
        systemCard.addView(valueRow("版本", versionLabel()));
        systemCard.addView(divider());
        systemCard.addView(infoRow("包名", getPackageName()));
        body.addView(systemCard);

        body.addView(OneUi.subheader(this, "测试顺序"));
        LinearLayout noteCard = card();
        String[] steps = {
                "系统设置里把默认电话应用设为三星电话",
                "首页授权来电筛选，并把电池设为不受限制",
                "允许通知和电话状态权限，开启来电页限定服务",
                "测试号码：96110、075595555、13800138000",
                "用另一部手机真实拨入或使用模拟来电核对动效"
        };
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) {
                noteCard.addView(divider());
            }
            noteCard.addView(stepRow(i + 1, steps[i]));
        }
        body.addView(noteCard);

        body.addView(OneUi.pillButton(this, "复制自检报告"), OneUi.fullWidth(this, 8));
        body.getChildAt(body.getChildCount() - 1).setOnClickListener(v -> copyDiagnosticsReport());
    }

    private void openDefaultApps() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (RuntimeException exception) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void openAppDetails() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    private void openAccessibilitySettings() {
        Toast.makeText(this, "点「已安装的应用程序」>「CN Call Guard 来电页限定」", Toast.LENGTH_LONG).show();
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    @SuppressLint("BatteryLife")
    private void requestBatteryWhitelist() {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName())) {
            openAppDetails();
            return;
        }
        try {
            startActivity(new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())
            ));
        } catch (RuntimeException exception) {
            openAppDetails();
        }
    }

    private void copyDiagnosticsReport() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "无法访问剪贴板", Toast.LENGTH_SHORT).show();
            return;
        }
        String report = buildDiagnosticsReport();
        clipboard.setPrimaryClip(ClipData.newPlainText("CN Call Guard diagnostics", report));
        Toast.makeText(this, "已复制自检报告", Toast.LENGTH_SHORT).show();
    }

    private String buildDiagnosticsReport() {
        OfflineSeedStatus status = OfflineSeedRepository.inspect(this);
        return "CN Call Guard Diagnostics\n"
                + "Device: " + deviceLabel() + "\n"
                + "Android: " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT + "\n"
                + "Package: " + getPackageName() + "\n"
                + "Version: " + versionLabel() + "\n"
                + "System phone UI: " + dialerRoleStatus() + "\n"
                + "Call screening role: " + roleStatus() + "\n"
                + "Notification permission: " + notificationStatus() + "\n"
                + "Overlay permission: " + overlayPermissionStatus() + "\n"
                + "Phone state permission: " + phoneStatePermissionStatus() + "\n"
                + "Call page gate service: " + accessibilityServiceStatus() + "\n"
                + "Battery optimization: " + batteryOptimizationStatus() + "\n"
                + "Overlay status: " + AppSettings.overlayStatus(this) + "\n"
                + "Policy: 仅提示，不自动挂断\n"
                + "Offline status: " + status.statusText() + "\n"
                + "Offline schema: " + status.schemaVersion + "\n"
                + "Offline build id: " + status.buildId + "\n"
                + "Phone prefixes: " + status.phonePrefixCount + "\n"
                + "Area codes: " + status.areaCodeCount + "\n"
                + "Offline DB bytes: " + status.databaseBytes + "\n"
                + "Marked numbers: " + status.markedCount + "\n"
                + "Common numbers: " + status.commonCount + "\n"
                + "MVNO prefixes: " + status.mvnoCount + "\n"
                + "\nRecent trace (sanitized):\n"
                + DiagnosticsLog.recentEntriesText() + "\n";
    }

    private String deviceLabel() {
        String maker = safe(Build.MANUFACTURER);
        String model = safe(Build.MODEL);
        if (maker.isEmpty()) {
            return model;
        }
        if (model.toLowerCase(Locale.ROOT).contains(maker.toLowerCase(Locale.ROOT))) {
            return model;
        }
        return maker + " " + model;
    }

    private String versionLabel() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName + " (" + info.versionCode + ")";
        } catch (Exception e) {
            return "未知";
        }
    }

    private String roleStatus() {
        RoleManager roleManager = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            return "不可用：系统没有开放来电筛选角色";
        }
        if (roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
            return "已启用：CN Call Guard 是当前来电筛选应用";
        }
        return "可用但未启用：请点按前往开启";
    }

    private String dialerRoleStatus() {
        RoleManager roleManager = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            return "不可用：系统没有开放默认电话角色";
        }
        if (roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) {
            return "需调整：CN Call Guard 仍是默认电话应用，请切回三星电话";
        }
        return "正常：CN Call Guard 不接管来电页";
    }

    private String notificationStatus() {
        if (Build.VERSION.SDK_INT < 33) {
            return "无需单独授权";
        }
        boolean granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        return granted ? "已允许" : "未允许：来电识别通知可能不会显示";
    }

    private String overlayPermissionStatus() {
        return OverlayWindowController.canDraw(this)
                ? "已允许：仅作备用，来电页优先用无障碍悬浮窗"
                : "未允许：不影响来电页无障碍悬浮窗";
    }

    private String phoneStatePermissionStatus() {
        boolean granted = checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
        return granted ? "已允许" : "未允许：锁屏提示可能无法确认响铃状态";
    }

    private String accessibilityServiceStatus() {
        String enabledServices = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (enabledServices == null) {
            return "未开启：来电页不会显示悬浮窗提示";
        }
        String normalized = enabledServices.toLowerCase(Locale.US);
        String fullName = (getPackageName() + "/" + CallOverlayAccessibilityService.class.getName())
                .toLowerCase(Locale.US);
        String shortName = (getPackageName() + "/." + CallOverlayAccessibilityService.class.getSimpleName())
                .toLowerCase(Locale.US);
        boolean enabled = normalized.contains(fullName) || normalized.contains(shortName);
        if (!enabled) {
            return "未开启：来电页不会显示悬浮窗提示";
        }
        return CallOverlayAccessibilityService.isActive()
                ? "已开启且运行中：来电页可显示悬浮窗提示"
                : "异常：开关已开但服务未运行，请点按在辅助功能中重开";
    }

    private String batteryOptimizationStatus() {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean ignoring = powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName());
        return ignoring
                ? "已允许不受限制：不易被系统后台回收"
                : "受限：点按设为不受限制，避免无障碍掉线";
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

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private LinearLayout card() {
        return OneUi.card(this);
    }

    /** Title + status line; status is accent when healthy, red when it needs action. */
    private LinearLayout statusRow(String title, String value, Runnable onClick) {
        boolean ok = value.startsWith("已") || value.startsWith("正常") || value.startsWith("无需");
        LinearLayout row = stackedRow(title, value, ok ? OneUi.accent(this) : OneUi.danger(this));
        if (onClick != null) {
            row.setClickable(true);
            row.setOnClickListener(v -> onClick.run());
            OneUi.pressable(row);
        }
        return row;
    }

    private LinearLayout infoRow(String title, String value) {
        return stackedRow(title, value, OneUi.textSecondary(this));
    }

    private LinearLayout stackedRow(String title, String value, int valueColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(12), dp(OneUi.ROW_START), dp(12));
        row.setMinimumHeight(dp(64));
        row.addView(text(title, 17, OneUi.textColor(this), Typeface.NORMAL));
        TextView valueView = text(value, 14, valueColor, Typeface.NORMAL);
        valueView.setPadding(0, dp(2), 0, 0);
        row.addView(valueView);
        return row;
    }

    /** Short facts: label left, value right on one line. */
    private LinearLayout valueRow(String title, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(12), dp(OneUi.ROW_START), dp(12));
        row.setMinimumHeight(dp(56));
        row.addView(text(title, 17, OneUi.textColor(this), Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView valueView = text(value, 15, OneUi.textSecondary(this), Typeface.NORMAL);
        valueView.setGravity(Gravity.END);
        row.addView(valueView);
        return row;
    }

    private LinearLayout stepRow(int number, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(12), dp(OneUi.ROW_START), dp(12));
        row.setMinimumHeight(dp(56));

        TextView badge = text(String.valueOf(number), 13, OneUi.accent(this), Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(OneUi.pillBg(this));
        badge.setBackground(circle);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(dp(26), dp(26));
        badgeParams.setMargins(0, 0, dp(14), 0);
        row.addView(badge, badgeParams);

        TextView bodyText = text(value, 15, OneUi.textColor(this), Typeface.NORMAL);
        bodyText.setLineSpacing(dp(2), 1f);
        row.addView(bodyText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private View divider() {
        return OneUi.divider(this, false);
    }

    private TextView text(String value, int sp, int color, int typefaceStyle) {
        TextView textView = new TextView(this);
        textView.setText(value);
        textView.setTextSize(sp);
        textView.setTextColor(color);
        textView.setTypeface(Typeface.DEFAULT, typefaceStyle);
        textView.setIncludeFontPadding(true);
        return textView;
    }

    private TextView smallText(String value) {
        TextView textView = text(value, 14, OneUi.textSecondary(this), Typeface.NORMAL);
        textView.setLineSpacing(dp(2), 1f);
        return textView;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
