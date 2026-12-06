package app.cncallguard;

import java.util.List;

final class CallPageTextExtractor {
    private CallPageTextExtractor() {
    }

    static Result extract(List<String> visibleTexts) {
        if (visibleTexts == null || visibleTexts.isEmpty()) {
            return Result.empty();
        }

        String numberText = "";
        String displayText = "";
        for (String value : visibleTexts) {
            String clean = sanitize(value);
            if (clean.isEmpty()) {
                continue;
            }
            if (numberText.isEmpty()) {
                String candidateNumber = phoneNumberCandidate(clean);
                if (!candidateNumber.isEmpty()) {
                    numberText = candidateNumber;
                }
            }
            if (displayText.isEmpty() && isDisplayTextCandidate(clean)) {
                displayText = clean;
            }
            if (!numberText.isEmpty() && !displayText.isEmpty()) {
                break;
            }
        }
        return new Result(numberText, displayText);
    }

    static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(value.length());
        boolean pendingSpace = false;
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            if (Character.isWhitespace(c) || c == '\u00a0') {
                pendingSpace = builder.length() > 0;
                continue;
            }
            if (pendingSpace) {
                builder.append(' ');
                pendingSpace = false;
            }
            builder.append(c);
        }
        return builder.toString().trim();
    }

    static String phoneNumberCandidate(String value) {
        String clean = sanitize(value);
        if (clean.contains(":") || countDigits(clean) < 5) {
            return "";
        }
        NormalizedNumber normalized = NumberNormalizer.normalize(clean);
        if (normalized.hidden || normalized.normalized.length() < 5) {
            return "";
        }
        return clean;
    }

    static boolean isDisplayTextCandidate(String value) {
        String clean = sanitize(value);
        if (clean.length() < 2 || clean.length() > 40) {
            return false;
        }
        if (!phoneNumberCandidate(clean).isEmpty()) {
            return false;
        }
        if (isUnknownLike(clean) || isControlText(clean)) {
            return false;
        }
        return containsLetterOrCjk(clean);
    }

    static boolean isLikelyLocationText(String value) {
        String clean = sanitize(value);
        if (clean.isEmpty()) {
            return false;
        }
        return clean.contains("中国")
                || clean.contains("大陆")
                || clean.contains("香港")
                || clean.contains("澳门")
                || clean.contains("台湾")
                || clean.contains("省")
                || clean.contains("自治区")
                || clean.contains("自治州")
                || clean.endsWith("市")
                || clean.endsWith("区")
                || clean.endsWith("县")
                || clean.endsWith("州")
                || clean.endsWith("盟");
    }

    private static boolean isUnknownLike(String value) {
        return value.contains("未知")
                || value.contains("隐藏")
                || value.equalsIgnoreCase("unknown")
                || value.equalsIgnoreCase("private number")
                || value.equalsIgnoreCase("no caller id");
    }

    private static boolean isControlText(String value) {
        String clean = value.replace(" ", "");
        if (clean.length() <= 1) {
            return true;
        }
        String[] exactControls = {
                "来电",
                "正在来电",
                "正在呼叫",
                "通话中",
                "电话",
                "手机",
                "联系人",
                "更多",
                "返回",
                "取消",
                "关闭",
                "SIM1",
                "SIM2",
                "CNCallGuard",
                "CN Call Guard",
                "仅提示",
                "风险",
                "放行"
        };
        for (String control : exactControls) {
            if (clean.equalsIgnoreCase(control)) {
                return true;
            }
        }

        String[] controlPhrases = {
                "接听",
                "拒绝",
                "挂断",
                "结束通话",
                "快捷回复",
                "信息",
                "提醒",
                "静音",
                "扬声器",
                "蓝牙",
                "保持",
                "录音",
                "键盘",
                "添加通话",
                "视频通话",
                "免提",
                "合并通话",
                "转接"
        };
        for (String phrase : controlPhrases) {
            if (clean.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsLetterOrCjk(String value) {
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                return true;
            }
            Character.UnicodeBlock block = Character.UnicodeBlock.of(c);
            if (block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                    || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                    || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS) {
                return true;
            }
        }
        return false;
    }

    private static int countDigits(String value) {
        int count = 0;
        for (int index = 0; index < value.length(); index++) {
            if (Character.isDigit(value.charAt(index))) {
                count++;
            }
        }
        return count;
    }

    static final class Result {
        final String numberText;
        final String displayText;

        Result(String numberText, String displayText) {
            this.numberText = numberText == null ? "" : numberText;
            this.displayText = displayText == null ? "" : displayText;
        }

        static Result empty() {
            return new Result("", "");
        }

        boolean isEmpty() {
            return numberText.isEmpty() && displayText.isEmpty();
        }

        String key() {
            return numberText + "|" + displayText;
        }
    }
}
