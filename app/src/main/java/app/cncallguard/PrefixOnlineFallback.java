package app.cncallguard;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layer-2 privacy-preserving prefix fallback:
 * Only ever transmits the 7-digit mobile prefix (last 4 digits replaced with 0000),
 * caches every resolved prefix permanently on device, and never blocks call screening.
 */
final class PrefixOnlineFallback {
    private static final String CACHE_PREFS = "cn_prefix_cache";
    private static final int TIMEOUT_MS = 1_500;
    private static final String ENDPOINT_TEMPLATE = "https://cx.shouji.360.cn/phonearea.php?number=%s0000";
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*(-?\\d+)");
    private static final Pattern PROVINCE_PATTERN = Pattern.compile("\"province\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern CITY_PATTERN = Pattern.compile("\"city\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern SP_PATTERN = Pattern.compile("\"sp\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "cn-prefix-fallback");
        thread.setDaemon(true);
        return thread;
    });

    interface Callback {
        void onResolved(DecisionResult updatedResult);
    }

    static final class LookupResult {
        final String province;
        final String city;
        final String carrier;

        LookupResult(String province, String city, String carrier) {
            this.province = province == null ? "" : province.trim();
            this.city = city == null ? "" : city.trim();
            this.carrier = carrier == null ? "" : carrier.trim();
        }

        boolean isValid() {
            return !province.isEmpty() || !city.isEmpty();
        }
    }

    private PrefixOnlineFallback() {
    }

    static OfflineSeedHit lookupCached(Context context, String normalizedNumber) {
        String prefix7 = validPrefix7(normalizedNumber);
        if (context == null || prefix7.isEmpty()) {
            return null;
        }
        String stored = cachePrefs(context).getString(prefix7, "");
        if (stored == null || stored.isEmpty()) {
            return null;
        }
        String[] parts = stored.split("\t", -1);
        if (parts.length < 3) {
            return null;
        }
        LookupResult parsed = new LookupResult(parts[0], parts[1], parts[2]);
        if (!parsed.isValid()) {
            return null;
        }
        return toHit(parsed, true);
    }

    static int cachedCount(Context context) {
        if (context == null) {
            return 0;
        }
        return cachePrefs(context).getAll().size();
    }

    static void clearCache(Context context) {
        if (context != null) {
            cachePrefs(context).edit().clear().apply();
        }
    }

    static boolean isEligibleForLookup(Context context, DecisionResult result) {
        if (context == null || result == null) {
            return false;
        }
        if (!AppSettings.prefixOnlineFallbackEnabled(context)) {
            return false;
        }
        return CallDecisionEngine.SOURCE_NEW_MOBILE_FALLBACK.equals(result.source)
                && !validPrefix7(result.normalizedNumber).isEmpty();
    }

    static void lookupAsync(Context context, String rawNumber, String normalizedNumber, Callback callback) {
        String prefix7 = validPrefix7(normalizedNumber);
        if (context == null || prefix7.isEmpty() || !AppSettings.prefixOnlineFallbackEnabled(context)) {
            return;
        }
        Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            OfflineSeedHit cached = lookupCached(appContext, normalizedNumber);
            if (cached != null) {
                deliver(rawNumber, normalizedNumber, cached, callback);
                return;
            }
            LookupResult fetched = fetchFrom360(prefix7);
            if (fetched == null || !fetched.isValid()) {
                DiagnosticsLog.info("Prefix online fallback returned no result for prefix " + prefix7);
                return;
            }
            saveCache(appContext, prefix7, fetched);
            DiagnosticsLog.info("Prefix online fallback cached " + prefix7 + " -> "
                    + fetched.province + "/" + fetched.city + "/" + fetched.carrier);
            deliver(rawNumber, normalizedNumber, toHit(fetched, false), callback);
        });
    }

    private static void deliver(String rawNumber, String normalizedNumber, OfflineSeedHit hit, Callback callback) {
        if (callback == null) {
            return;
        }
        DecisionResult updated = DecisionResult.notify(
                rawNumber,
                normalizedNumber,
                hit.label,
                CallDecisionEngine.appendPolicySuffix(hit.detail, "，仅展示不拦截", "仅展示不拦截"),
                hit.confidence,
                hit.source
        );
        new Handler(Looper.getMainLooper()).post(() -> callback.onResolved(updated));
    }

    private static OfflineSeedHit toHit(LookupResult result, boolean fromCache) {
        String label = OfflineSeedRepository.joinLocation(result.province, result.city, result.carrier);
        String baseDetail = OfflineSeedRepository.formatCarrierDetail(result.carrier, false);
        String detail = fromCache
                ? baseDetail.replace("离线号段识别", "前 7 位补查缓存")
                : baseDetail.replace("离线号段识别", "前 7 位联网补查并已缓存");
        return OfflineSeedHit.known(label, detail, "前 7 位补查缓存");
    }

    private static void saveCache(Context context, String prefix7, LookupResult result) {
        cachePrefs(context).edit()
                .putString(prefix7, result.province + "\t" + result.city + "\t" + result.carrier)
                .apply();
    }

    private static SharedPreferences cachePrefs(Context context) {
        return context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE);
    }

    static String validPrefix7(String normalizedNumber) {
        if (normalizedNumber == null || normalizedNumber.length() != 11 || !normalizedNumber.startsWith("1")) {
            return "";
        }
        for (int i = 0; i < 7; i++) {
            char c = normalizedNumber.charAt(i);
            if (c < '0' || c > '9') {
                return "";
            }
        }
        return normalizedNumber.substring(0, 7);
    }

    private static LookupResult fetchFrom360(String prefix7) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(String.format(ENDPOINT_TEMPLATE, prefix7));
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", "CNCallGuard/0.2");
            if (connection.getResponseCode() != 200) {
                return null;
            }
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null && body.length() < 4096) {
                    body.append(line);
                }
            }
            return parse360Response(body.toString());
        } catch (Exception exception) {
            DiagnosticsLog.warn("Prefix online fallback failed: " + exception.getClass().getSimpleName());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static LookupResult parse360Response(String body) {
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        Matcher codeMatcher = CODE_PATTERN.matcher(body);
        if (!codeMatcher.find() || !"0".equals(codeMatcher.group(1))) {
            return null;
        }
        String province = extractJsonString(PROVINCE_PATTERN, body);
        String city = extractJsonString(CITY_PATTERN, body);
        String sp = extractJsonString(SP_PATTERN, body);
        LookupResult result = new LookupResult(province, city, sp);
        return result.isValid() ? result : null;
    }

    private static String extractJsonString(Pattern pattern, String body) {
        Matcher matcher = pattern.matcher(body);
        if (!matcher.find()) {
            return "";
        }
        return unescapeJson(matcher.group(1));
    }

    static String unescapeJson(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\\' && i + 1 < input.length()) {
                char next = input.charAt(i + 1);
                if (next == 'u' && i + 5 < input.length()) {
                    try {
                        int codePoint = Integer.parseInt(input.substring(i + 2, i + 6), 16);
                        out.append((char) codePoint);
                        i += 5;
                        continue;
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (next == '"' || next == '\\' || next == '/') {
                    out.append(next);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }
}
