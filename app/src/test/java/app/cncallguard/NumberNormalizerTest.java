package app.cncallguard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NumberNormalizerTest {
    @Test
    public void normalizesMainlandMobileFormats() {
        assertEquals("13800138000", NumberNormalizer.normalize("+8613800138000").normalized);
        assertEquals("13800138000", NumberNormalizer.normalize("008613800138000").normalized);
        assertEquals("13800138000", NumberNormalizer.normalize("86 138-0013-8000").normalized);
    }

    @Test
    public void detectsServicePrefixes() {
        NormalizedNumber service400 = NumberNormalizer.normalize("400-100-0000");
        assertTrue(service400.service400);
        assertFalse(service400.service95);

        NormalizedNumber service95 = NumberNormalizer.normalize("95188");
        assertTrue(service95.service95);
        assertFalse(service95.service400);
    }

    @Test
    public void detectsInternationalAndHiddenNumbers() {
        NormalizedNumber international = NumberNormalizer.normalize("+85212345678");
        assertTrue(international.international);
        assertFalse(international.hidden);
        assertEquals("境外号码", international.typeLabel());

        NormalizedNumber internationalWithExitCode = NumberNormalizer.normalize("0085212345678");
        assertTrue(internationalWithExitCode.international);
        assertEquals("境外号码", internationalWithExitCode.typeLabel());

        NormalizedNumber hidden = NumberNormalizer.normalize("");
        assertTrue(hidden.hidden);
        assertEquals("隐藏或未知号码", hidden.typeLabel());
    }

    @Test
    public void labelsNormalizedNumberTypes() {
        assertEquals("大陆手机号", NumberNormalizer.normalize("13800138000").typeLabel());
        assertEquals("400/800 服务号", NumberNormalizer.normalize("4008001018").typeLabel());
        assertEquals("95 服务号", NumberNormalizer.normalize("95188").typeLabel());
        assertEquals("固定电话或区号号码", NumberNormalizer.normalize("01050876506").typeLabel());
    }

    @Test
    public void stripsDomesticCarrierDialPrefixes() {
        assertEquals("13800138000", NumberNormalizer.normalize("1795113800138000").normalized);
        assertEquals("01082704679", NumberNormalizer.normalize("1791101082704679").normalized);
        assertEquals("18600000001", NumberNormalizer.normalize("1259318600000001").normalized);
        assertEquals("13800138000", NumberNormalizer.normalize("手机 +86 138 0013 8000").normalized);
    }
}
