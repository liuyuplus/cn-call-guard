package app.cncallguard;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Shared One UI style tokens and view factories with automatic Light / Dark adaptation.
 *
 * Shape rule: grouped cards and dialogs use CARD_RADIUS; buttons are full pills.
 * Nothing else in the app draws its own corner radius.
 */
final class OneUi {
    static final int BG_LIGHT = 0xFFF2F1F6;
    static final int SURFACE_LIGHT = 0xFFFCFCFD;
    static final int TEXT_LIGHT = 0xFF111114;
    static final int TEXT_SECONDARY_LIGHT = 0xFF6B6B73;
    static final int ACCENT_LIGHT = 0xFF3F51D7;
    static final int DANGER_LIGHT = 0xFFD93B3B;
    static final int DIVIDER_LIGHT = 0xFFE4E4EA;
    static final int ACCENT_TINT_LIGHT = 0xFFDDE2FA;
    static final int DANGER_TINT_LIGHT = 0xFFF9DFDF;
    static final int ACCENT_TINT_SOFT_LIGHT = 0xFFE9ECFC;
    static final int DANGER_TINT_SOFT_LIGHT = 0xFFFCECEC;
    static final int ACCENT_TINT_DIVIDER_LIGHT = 0xFFD3D8F2;
    static final int DANGER_TINT_DIVIDER_LIGHT = 0xFFF1D3D3;
    static final int PILL_BG_LIGHT = 0xFFE9EBFA;
    static final int PRESS_TINT_LIGHT = 0x14000000;

    static final int BG_DARK = 0xFF000000;
    static final int SURFACE_DARK = 0xFF17171A;
    static final int TEXT_DARK = 0xFFF5F5F7;
    static final int TEXT_SECONDARY_DARK = 0xFF9A9AA3;
    static final int ACCENT_DARK = 0xFF7687FF;
    static final int DANGER_DARK = 0xFFFF6B6B;
    static final int DIVIDER_DARK = 0xFF2A2A30;
    static final int ACCENT_TINT_DARK = 0xFF1E2447;
    static final int DANGER_TINT_DARK = 0xFF3B1B1D;
    static final int ACCENT_TINT_SOFT_DARK = 0xFF15182B;
    static final int DANGER_TINT_SOFT_DARK = 0xFF281416;
    static final int ACCENT_TINT_DIVIDER_DARK = 0xFF2A315A;
    static final int DANGER_TINT_DIVIDER_DARK = 0xFF4F2528;
    static final int PILL_BG_DARK = 0xFF232747;
    static final int PRESS_TINT_DARK = 0x22FFFFFF;

    static final int CARD_RADIUS = 26;
    static final int PAGE_GUTTER = 12;
    static final int ROW_START = 20;
    static final int ICON_SIZE = 34;
    static final int ICON_GAP = 16;
    static final int PRESS_INSET = 6;

    private OneUi() {
    }

    static boolean isDark(Context context) {
        if (context == null) {
            return false;
        }
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    static int bg(Context c) { return isDark(c) ? BG_DARK : BG_LIGHT; }
    static int surface(Context c) { return isDark(c) ? SURFACE_DARK : SURFACE_LIGHT; }
    static int textColor(Context c) { return isDark(c) ? TEXT_DARK : TEXT_LIGHT; }
    static int textSecondary(Context c) { return isDark(c) ? TEXT_SECONDARY_DARK : TEXT_SECONDARY_LIGHT; }
    static int accent(Context c) { return isDark(c) ? ACCENT_DARK : ACCENT_LIGHT; }
    static int danger(Context c) { return isDark(c) ? DANGER_DARK : DANGER_LIGHT; }
    static int dividerColor(Context c) { return isDark(c) ? DIVIDER_DARK : DIVIDER_LIGHT; }
    static int accentTint(Context c) { return isDark(c) ? ACCENT_TINT_DARK : ACCENT_TINT_LIGHT; }
    static int dangerTint(Context c) { return isDark(c) ? DANGER_TINT_DARK : DANGER_TINT_LIGHT; }
    static int accentTintSoft(Context c) { return isDark(c) ? ACCENT_TINT_SOFT_DARK : ACCENT_TINT_SOFT_LIGHT; }
    static int dangerTintSoft(Context c) { return isDark(c) ? DANGER_TINT_SOFT_DARK : DANGER_TINT_SOFT_LIGHT; }
    static int accentTintDivider(Context c) { return isDark(c) ? ACCENT_TINT_DIVIDER_DARK : ACCENT_TINT_DIVIDER_LIGHT; }
    static int dangerTintDivider(Context c) { return isDark(c) ? DANGER_TINT_DIVIDER_DARK : DANGER_TINT_DIVIDER_LIGHT; }
    static int pillBg(Context c) { return isDark(c) ? PILL_BG_DARK : PILL_BG_LIGHT; }
    static int pressTint(Context c) { return isDark(c) ? PRESS_TINT_DARK : PRESS_TINT_LIGHT; }

    static ScrollView page(Context context, LinearLayout root) {
        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(bg(context));
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(context, PAGE_GUTTER), dp(context, 8), dp(context, PAGE_GUTTER), dp(context, 32));
        scrollView.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return scrollView;
    }

    /** Sub-page shell with a pinned One UI top bar and scrollable body underneath. */
    static LinearLayout subPage(Activity activity, String title, LinearLayout body) {
        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(bg(activity));

        View topBar = appBar(activity, title);
        topBar.setPadding(dp(activity, PAGE_GUTTER), dp(activity, 8), dp(activity, PAGE_GUTTER), dp(activity, 4));
        shell.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        ScrollView scrollView = new ScrollView(activity);
        scrollView.setBackgroundColor(bg(activity));
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, PAGE_GUTTER), dp(activity, 4), dp(activity, PAGE_GUTTER), dp(activity, 32));
        scrollView.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        shell.addView(scrollView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        ));
        return shell;
    }

    /** One UI sub-page app bar: back chevron + accent title. */
    static View appBar(Activity activity, String title) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(dp(activity, 56));
        bar.setPadding(0, dp(activity, 4), 0, dp(activity, 4));

        ImageView back = new ImageView(activity);
        back.setImageResource(R.drawable.ic_back_chevron);
        back.setColorFilter(accent(activity));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> activity.finish());
        back.setBackground(new RippleDrawable(
                ColorStateList.valueOf(pressTint(activity)),
                null,
                oval(0xFFFFFFFF)
        ));
        bar.addView(back, new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)));

        TextView titleView = text(activity, title, 22, accent(activity), Typeface.BOLD);
        titleView.setPadding(dp(activity, 4), 0, 0, 0);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    /**
     * One UI press feedback for a row inside a card: a soft highlight inset from the
     * card edge, with corners concentric to the card (CARD_RADIUS - inset).
     */
    static void pressable(View row) {
        Context context = row.getContext();
        int inset = dp(context, PRESS_INSET);
        GradientDrawable mask = roundRect(context, 0xFFFFFFFF, CARD_RADIUS - PRESS_INSET);
        // setBackground() adopts the InsetDrawable's insets as the row's padding; keep the row's own.
        int left = row.getPaddingLeft();
        int top = row.getPaddingTop();
        int right = row.getPaddingRight();
        int bottom = row.getPaddingBottom();
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(pressTint(context)),
                null,
                new InsetDrawable(mask, inset, 0, inset, 0)
        ));
        row.setPadding(left, top, right, bottom);
    }

    static LinearLayout card(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(0, dp(context, 6), 0, dp(context, 6));
        card.setBackground(roundRect(context, surface(context), CARD_RADIUS));
        card.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.setMargins(0, 0, 0, dp(context, 16));
        card.setLayoutParams(params);
        return card;
    }

    /** Small gray group header above a card, aligned with the card's text column. */
    static TextView subheader(Context context, String value) {
        TextView label = text(context, value, 14, textSecondary(context), Typeface.BOLD);
        label.setPadding(dp(context, ROW_START + 4), dp(context, 4), 0, dp(context, 8));
        return label;
    }

    /** Divider inset to the text column. Pass hasIcon=false for rows without a leading icon. */
    static View divider(Context context, boolean hasIcon) {
        View divider = new View(context);
        divider.setBackgroundColor(dividerColor(context));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, Math.round(context.getResources().getDisplayMetrics().density * 0.75f))
        );
        int start = hasIcon ? ROW_START + ICON_SIZE + ICON_GAP : ROW_START;
        params.setMargins(dp(context, start), 0, dp(context, ROW_START), 0);
        divider.setLayoutParams(params);
        return divider;
    }

    static ImageView icon(Context context, int drawableRes) {
        ImageView imageView = new ImageView(context);
        imageView.setImageResource(drawableRes);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return imageView;
    }

    static LinearLayout.LayoutParams iconParams(Context context) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(context, ICON_SIZE), dp(context, ICON_SIZE));
        params.setMargins(0, 0, dp(context, ICON_GAP), 0);
        return params;
    }

    /** Full-pill tonal button: accent text on a light accent tint. */
    static Button pillButton(Context context, String label) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(accent(context));
        button.setStateListAnimator(null);
        button.setMinHeight(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        button.setPadding(dp(context, 20), 0, dp(context, 20), 0);
        GradientDrawable shape = roundRect(context, pillBg(context), 999);
        int ripple = isDark(context) ? 0x337687FF : 0x223F51D7;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), shape, null));
        return button;
    }

    static LinearLayout.LayoutParams fullWidth(Context context, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 48)
        );
        params.setMargins(0, dp(context, topMarginDp), 0, 0);
        return params;
    }

    static TextView text(Context context, String value, int sp, int color, int typefaceStyle) {
        TextView textView = new TextView(context);
        textView.setText(value);
        textView.setTextSize(sp);
        textView.setTextColor(color);
        textView.setTypeface(Typeface.DEFAULT, typefaceStyle);
        return textView;
    }

    static GradientDrawable roundRect(Context context, int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        return drawable;
    }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
