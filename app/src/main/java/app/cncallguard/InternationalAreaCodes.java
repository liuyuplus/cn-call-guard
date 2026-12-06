package app.cncallguard;

/**
 * Offline international calling code table for non-+86 incoming numbers.
 * Matches longest prefix first (3-digit -> 2-digit -> 1-digit).
 */
final class InternationalAreaCodes {
    private static final String[][] PREFIXES = {
            // Greater China & East/SE Asia
            {"852", "中国香港"},
            {"853", "中国澳门"},
            {"886", "中国台湾"},
            {"81", "日本"},
            {"82", "韩国"},
            {"84", "越南"},
            {"855", "柬埔寨"},
            {"856", "老挝"},
            {"60", "马来西亚"},
            {"62", "印度尼西亚"},
            {"63", "菲律宾"},
            {"65", "新加坡"},
            {"66", "泰国"},
            {"95", "缅甸"},
            {"91", "印度"},
            {"92", "巴基斯坦"},
            {"94", "斯里兰卡"},
            {"977", "尼泊尔"},
            {"976", "蒙古"},
            // Oceania
            {"61", "澳大利亚"},
            {"64", "新西兰"},
            // Europe
            {"44", "英国"},
            {"33", "法国"},
            {"49", "德国"},
            {"39", "意大利"},
            {"34", "西班牙"},
            {"31", "荷兰"},
            {"32", "比利时"},
            {"41", "瑞士"},
            {"43", "奥地利"},
            {"45", "丹麦"},
            {"46", "瑞典"},
            {"47", "挪威"},
            {"48", "波兰"},
            {"351", "葡萄牙"},
            {"353", "爱尔兰"},
            {"358", "芬兰"},
            {"30", "希腊"},
            {"420", "捷克"},
            {"36", "匈牙利"},
            {"380", "乌克兰"},
            {"7", "俄罗斯/哈萨克斯坦"},
            // Middle East & Africa
            {"971", "阿联酋"},
            {"966", "沙特阿拉伯"},
            {"972", "以色列"},
            {"90", "土耳其"},
            {"20", "埃及"},
            {"27", "南非"},
            {"234", "尼日利亚"},
            {"254", "肯尼亚"},
            // Americas
            {"1", "美国/加拿大"},
            {"52", "墨西哥"},
            {"55", "巴西"},
            {"54", "阿根廷"},
            {"56", "智利"},
            {"57", "哥伦比亚"},
            {"51", "秘鲁"},
    };

    private InternationalAreaCodes() {
    }

    static String lookupRegion(String rawOrNormalized, String digitsOnly) {
        String digits = extractInternationalDigits(rawOrNormalized, digitsOnly);
        if (digits.isEmpty()) {
            return "";
        }
        String bestRegion = "";
        int bestLen = 0;
        for (String[] entry : PREFIXES) {
            String code = entry[0];
            if (digits.startsWith(code) && code.length() > bestLen) {
                bestLen = code.length();
                bestRegion = entry[1];
            }
        }
        return bestRegion;
    }

    private static String extractInternationalDigits(String raw, String digitsOnly) {
        String source = digitsOnly == null ? "" : digitsOnly;
        if (source.startsWith("00") && source.length() > 2) {
            return source.substring(2);
        }
        if (raw != null && raw.trim().startsWith("+")) {
            return source;
        }
        return source;
    }
}
