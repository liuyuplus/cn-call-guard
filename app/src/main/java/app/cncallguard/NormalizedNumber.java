package app.cncallguard;

final class NormalizedNumber {
    final String raw;
    final String normalized;
    final boolean hidden;
    final boolean international;
    final boolean mainlandMobile;
    final boolean service400;
    final boolean service95;

    NormalizedNumber(
            String raw,
            String normalized,
            boolean hidden,
            boolean international,
            boolean mainlandMobile,
            boolean service400,
            boolean service95
    ) {
        this.raw = raw == null ? "" : raw;
        this.normalized = normalized == null ? "" : normalized;
        this.hidden = hidden;
        this.international = international;
        this.mainlandMobile = mainlandMobile;
        this.service400 = service400;
        this.service95 = service95;
    }

    String typeLabel() {
        if (hidden) {
            return "隐藏或未知号码";
        }
        if (international) {
            return "境外号码";
        }
        if (service400) {
            return "400/800 服务号";
        }
        if (service95) {
            return "95 服务号";
        }
        if (mainlandMobile) {
            return "大陆手机号";
        }
        if (normalized.startsWith("0")) {
            return "固定电话或区号号码";
        }
        return "普通号码";
    }
}
