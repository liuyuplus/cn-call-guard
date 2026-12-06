package app.cncallguard;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class RulesActivity extends Activity {
    private LinearLayout allowSection;
    private LinearLayout blockSection;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(createContent());
    }

    private View createContent() {
        LinearLayout body = new LinearLayout(this);
        View shell = OneUi.subPage(this, "名单与规则", body);

        TextView subtitle = smallText("白名单优先，黑名单当前仅提示不挂断");
        subtitle.setPadding(dp(OneUi.ROW_START), dp(4), dp(OneUi.ROW_START), dp(16));
        body.addView(subtitle);

        allowSection = card();
        blockSection = card();
        body.addView(allowSection);
        body.addView(blockSection);

        LinearLayout note = card();
        note.addView(infoRow(R.drawable.list_icon_policy, "安全策略", "当前版本始终仅提示，不会自动拒接电话。真实拦截动作会在你确认后再打开。"));
        body.addView(note);

        refreshRules();
        return shell;
    }

    private void refreshRules() {
        allowSection.removeAllViews();
        blockSection.removeAllViews();

        allowSection.addView(headerRow(R.drawable.list_icon_allow, "白名单", "命中后直接放行", "添加白名单", () -> showAddRuleDialog(true)));
        List<UserRule> allowRules = AppSettings.allowUserRules(this);
        if (allowRules.isEmpty()) {
            allowSection.addView(emptyRow("还没有白名单。适合放快递、家人、常用客服。"));
        } else {
            for (UserRule rule : allowRules) {
                allowSection.addView(divider());
                allowSection.addView(ruleRow(rule, "号码或前缀", true, () -> confirmDelete(true, rule)));
            }
        }

        blockSection.addView(headerRow(R.drawable.list_icon_block, "黑名单", "命中后仅提示", "添加黑名单", () -> showAddRuleDialog(false)));
        List<UserRule> blockRules = AppSettings.blockUserRules(this);
        if (blockRules.isEmpty()) {
            blockSection.addView(emptyRow("还没有黑名单。可以添加 95、400 或完整号码测试。"));
        } else {
            for (UserRule rule : blockRules) {
                blockSection.addView(divider());
                blockSection.addView(ruleRow(rule, "仅提示规则", false, () -> confirmDelete(false, rule)));
            }
        }
    }

    private void confirmDelete(boolean allow, UserRule rule) {
        new AlertDialog.Builder(this)
                .setTitle("删除规则")
                .setMessage("确认从" + (allow ? "白名单" : "黑名单") + "中删除「" + rule.value + "」？")
                .setPositiveButton("删除", (dialog, which) -> {
                    if (allow) {
                        AppSettings.removeAllowRule(this, rule.value);
                    } else {
                        AppSettings.removeBlockRule(this, rule.value);
                    }
                    refreshRules();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showAddRuleDialog(boolean allow) {
        showRuleDialog(allow, null);
    }

    private void showRuleDialog(boolean allow, UserRule existing) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(8), dp(24), dp(8));

        TextView hint = smallText(allow
                ? "添加完整号码或前缀。白名单会覆盖黑名单。"
                : "添加完整号码或前缀。当前版本命中后仅提示，不挂断。");
        hint.setPadding(0, 0, 0, dp(12));
        content.addView(hint);

        EditText input = new EditText(this);
        input.setHint(allow ? "例如 13800138000" : "例如 95 或 400");
        input.setTextColor(OneUi.textColor(this));
        input.setHintTextColor(OneUi.textSecondary(this));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        if (existing != null) {
            input.setText(existing.value);
            input.setSelection(input.getText().length());
        }
        content.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        EditText noteInput = new EditText(this);
        noteInput.setHint("备注（可选）");
        noteInput.setTextColor(OneUi.textColor(this));
        noteInput.setHintTextColor(OneUi.textSecondary(this));
        noteInput.setSingleLine(true);
        noteInput.setInputType(InputType.TYPE_CLASS_TEXT);
        if (existing != null) {
            noteInput.setText(existing.note);
        }
        content.addView(noteInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        Switch enabledSwitch = new Switch(this);
        enabledSwitch.setText("启用这条规则");
        enabledSwitch.setTextSize(15);
        enabledSwitch.setTextColor(OneUi.textColor(this));
        enabledSwitch.setChecked(existing == null || existing.enabled);
        enabledSwitch.setPadding(0, dp(10), 0, 0);
        content.addView(enabledSwitch);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        new AlertDialog.Builder(this)
                .setTitle(existing == null
                        ? (allow ? "添加白名单" : "添加黑名单")
                        : (allow ? "编辑白名单" : "编辑黑名单"))
                .setView(scroll)
                .setPositiveButton("保存", (dialog, which) -> {
                    String rule = input.getText().toString();
                    String note = noteInput.getText().toString();
                    boolean enabled = enabledSwitch.isChecked();
                    if (rule.trim().isEmpty()) {
                        Toast.makeText(this, "请输入号码或前缀", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (allow) {
                        if (existing == null) {
                            AppSettings.addAllowRule(this, rule, note);
                            AppSettings.setAllowRuleEnabled(this, rule, enabled);
                        } else {
                            AppSettings.updateAllowRule(this, existing.value, rule, note, enabled);
                        }
                    } else {
                        if (existing == null) {
                            AppSettings.addBlockRule(this, rule, note);
                            AppSettings.setBlockRuleEnabled(this, rule, enabled);
                        } else {
                            AppSettings.updateBlockRule(this, existing.value, rule, note, enabled);
                        }
                    }
                    Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
                    refreshRules();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private LinearLayout headerRow(int iconRes, String title, String subtitle, String addLabel, Runnable onAdd) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START), dp(12), dp(8), dp(12));
        row.setMinimumHeight(dp(64));
        row.addView(OneUi.icon(this, iconRes), OneUi.iconParams(this));

        LinearLayout textGroup = new LinearLayout(this);
        textGroup.setOrientation(LinearLayout.VERTICAL);
        textGroup.addView(text(title, 17, OneUi.textColor(this), Typeface.NORMAL));
        TextView subtitleView = text(subtitle, 14, OneUi.textSecondary(this), Typeface.NORMAL);
        subtitleView.setPadding(0, dp(2), 0, 0);
        textGroup.addView(subtitleView);
        row.addView(textGroup, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(iconButton(R.drawable.ic_add, OneUi.accent(this), addLabel, onAdd),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        return row;
    }

    private LinearLayout ruleRow(UserRule rule, String subtitle, boolean allow, Runnable onDelete) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(OneUi.ROW_START + OneUi.ICON_SIZE + OneUi.ICON_GAP), dp(10), dp(8), dp(10));
        row.setMinimumHeight(dp(64));
        row.setClickable(true);
        row.setOnClickListener(v -> showRuleDialog(allow, rule));
        applyRipple(row);

        LinearLayout textGroup = new LinearLayout(this);
        textGroup.setOrientation(LinearLayout.VERTICAL);
        textGroup.addView(text(rule.value, 17,
                rule.enabled ? OneUi.textColor(this) : OneUi.textSecondary(this), Typeface.NORMAL));
        String detail = (rule.enabled ? "已启用 · " : "已停用 · ") + subtitle;
        if (!rule.note.isEmpty()) {
            detail += "\n备注：" + rule.note;
        }
        TextView subtitleView = text(detail, 14,
                rule.enabled ? OneUi.accent(this) : OneUi.textSecondary(this), Typeface.NORMAL);
        subtitleView.setPadding(0, dp(2), 0, 0);
        textGroup.addView(subtitleView);
        row.addView(textGroup, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch enabled = new Switch(this);
        enabled.setChecked(rule.enabled);
        enabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (allow) {
                AppSettings.setAllowRuleEnabled(this, rule.value, isChecked);
            } else {
                AppSettings.setBlockRuleEnabled(this, rule.value, isChecked);
            }
            refreshRules();
        });
        row.addView(enabled);

        row.addView(iconButton(R.drawable.ic_delete, OneUi.textSecondary(this), "删除 " + rule.value, onDelete),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        return row;
    }

    private LinearLayout emptyRow(String message) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(OneUi.ROW_START + OneUi.ICON_SIZE + OneUi.ICON_GAP), 0, dp(OneUi.ROW_START), dp(16));
        row.addView(smallText(message));
        return row;
    }

    private LinearLayout infoRow(int iconRes, String title, String message) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(OneUi.ROW_START), dp(14), dp(OneUi.ROW_START), dp(14));
        row.addView(OneUi.icon(this, iconRes), OneUi.iconParams(this));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(text(title, 17, OneUi.textColor(this), Typeface.NORMAL));
        TextView body = smallText(message);
        body.setPadding(0, dp(4), 0, 0);
        column.addView(body);
        row.addView(column, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private LinearLayout card() {
        return OneUi.card(this);
    }

    private ImageView iconButton(int iconRes, int tintColor, String description, Runnable onClick) {
        ImageView button = new ImageView(this);
        button.setImageResource(iconRes);
        button.setColorFilter(tintColor);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setClickable(true);
        button.setOnClickListener(v -> onClick.run());
        TypedValue typedValue = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, typedValue, true);
        button.setBackground(getDrawable(typedValue.resourceId));
        return button;
    }

    private void applyRipple(View view) {
        OneUi.pressable(view);
    }

    private View divider() {
        return OneUi.divider(this, true);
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
