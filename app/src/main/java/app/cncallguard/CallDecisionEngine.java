package app.cncallguard;

import android.content.Context;

final class CallDecisionEngine {
    static final String SOURCE_NEW_MOBILE_FALLBACK = "新号段运营商降级";

    private CallDecisionEngine() {
    }

    static DecisionResult evaluate(Context context, String rawNumber) {
        NormalizedNumber number = NumberNormalizer.normalize(rawNumber);

        if (number.hidden) {
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    "隐藏或未知号码",
                    "系统没有提供可识别号码，首版仅提示",
                    40,
                    "系统号码状态"
            );
        }

        if (AppSettings.matchesAllowRule(context, number.normalized)) {
            return DecisionResult.allow(
                    number.raw,
                    number.normalized,
                    "白名单",
                    "命中用户白名单",
                    "用户规则"
            );
        }

        if (AppSettings.matchesBlockRule(context, number.normalized)) {
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    "黑名单",
                    "命中用户黑名单，当前默认策略为仅提示",
                    95,
                    "用户规则"
            );
        }

        OfflineSeedHit seedHit = OfflineSeedRepository.findBest(context, number);
        if (seedHit != null) {
            if (seedHit.marked) {
                return DecisionResult.notify(
                        number.raw,
                        number.normalized,
                        seedHit.label,
                        appendPolicySuffix(seedHit.detail, "，当前默认策略为仅提示", "仅提示"),
                        seedHit.confidence,
                        seedHit.source
                );
            }
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    seedHit.label,
                    appendPolicySuffix(seedHit.detail, "，仅展示不拦截", "仅展示不拦截"),
                    seedHit.confidence,
                    seedHit.source
            );
        }

        if (number.international) {
            String region = InternationalAreaCodes.lookupRegion(number.raw, number.normalized);
            String label = region.isEmpty() ? "境外号码" : "境外 · " + region;
            String reason = region.isEmpty()
                    ? "非 +86 来电，当前默认策略为仅提示"
                    : "国际区号识别为" + region + "，当前默认策略为仅提示";
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    label,
                    reason,
                    65,
                    "国际区号表"
            );
        }

        if (number.service400) {
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    "400/800 服务号",
                    "企业服务号，建议识别但不拦截",
                    45,
                    "离线前缀规则"
            );
        }

        if (number.service95) {
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    "95 服务号",
                    "95 开头号码容易混杂营销与服务电话，首版仅提示",
                    55,
                    "离线前缀规则"
            );
        }

        if (number.mainlandMobile) {
            String carrier = MobileCarrierFallback.lookupCarrier(number.normalized);
            String label = carrier.isEmpty() ? "大陆新号段" : carrier + " · 新号段";
            boolean onlineEnabled = AppSettings.prefixOnlineFallbackEnabled(context);
            String reason = onlineEnabled
                    ? "离线库暂未收录，正仅传前 7 位补查归属地"
                    : "离线库暂未收录该前 7 位号段，仅展示不拦截";
            return DecisionResult.notify(
                    number.raw,
                    number.normalized,
                    label,
                    reason,
                    30,
                    SOURCE_NEW_MOBILE_FALLBACK
            );
        }

        return DecisionResult.allow(
                number.raw,
                number.normalized,
                "普通号码",
                "未命中拦截规则",
                "离线基础规则"
        );
    }

    static String appendPolicySuffix(String detail, String suffix, String existingToken) {
        String safeDetail = detail == null ? "" : detail.trim();
        if (safeDetail.isEmpty()) {
            return suffix.startsWith("，") ? suffix.substring(1) : suffix;
        }
        if (safeDetail.contains(existingToken)) {
            return safeDetail;
        }
        return safeDetail + suffix;
    }
}
