package app.cncallguard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class OfflineSeedRepositoryTest {
    @Test
    public void joinsLocationWithShortCarrierForMobileAndOmitsForLandline() {
        assertEquals("湖北省武汉市 · 电信", OfflineSeedRepository.joinLocation("湖北", "武汉", "电信"));
        assertEquals("北京市 · 联通", OfflineSeedRepository.joinLocation("北京", "北京", "联通"));
        assertEquals("江苏省南京市 · 联通虚商", OfflineSeedRepository.joinLocation("江苏", "南京", "联通虚拟运营商"));
        assertEquals("广东省深圳市", OfflineSeedRepository.joinLocation("广东", "深圳", ""));
        assertEquals("河南省南阳市 · 移动", OfflineSeedRepository.joinLocation("河南", "邓州", "移动"));
    }

    @Test
    public void resolvesBuiltinOfficialShortcodes() {
        OfflineSeedHit antiFraud = OfflineSeedRepository.findBuiltinOfficialShortcode("96110");
        assertNotNull(antiFraud);
        assertEquals("国家反诈中心", antiFraud.label);

        OfflineSeedHit traffic = OfflineSeedRepository.findBuiltinOfficialShortcode("12123");
        assertNotNull(traffic);
        assertEquals("交管服务热线", traffic.label);

        assertNull(OfflineSeedRepository.findBuiltinOfficialShortcode("13800138000"));
    }

    @Test
    public void avoidsDuplicatingPolicySuffix() {
        assertEquals(
                "命中常用号码库，仅展示不拦截",
                CallDecisionEngine.appendPolicySuffix("命中常用号码库，仅展示不拦截", "，仅展示不拦截", "仅展示不拦截")
        );
        assertEquals(
                "中国电信 · 离线号段识别，仅展示不拦截",
                CallDecisionEngine.appendPolicySuffix("中国电信 · 离线号段识别", "，仅展示不拦截", "仅展示不拦截")
        );
    }
}
