package app.cncallguard;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class OfflineSeedRepository {
    private static final String DB_FILE_NAME = "cn_offline_seed.db";
    private static volatile String installedBuildId;

    private OfflineSeedRepository() {
    }

    static void warmUp(Context context) {
        try {
            ensureRawFile(context);
        } catch (Exception ignored) {
            // The decision engine fails open when the offline seed database is unavailable.
        }
    }

    static OfflineSeedHit findBest(Context context, NormalizedNumber number) {
        if (number == null || number.normalized.isEmpty()) {
            return null;
        }

        OfflineSeedHit exact = findNumberTag(context, number.normalized);
        if (exact != null) {
            return exact;
        }

        OfflineSeedHit official = findBuiltinOfficialShortcode(number.normalized);
        if (official != null) {
            return official;
        }

        OfflineSeedHit mvno = findMvno(context, number.normalized);
        if (mvno != null) {
            return mvno;
        }

        OfflineSeedHit areaCode = findAreaCode(context, number);
        if (areaCode != null) {
            return areaCode;
        }

        if (number.mainlandMobile) {
            OfflineSeedHit phoneLocation = findPhoneLocation(context, number.normalized);
            if (phoneLocation != null) {
                return phoneLocation;
            }
            return PrefixOnlineFallback.lookupCached(context, number.normalized);
        }

        return null;
    }

    static OfflineSeedStatus inspect(Context context) {
        SQLiteDatabase db = null;
        try {
            File seedDb = ensureRawFile(context);
            db = openSeedDb(context);
            int phonePrefixCount = metadataInt(db, "phone_prefix_count", "phone_location_prefix");
            int areaCodeCount = metadataInt(db, "area_code_count", "area_code");
            int markedCount = metadataInt(db, "marked_count", "number_tag WHERE marked = 1");
            int commonCount = metadataInt(db, "common_count", "number_tag WHERE marked = 0");
            int mvnoCount = metadataInt(db, "mvno_count", "mvno_prefix");
            String buildId = metadataText(db, "build_id");
            int schemaVersion = parseInt(metadataText(db, "schema_version"));

            boolean ok = phonePrefixCount > 0
                    && areaCodeCount > 0
                    && markedCount > 0
                    && commonCount > 0
                    && mvnoCount > 0;
            String message = ok ? "" : "统一离线库为空或不可读";
            return new OfflineSeedStatus(
                    ok,
                    seedDb.length(),
                    schemaVersion,
                    buildId,
                    phonePrefixCount,
                    areaCodeCount,
                    markedCount,
                    commonCount,
                    mvnoCount,
                    message
            );
        } catch (Exception e) {
            return new OfflineSeedStatus(false, 0, 0, "", 0, 0, 0, 0, 0, e.getMessage());
        } finally {
            close(db);
        }
    }

    private static OfflineSeedHit findNumberTag(Context context, String number) {
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = openSeedDb(context);
            cursor = db.rawQuery(
                    "SELECT label, detail, source, confidence, marked "
                            + "FROM number_tag "
                            + "WHERE number = ? OR number = ? "
                            + "ORDER BY marked DESC LIMIT 1",
                    new String[]{number, "0" + number}
            );
            if (cursor.moveToFirst()) {
                return OfflineSeedHit.fromDatabase(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getInt(3),
                        cursor.getInt(4) == 1
                );
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            close(cursor);
            close(db);
        }
        return null;
    }

    private static OfflineSeedHit findMvno(Context context, String number) {
        if (number.length() != 11 || (!number.startsWith("170") && !number.startsWith("171"))) {
            return null;
        }
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = openSeedDb(context);
            cursor = db.rawQuery(
                    "SELECT location.province, location.city, location.carrier "
                            + "FROM mvno_prefix "
                            + "JOIN location ON location._id = mvno_prefix.location_id "
                            + "WHERE mvno_prefix.prefix = ? LIMIT 1",
                    new String[]{number.substring(2, 7)}
            );
            if (cursor.moveToFirst()) {
                String carrier = trim(cursor.getString(2));
                String label = joinLocation(cursor.getString(0), cursor.getString(1), carrier);
                String detail = formatCarrierDetail(carrier, true);
                return OfflineSeedHit.known(label, detail, "CN offline seed mvno_prefix");
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            close(cursor);
            close(db);
        }
        return null;
    }

    private static OfflineSeedHit findPhoneLocation(Context context, String number) {
        if (number.length() < 7 || number.length() > 11) {
            return null;
        }
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = openSeedDb(context);
            cursor = db.rawQuery(
                    "SELECT location.province, location.city, location.carrier "
                            + "FROM phone_location_prefix "
                            + "JOIN location ON location._id = phone_location_prefix.location_id "
                            + "WHERE phone_location_prefix.prefix = ? LIMIT 1",
                    new String[]{number.substring(0, 7)}
            );
            if (cursor.moveToFirst()) {
                String carrier = trim(cursor.getString(2));
                String label = joinLocation(cursor.getString(0), cursor.getString(1), carrier);
                String detail = formatCarrierDetail(carrier, false);
                return OfflineSeedHit.known(label, detail, "CN offline seed phone_location_prefix");
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            close(cursor);
            close(db);
        }
        return null;
    }

    private static OfflineSeedHit findAreaCode(Context context, NormalizedNumber number) {
        if (number.international || number.normalized.length() < 3 || !number.normalized.startsWith("0")) {
            return null;
        }
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = openSeedDb(context);
            cursor = db.rawQuery(
                    "SELECT location.province, location.city, location.carrier, area_code.area_code "
                            + "FROM area_code "
                            + "JOIN location ON location._id = area_code.location_id "
                            + "WHERE ? LIKE area_code.area_code || '%' "
                            + "ORDER BY LENGTH(area_code.area_code) DESC LIMIT 1",
                    new String[]{number.normalized}
            );
            if (cursor.moveToFirst()) {
                String province = trim(cursor.getString(0));
                String city = trim(cursor.getString(1));
                String areaCode = cursor.getString(3);
                String place = joinLocation(province, city, "");
                if (number.normalized.length() > areaCode.length()) {
                    String localPart = number.normalized.substring(areaCode.length());
                    if (isPossibleServiceHotline(localPart)) {
                        OfflineSeedHit hotline = findNumberTag(context, localPart);
                        if (hotline == null) {
                            hotline = findBuiltinOfficialShortcode(localPart);
                        }
                        if (hotline != null) {
                            String shortCity = shortPlaceLabel(province, city);
                            String combinedLabel = shortCity.isEmpty()
                                    ? hotline.label
                                    : hotline.label + " · " + shortCity;
                            String combinedDetail = place + " · 固定区号 " + areaCode;
                            return OfflineSeedHit.fromDatabase(
                                    combinedLabel,
                                    combinedDetail,
                                    hotline.source + " + area_code",
                                    hotline.confidence,
                                    hotline.marked
                            );
                        }
                    }
                }
                return OfflineSeedHit.known(place, "固定电话区号 " + areaCode, "CN offline seed area_code");
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            close(cursor);
            close(db);
        }
        return null;
    }

    private static boolean isPossibleServiceHotline(String localPart) {
        if (localPart == null || localPart.length() < 5 || localPart.length() > 6) {
            return false;
        }
        return localPart.startsWith("95")
                || localPart.startsWith("96")
                || localPart.startsWith("100")
                || localPart.startsWith("123");
    }

    static OfflineSeedHit findBuiltinOfficialShortcode(String number) {
        if (number == null || number.isEmpty()) {
            return null;
        }
        switch (number) {
            case "96110":
                return OfflineSeedHit.known("国家反诈中心", "反诈预警劝阻专线，建议接听", "内置政务短号");
            case "12123":
                return OfflineSeedHit.known("交管服务热线", "公安交通管理语音服务热线", "内置政务短号");
            case "10099":
                return OfflineSeedHit.known("中国广电", "中国广电官方客服热线", "内置常用短号");
            case "95311":
                return OfflineSeedHit.known("中通快递", "快递官方客服热线", "内置常用短号");
            case "95320":
                return OfflineSeedHit.known("极兔速递", "快递官方客服热线", "内置常用短号");
            case "95316":
                return OfflineSeedHit.known("德邦快递", "快递官方客服热线", "内置常用短号");
            case "950616":
                return OfflineSeedHit.known("京东物流", "快递官方客服热线", "内置常用短号");
            default:
                return null;
        }
    }

    private static SQLiteDatabase openSeedDb(Context context) throws Exception {
        File dbFile = ensureRawFile(context);
        return SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
    }

    private static File ensureRawFile(Context context) throws Exception {
        File dir = new File(context.getNoBackupFilesDir(), "offline_seed");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("Cannot create offline seed directory");
        }
        File file = new File(dir, DB_FILE_NAME);
        String bundledBuildId = readBundledBuildId(context);
        if (file.exists()
                && file.length() > 0
                && bundledBuildId.equals(installedBuildId)) {
            return file;
        }
        if (file.exists()
                && file.length() > 0
                && bundledBuildId.equals(readInstalledBuildId(file))) {
            installedBuildId = bundledBuildId;
            return file;
        }

        InputStream input = context.getResources().openRawResource(R.raw.cn_offline_seed);
        File temp = new File(dir, DB_FILE_NAME + ".tmp");
        FileOutputStream output = new FileOutputStream(temp);
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        output.close();
        input.close();
        if (file.exists() && !file.delete()) {
            throw new IllegalStateException("Cannot replace offline seed database");
        }
        if (!temp.renameTo(file)) {
            throw new IllegalStateException("Cannot install offline seed database");
        }
        installedBuildId = bundledBuildId;
        return file;
    }

    private static String readBundledBuildId(Context context) throws Exception {
        InputStream input = context.getResources().openRawResource(R.raw.cn_offline_seed_build_id);
        try {
            byte[] buffer = new byte[128];
            int read = input.read(buffer);
            if (read <= 0) {
                throw new IllegalStateException("Bundled offline seed build id is empty");
            }
            return new String(buffer, 0, read, StandardCharsets.UTF_8).trim();
        } finally {
            input.close();
        }
    }

    private static String readInstalledBuildId(File dbFile) {
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            return metadataText(db, "build_id");
        } catch (Exception ignored) {
            return "";
        } finally {
            close(db);
        }
    }

    private static int metadataInt(SQLiteDatabase db, String key, String fallbackTableExpression) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT value FROM metadata WHERE key = ? LIMIT 1", new String[]{key});
            if (cursor.moveToFirst()) {
                return Integer.parseInt(cursor.getString(0));
            }
        } catch (Exception ignored) {
        } finally {
            close(cursor);
        }
        return countRows(db, fallbackTableExpression);
    }

    private static String metadataText(SQLiteDatabase db, String key) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT value FROM metadata WHERE key = ? LIMIT 1", new String[]{key});
            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception ignored) {
        } finally {
            close(cursor);
        }
        return "";
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static int countRows(SQLiteDatabase db, String tableExpression) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT COUNT(*) FROM " + tableExpression, null);
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception ignored) {
            return 0;
        } finally {
            close(cursor);
        }
        return 0;
    }

    static String joinLocation(String province, String city, String carrier) {
        String safeProvince = trim(province);
        String normalizedCity = normalizeCity(safeProvince, trim(city));
        if (safeProvince.isEmpty() && normalizedCity.isEmpty()) {
            return "未知归属地";
        }
        String place;
        if (isMunicipality(safeProvince) && samePlace(safeProvince, normalizedCity)) {
            place = ensureProvinceSuffix(safeProvince);
        } else {
            place = ensureProvinceSuffix(safeProvince) + normalizedCity;
        }
        String shortCarrier = shortCarrierName(carrier);
        return shortCarrier.isEmpty() ? place : place + " · " + shortCarrier;
    }

    static String shortPlaceLabel(String province, String city) {
        String safeProvince = trim(province);
        String normalizedCity = normalizeCity(safeProvince, trim(city));
        if (!normalizedCity.isEmpty()) {
            return normalizedCity;
        }
        return ensureProvinceSuffix(safeProvince);
    }

    static String shortCarrierName(String carrier) {
        String value = trim(carrier);
        if (value.isEmpty() || "未知运营商".equals(value)) {
            return "";
        }
        if (value.contains("广电")) {
            return value.contains("虚拟") ? "广电虚商" : "广电";
        }
        if (value.contains("移动")) {
            return value.contains("虚拟") ? "移动虚商" : "移动";
        }
        if (value.contains("联通")) {
            return value.contains("虚拟") ? "联通虚商" : "联通";
        }
        if (value.contains("电信")) {
            return value.contains("虚拟") ? "电信虚商" : "电信";
        }
        return value;
    }

    static String formatCarrierDetail(String carrier, boolean mvno) {
        String value = trim(carrier);
        if (mvno) {
            return value.isEmpty() ? "虚拟运营商 · 离线号段识别" : "虚拟运营商 · " + value;
        }
        if (value.isEmpty() || "未知运营商".equals(value)) {
            return "离线手机号段识别";
        }
        if (value.equals("移动") || value.equals("联通") || value.equals("电信")) {
            return "中国" + value + " · 离线号段识别";
        }
        return value + " · 离线号段识别";
    }

    private static String normalizeCity(String province, String city) {
        if (city.isEmpty()) {
            return "";
        }
        if ("河南".equals(province) && isNanyangCountyLevelName(city)) {
            return "南阳市";
        }
        return ensureCitySuffix(city);
    }

    private static boolean isNanyangCountyLevelName(String city) {
        switch (city) {
            case "南阳":
            case "宛城":
            case "卧龙":
            case "南召":
            case "方城":
            case "西峡":
            case "镇平":
            case "内乡":
            case "淅川":
            case "社旗":
            case "唐河":
            case "新野":
            case "桐柏":
            case "邓州":
                return true;
            default:
                return false;
        }
    }

    private static String ensureCitySuffix(String value) {
        String trimmed = trim(value);
        if (trimmed.isEmpty()
                || trimmed.endsWith("市")
                || trimmed.endsWith("自治州")
                || trimmed.endsWith("盟")
                || trimmed.endsWith("地区")
                || trimmed.endsWith("特别行政区")) {
            return trimmed;
        }
        return trimmed + "市";
    }

    private static String ensureProvinceSuffix(String value) {
        String trimmed = trim(value);
        if (trimmed.isEmpty()
                || trimmed.endsWith("省")
                || trimmed.endsWith("市")
                || trimmed.endsWith("自治区")
                || trimmed.endsWith("特别行政区")) {
            return trimmed;
        }
        switch (trimmed) {
            case "北京":
            case "上海":
            case "天津":
            case "重庆":
                return trimmed + "市";
            case "内蒙古":
            case "西藏":
                return trimmed + "自治区";
            case "广西":
                return "广西壮族自治区";
            case "宁夏":
                return "宁夏回族自治区";
            case "新疆":
                return "新疆维吾尔自治区";
            case "香港":
            case "澳门":
                return trimmed + "特别行政区";
            default:
                return trimmed + "省";
        }
    }

    private static boolean isMunicipality(String province) {
        return "北京".equals(province)
                || "上海".equals(province)
                || "天津".equals(province)
                || "重庆".equals(province);
    }

    private static boolean samePlace(String province, String city) {
        return ensureCitySuffix(province).equals(ensureCitySuffix(city));
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static void close(Cursor cursor) {
        if (cursor != null) {
            cursor.close();
        }
    }

    private static void close(SQLiteDatabase db) {
        if (db != null) {
            db.close();
        }
    }
}
