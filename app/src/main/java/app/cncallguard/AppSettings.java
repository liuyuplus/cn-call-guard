package app.cncallguard;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

final class AppSettings {
    private static final String PREFS = "cn_call_guard";
    private static final String KEY_LAST_DECISION = "last_decision";
    private static final String KEY_DECISION_LOG = "decision_log";
    private static final String KEY_OVERLAY_STATUS = "overlay_status";
    private static final String KEY_ACTIVE_CALL_RESULT = "active_call_result";
    private static final String KEY_ALLOWLIST = "allowlist";
    private static final String KEY_BLOCKLIST = "blocklist";
    private static final String KEY_PREFIX_ONLINE_FALLBACK = "prefix_online_fallback";
    private static final int MAX_DECISION_LOG = 20;
    private static final long ACTIVE_CALL_RESULT_TTL_MS = 2 * 60 * 1000L;

    private AppSettings() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean notifyOnly(Context context) {
        return prefs(context).getBoolean("notify_only", true);
    }

    static boolean prefixOnlineFallbackEnabled(Context context) {
        return prefs(context).getBoolean(KEY_PREFIX_ONLINE_FALLBACK, false);
    }

    static void setPrefixOnlineFallbackEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PREFIX_ONLINE_FALLBACK, enabled).apply();
    }

    static String lastDecision(Context context) {
        return prefs(context).getString(KEY_LAST_DECISION, "还没有来电判定记录");
    }

    static String overlayStatus(Context context) {
        return prefs(context).getString(KEY_OVERLAY_STATUS, "还没有悬浮窗记录");
    }

    static void saveOverlayStatus(Context context, String status) {
        prefs(context).edit()
                .putString(KEY_OVERLAY_STATUS, status == null ? "未知状态" : status)
                .apply();
    }

    static void saveLastDecision(Context context, DecisionResult result) {
        String entry = System.currentTimeMillis()
                + "\t" + result.maskedNumber()
                + "\t" + result.summary();

        List<String> entries = decisionLog(context);
        entries.add(0, entry);
        while (entries.size() > MAX_DECISION_LOG) {
            entries.remove(entries.size() - 1);
        }

        prefs(context).edit()
                .putString(KEY_LAST_DECISION, result.maskedNumber() + " - " + result.summary())
                .putString(KEY_DECISION_LOG, joinLines(entries))
                .apply();
    }

    static void saveActiveCallResult(Context context, DecisionResult result) {
        prefs(context).edit()
                .putString(KEY_ACTIVE_CALL_RESULT, encodeDecisionResult(result, System.currentTimeMillis()))
                .apply();
    }

    static DecisionResult activeCallResult(Context context) {
        String value = prefs(context).getString(KEY_ACTIVE_CALL_RESULT, "");
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String[] parts = value.split("\t", -1);
        if (parts.length < 8) {
            return null;
        }
        long savedAt = parseLong(parts[7]);
        if (savedAt <= 0 || System.currentTimeMillis() - savedAt > ACTIVE_CALL_RESULT_TTL_MS) {
            clearActiveCallResult(context);
            return null;
        }
        return DecisionResult.fromOverlayExtras(
                decode(parts[0]),
                decode(parts[1]),
                decode(parts[2]),
                decode(parts[3]),
                decode(parts[4]),
                (int) parseLong(parts[5]),
                decode(parts[6])
        );
    }

    static void clearActiveCallResult(Context context) {
        prefs(context).edit().remove(KEY_ACTIVE_CALL_RESULT).apply();
    }

    static List<String> decisionLog(Context context) {
        return splitLines(prefs(context).getString(KEY_DECISION_LOG, ""));
    }

    static void clearDecisionLog(Context context) {
        prefs(context).edit()
                .remove(KEY_DECISION_LOG)
                .putString(KEY_LAST_DECISION, "还没有来电判定记录")
                .apply();
    }

    static List<String> allowRules(Context context) {
        return enabledRuleValues(allowUserRules(context));
    }

    static List<String> blockRules(Context context) {
        return enabledRuleValues(blockUserRules(context));
    }

    static List<UserRule> allowUserRules(Context context) {
        return readRules(prefs(context).getString(KEY_ALLOWLIST, ""));
    }

    static List<UserRule> blockUserRules(Context context) {
        return readRules(prefs(context).getString(KEY_BLOCKLIST, ""));
    }

    static void addAllowRule(Context context, String rule) {
        addAllowRule(context, rule, "");
    }

    static void addAllowRule(Context context, String rule, String note) {
        saveRule(context, KEY_ALLOWLIST, appendRule(allowUserRules(context), rule, note));
    }

    static void addBlockRule(Context context, String rule) {
        addBlockRule(context, rule, "");
    }

    static void addBlockRule(Context context, String rule, String note) {
        saveRule(context, KEY_BLOCKLIST, appendRule(blockUserRules(context), rule, note));
    }

    static void removeAllowRule(Context context, String rule) {
        saveRule(context, KEY_ALLOWLIST, removeRule(allowUserRules(context), rule));
    }

    static void removeBlockRule(Context context, String rule) {
        saveRule(context, KEY_BLOCKLIST, removeRule(blockUserRules(context), rule));
    }

    static void setAllowRuleEnabled(Context context, String rule, boolean enabled) {
        saveRule(context, KEY_ALLOWLIST, setRuleEnabled(allowUserRules(context), rule, enabled));
    }

    static void setBlockRuleEnabled(Context context, String rule, boolean enabled) {
        saveRule(context, KEY_BLOCKLIST, setRuleEnabled(blockUserRules(context), rule, enabled));
    }

    static void updateAllowRule(Context context, String originalRule, String newRule, String note, boolean enabled) {
        saveRule(context, KEY_ALLOWLIST, updateRule(allowUserRules(context), originalRule, newRule, note, enabled));
    }

    static void updateBlockRule(Context context, String originalRule, String newRule, String note, boolean enabled) {
        saveRule(context, KEY_BLOCKLIST, updateRule(blockUserRules(context), originalRule, newRule, note, enabled));
    }

    static boolean matchesAllowRule(Context context, String number) {
        return matchesRules(allowUserRules(context), number);
    }

    static boolean matchesBlockRule(Context context, String number) {
        return matchesRules(blockUserRules(context), number);
    }

    static String ruleSummary(Context context) {
        return summaryText(allowUserRules(context), "白名单")
                + "，"
                + summaryText(blockUserRules(context), "黑名单");
    }

    private static void saveRule(Context context, String key, List<UserRule> rules) {
        prefs(context).edit().putString(key, joinRuleLines(rules)).apply();
    }

    private static List<UserRule> appendRule(List<UserRule> rules, String rawRule, String note) {
        String rule = normalizeRule(rawRule);
        if (rule.isEmpty()) {
            return rules;
        }
        List<UserRule> next = new ArrayList<>();
        boolean updated = false;
        for (UserRule existing : rules) {
            if (existing.value.equals(rule)) {
                next.add(new UserRule(rule, note, true, existing.createdAtMillis));
                updated = true;
            } else {
                next.add(existing);
            }
        }
        if (!updated) {
            next.add(new UserRule(rule, note, true, System.currentTimeMillis()));
        }
        return next;
    }

    private static List<UserRule> removeRule(List<UserRule> rules, String rawRule) {
        String rule = normalizeRule(rawRule);
        List<UserRule> next = new ArrayList<>();
        for (UserRule existing : rules) {
            if (!existing.value.equals(rule)) {
                next.add(existing);
            }
        }
        return next;
    }

    private static List<UserRule> setRuleEnabled(List<UserRule> rules, String rawRule, boolean enabled) {
        String rule = normalizeRule(rawRule);
        List<UserRule> next = new ArrayList<>();
        for (UserRule existing : rules) {
            if (existing.value.equals(rule)) {
                next.add(new UserRule(existing.value, existing.note, enabled, existing.createdAtMillis));
            } else {
                next.add(existing);
            }
        }
        return next;
    }

    private static List<UserRule> updateRule(
            List<UserRule> rules,
            String originalRule,
            String newRawRule,
            String note,
            boolean enabled
    ) {
        String original = normalizeRule(originalRule);
        String nextRule = normalizeRule(newRawRule);
        if (nextRule.isEmpty()) {
            return rules;
        }

        List<UserRule> next = new ArrayList<>();
        boolean replaced = false;
        long now = System.currentTimeMillis();
        for (UserRule existing : rules) {
            if (existing.value.equals(original) && !replaced) {
                next.add(new UserRule(nextRule, note, enabled, existing.createdAtMillis));
                replaced = true;
            } else if (!existing.value.equals(nextRule)) {
                next.add(existing);
            }
        }
        if (!replaced) {
            next.add(new UserRule(nextRule, note, enabled, now));
        }
        return next;
    }

    private static boolean matchesRules(List<UserRule> rules, String number) {
        if (number == null || number.isEmpty()) {
            return false;
        }
        for (UserRule rule : rules) {
            if (!rule.enabled) {
                continue;
            }
            if (number.equals(rule.value) || number.startsWith(rule.value)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeRule(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replace(" ", "")
                .replace("-", "")
                .replace("(", "")
                .replace(")", "")
                .replace("，", ",")
                .trim();
        NormalizedNumber normalized = NumberNormalizer.normalize(cleaned);
        if (!normalized.hidden) {
            return normalized.normalized;
        }
        return cleaned;
    }

    private static List<UserRule> readRules(String value) {
        List<UserRule> result = new ArrayList<>();
        if (value == null || value.trim().isEmpty()) {
            return result;
        }
        if (!value.contains("\t")) {
            for (String legacyRule : splitCsv(value)) {
                result.add(new UserRule(legacyRule, "", true, 0));
            }
            return result;
        }

        String[] lines = value.split("\n");
        for (String line : lines) {
            UserRule rule = decodeRuleLine(line);
            if (rule != null && !containsRule(result, rule.value)) {
                result.add(rule);
            }
        }
        return result;
    }

    private static UserRule decodeRuleLine(String line) {
        if (line == null || line.trim().isEmpty()) {
            return null;
        }
        String[] parts = line.split("\t", -1);
        if (parts.length < 4) {
            String legacyRule = normalizeRule(line);
            return legacyRule.isEmpty() ? null : new UserRule(legacyRule, "", true, 0);
        }

        String rule = normalizeRule(decode(parts[0]));
        if (rule.isEmpty()) {
            return null;
        }
        boolean enabled = "1".equals(parts[1]);
        long createdAt = parseLong(parts[2]);
        String note = decode(parts[3]);
        return new UserRule(rule, note, enabled, createdAt);
    }

    private static List<String> splitCsv(String value) {
        List<String> result = new ArrayList<>();
        if (value == null || value.trim().isEmpty()) {
            return result;
        }
        String[] parts = value.replace("\n", ",").replace("，", ",").split(",");
        for (String part : parts) {
            String rule = normalizeRule(part);
            if (!rule.isEmpty() && !result.contains(rule)) {
                result.add(rule);
            }
        }
        return result;
    }

    private static String joinRuleLines(List<UserRule> values) {
        StringBuilder builder = new StringBuilder();
        for (UserRule value : values) {
            if (builder.length() > 0) {
                builder.append("\n");
            }
            builder.append(encode(value.value))
                    .append("\t")
                    .append(value.enabled ? "1" : "0")
                    .append("\t")
                    .append(value.createdAtMillis)
                    .append("\t")
                    .append(encode(value.note));
        }
        return builder.toString();
    }

    private static String encodeDecisionResult(DecisionResult result, long savedAt) {
        return encode(result.rawNumber)
                + "\t" + encode(result.normalizedNumber)
                + "\t" + encode(result.action)
                + "\t" + encode(result.label)
                + "\t" + encode(result.reason)
                + "\t" + result.confidence
                + "\t" + encode(result.source)
                + "\t" + savedAt;
    }

    private static List<String> enabledRuleValues(List<UserRule> values) {
        List<String> result = new ArrayList<>();
        for (UserRule value : values) {
            if (value.enabled) {
                result.add(value.value);
            }
        }
        return result;
    }

    private static boolean containsRule(List<UserRule> rules, String value) {
        for (UserRule rule : rules) {
            if (rule.value.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static String summaryText(List<UserRule> rules, String label) {
        int enabledCount = 0;
        for (UserRule rule : rules) {
            if (rule.enabled) {
                enabledCount++;
            }
        }
        if (enabledCount == rules.size()) {
            return rules.size() + " 个" + label;
        }
        return enabledCount + "/" + rules.size() + " 个" + label + "启用";
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (UnsupportedEncodingException exception) {
            throw new AssertionError(exception);
        }
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value == null ? "" : value, "UTF-8");
        } catch (IllegalArgumentException | UnsupportedEncodingException exception) {
            return "";
        }
    }

    private static List<String> splitLines(String value) {
        List<String> result = new ArrayList<>();
        if (value == null || value.trim().isEmpty()) {
            return result;
        }
        String[] lines = value.split("\n");
        for (String line : lines) {
            if (!line.trim().isEmpty()) {
                result.add(line);
            }
        }
        return result;
    }

    private static String joinLines(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (builder.length() > 0) {
                builder.append("\n");
            }
            builder.append(value);
        }
        return builder.toString();
    }
}
