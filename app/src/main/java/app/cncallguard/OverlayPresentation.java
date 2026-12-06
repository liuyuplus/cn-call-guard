package app.cncallguard;

final class OverlayPresentation {
    static final int MIN_TOP_DP = 220;
    static final int MAX_TOP_DP = 360;
    static final int SIDE_MARGIN_DP = 24;
    static final int MAX_WIDTH_DP = 340;
    static final int ESTIMATED_HEIGHT_DP = 96;
    static final float PREFERRED_TOP_FRACTION = 0.36f;
    static final float CONTROL_TOP_FRACTION = 0.48f;

    static final int ICON_PIN = 0;
    static final int ICON_CHECK = 1;
    static final int ICON_GLOBE = 2;
    static final int ICON_ALERT = 3;

    private OverlayPresentation() {
    }

    static int iconKind(DecisionResult result) {
        if (isRisk(result)) {
            return ICON_ALERT;
        }
        if (result == null) {
            return ICON_PIN;
        }
        if (contains(result.label, "境外") || contains(result.source, "国际区号")) {
            return ICON_GLOBE;
        }
        if (contains(result.source, "common.db")
                || contains(result.source, "政务短号")
                || contains(result.source, "常用短号")
                || contains(result.reason, "常用号码")) {
            return ICON_CHECK;
        }
        return ICON_PIN;
    }

    static boolean isRisk(DecisionResult result) {
        return result != null
                && (result.confidence >= 70
                || contains(result.label, "骚扰")
                || contains(result.label, "黑名单"));
    }

    static String badgeText(DecisionResult result) {
        if (result == null) {
            return "仅提示";
        }
        if (isRisk(result)) {
            return "风险";
        }
        return result.actionText();
    }

    static String title(DecisionResult result) {
        if (result == null) {
            return "未知号码";
        }
        if (result.label == null || result.label.trim().isEmpty()) {
            return result.displayNumber();
        }
        return result.label.trim();
    }

    static String detail(DecisionResult result) {
        if (result == null) {
            return "仅提示，不接管三星通话按钮";
        }
        String reason = result.reason == null ? "" : result.reason;
        reason = reason.replace("，当前默认策略为仅提示", "");
        reason = reason.replace("，仅展示不拦截", "");
        if (reason.isEmpty()) {
            return "仅提示，不接管三星通话按钮";
        }
        return reason;
    }

    static String compactText(DecisionResult result) {
        String title = title(result);
        if (!isRisk(result)) {
            return title;
        }
        String detail = detail(result)
                .replace("，仅本机提示", "")
                .replace("仅提示，不接管三星通话按钮", "")
                .trim();
        if (detail.isEmpty() || detail.equals(title)) {
            return title;
        }
        return detail + " · " + title;
    }

    static int topOffsetPx(int screenHeightPx, float density) {
        int minY = Math.round(MIN_TOP_DP * density);
        int maxY = Math.round(MAX_TOP_DP * density);
        int preferred = Math.round(screenHeightPx * PREFERRED_TOP_FRACTION);
        int controlTop = Math.round(screenHeightPx * CONTROL_TOP_FRACTION);
        int estimatedHeight = Math.round(ESTIMATED_HEIGHT_DP * density);
        int maxYByControls = controlTop - estimatedHeight;
        int y = Math.min(preferred, maxYByControls);
        if (y < minY) {
            y = minY;
        }
        if (y > maxY) {
            y = maxY;
        }
        return y;
    }

    static int maxWidthPx(int screenWidthPx, float density) {
        int side = Math.round(SIDE_MARGIN_DP * density);
        int max = Math.round(MAX_WIDTH_DP * density);
        int available = screenWidthPx - side * 2;
        if (available < max) {
            return Math.max(0, available);
        }
        return max;
    }

    private static boolean contains(String value, String token) {
        return value != null && value.contains(token);
    }
}
