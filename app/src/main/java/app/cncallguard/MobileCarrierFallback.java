package app.cncallguard;

/**
 * Deterministic mainland mobile carrier lookup from 3/4-digit prefixes
 * (aligned with Google libphonenumber resources/carrier/zh/86.txt).
 * Used as Layer-3 graceful fallback when a brand-new 7-digit block is not yet in offline DB.
 */
final class MobileCarrierFallback {
    private static final String[][] PREFIXES = {
            // 4-digit MVNO & specific prefixes
            {"1700", "电信虚商"},
            {"1701", "电信虚商"},
            {"1702", "电信虚商"},
            {"1703", "移动虚商"},
            {"1704", "联通虚商"},
            {"1705", "移动虚商"},
            {"1706", "移动虚商"},
            {"1707", "联通虚商"},
            {"1708", "联通虚商"},
            {"1709", "联通虚商"},
            // 3-digit carrier allocations
            {"130", "中国联通"}, {"131", "中国联通"}, {"132", "中国联通"},
            {"133", "中国电信"},
            {"134", "中国移动"}, {"135", "中国移动"}, {"136", "中国移动"},
            {"137", "中国移动"}, {"138", "中国移动"}, {"139", "中国移动"},
            {"145", "中国联通"}, {"147", "中国移动"}, {"149", "中国电信"},
            {"150", "中国移动"}, {"151", "中国移动"}, {"152", "中国移动"},
            {"153", "中国电信"},
            {"155", "中国联通"}, {"156", "中国联通"},
            {"157", "中国移动"}, {"158", "中国移动"}, {"159", "中国移动"},
            {"161", "中国广电"}, {"162", "电信虚商"}, {"165", "移动虚商"},
            {"166", "中国联通"}, {"167", "联通虚商"},
            {"171", "联通虚商"}, {"172", "中国移动"}, {"173", "中国电信"},
            {"174", "中国电信"}, {"175", "中国联通"}, {"176", "中国联通"},
            {"177", "中国电信"}, {"178", "中国移动"},
            {"180", "中国电信"}, {"181", "中国电信"},
            {"182", "中国移动"}, {"183", "中国移动"}, {"184", "中国移动"},
            {"185", "中国联通"}, {"186", "中国联通"},
            {"187", "中国移动"}, {"188", "中国移动"}, {"189", "中国电信"},
            {"190", "中国电信"}, {"191", "中国电信"}, {"192", "中国广电"},
            {"193", "中国电信"}, {"195", "中国移动"}, {"196", "中国联通"},
            {"197", "中国移动"}, {"198", "中国移动"}, {"199", "中国电信"},
    };

    private MobileCarrierFallback() {
    }

    static String lookupCarrier(String normalizedMobile) {
        if (normalizedMobile == null || normalizedMobile.length() != 11 || !normalizedMobile.startsWith("1")) {
            return "";
        }
        String best = "";
        int bestLen = 0;
        for (String[] entry : PREFIXES) {
            if (normalizedMobile.startsWith(entry[0]) && entry[0].length() > bestLen) {
                bestLen = entry[0].length();
                best = entry[1];
            }
        }
        return best;
    }
}
