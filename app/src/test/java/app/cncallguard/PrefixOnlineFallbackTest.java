package app.cncallguard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class PrefixOnlineFallbackTest {
    @Test
    public void parses360ProvinceCityAndCarrierResponse() {
        String json = "{\"code\":0,\"data\":{\"province\":\"\\u6e56\\u5317\",\"city\":\"\\u6b66\\u6c49\",\"sp\":\"\\u7535\\u4fe1\"}}";
        PrefixOnlineFallback.LookupResult result = PrefixOnlineFallback.parse360Response(json);

        assertNotNull(result);
        assertEquals("湖北", result.province);
        assertEquals("武汉", result.city);
        assertEquals("电信", result.carrier);
        assertEquals("湖北省武汉市 · 电信", OfflineSeedRepository.joinLocation(result.province, result.city, result.carrier));
    }

    @Test
    public void parses360MunicipalityWithEmptyCity() {
        String json = "{\"code\":0,\"data\":{\"province\":\"\\u5317\\u4eac\",\"city\":\"\",\"sp\":\"\\u8054\\u901a\"}}";
        PrefixOnlineFallback.LookupResult result = PrefixOnlineFallback.parse360Response(json);

        assertNotNull(result);
        assertEquals("北京市 · 联通", OfflineSeedRepository.joinLocation(result.province, result.city, result.carrier));
    }

    @Test
    public void rejectsErrorOrEmpty360Response() {
        assertNull(PrefixOnlineFallback.parse360Response("{\"code\":1,\"data\":{}}"));
        assertNull(PrefixOnlineFallback.parse360Response("{\"code\":0,\"data\":{\"province\":\"\",\"city\":\"\"}}"));
        assertNull(PrefixOnlineFallback.parse360Response(""));
    }

    @Test
    public void validatesStrictSevenDigitPrefixOnly() {
        assertEquals("1921000", PrefixOnlineFallback.validPrefix7("19210001234"));
        assertEquals("", PrefixOnlineFallback.validPrefix7("96110"));
        assertEquals("", PrefixOnlineFallback.validPrefix7("01082704679"));
        assertEquals("", PrefixOnlineFallback.validPrefix7("192100"));
    }

    @Test
    public void resolvesInternationalCallingRegions() {
        assertEquals("中国香港", InternationalAreaCodes.lookupRegion("+85291234567", "85291234567"));
        assertEquals("中国台湾", InternationalAreaCodes.lookupRegion("00886912345678", "00886912345678"));
        assertEquals("美国/加拿大", InternationalAreaCodes.lookupRegion("+14155550199", "14155550199"));
        assertEquals("日本", InternationalAreaCodes.lookupRegion("+81312345678", "81312345678"));
        assertEquals("英国", InternationalAreaCodes.lookupRegion("+442079460192", "442079460192"));
    }

    @Test
    public void resolvesLayer3CarrierFallbackForNewPrefixes() {
        assertEquals("中国广电", MobileCarrierFallback.lookupCarrier("19299990001"));
        assertEquals("中国联通", MobileCarrierFallback.lookupCarrier("19699990001"));
        assertEquals("中国移动", MobileCarrierFallback.lookupCarrier("19799990001"));
        assertEquals("电信虚商", MobileCarrierFallback.lookupCarrier("16299990001"));
        assertEquals("移动虚商", MobileCarrierFallback.lookupCarrier("17059990001"));
    }
}
