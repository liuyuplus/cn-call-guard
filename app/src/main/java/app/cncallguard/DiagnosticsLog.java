package app.cncallguard;

import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DiagnosticsLog {
    static final String TAG = "CNCallGuard";
    private static final int MAX_RECENT_ENTRIES = 40;
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{8,}");
    private static final ArrayDeque<String> RECENT_ENTRIES = new ArrayDeque<>(MAX_RECENT_ENTRIES);

    private DiagnosticsLog() {
    }

    static void info(String message) {
        String safeMessage = message == null ? "" : message;
        Log.i(TAG, safeMessage);
        appendRecent("I", safeMessage);
    }

    static void warn(String message) {
        String safeMessage = message == null ? "" : message;
        Log.w(TAG, safeMessage);
        appendRecent("W", safeMessage);
    }

    static synchronized String recentEntriesText() {
        if (RECENT_ENTRIES.isEmpty()) {
            return "(暂无本次运行日志)";
        }
        StringBuilder builder = new StringBuilder();
        for (String entry : RECENT_ENTRIES) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(entry);
        }
        return builder.toString();
    }

    static String sanitizeForReport(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        Matcher matcher = LONG_DIGITS.matcher(message);
        StringBuffer buffer = new StringBuffer(message.length());
        while (matcher.find()) {
            String digits = matcher.group();
            String masked;
            if (digits.length() == 11) {
                masked = digits.substring(0, 3) + "****" + digits.substring(7);
            } else {
                masked = digits.substring(0, 3) + "****" + digits.substring(digits.length() - 3);
            }
            matcher.appendReplacement(buffer, masked);
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private static synchronized void appendRecent(String level, String message) {
        String time = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = time + " [" + level + "] " + sanitizeForReport(message);
        if (RECENT_ENTRIES.size() >= MAX_RECENT_ENTRIES) {
            RECENT_ENTRIES.removeFirst();
        }
        RECENT_ENTRIES.addLast(line);
    }
}
