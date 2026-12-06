package app.cncallguard;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CallPageTextExtractorTest {
    @Test
    public void extractsContactNameAndNumberFromSamsungCallPageText() {
        CallPageTextExtractor.Result result = CallPageTextExtractor.extract(Arrays.asList(
                "接听",
                "王师傅",
                "+86 138 0013 8000",
                "拒绝"
        ));

        assertEquals("王师傅", result.displayText);
        assertEquals("+86 138 0013 8000", result.numberText);
    }

    @Test
    public void ignoresPhoneUiControlsForDisplayText() {
        CallPageTextExtractor.Result result = CallPageTextExtractor.extract(Arrays.asList(
                "滑动接听",
                "快捷回复",
                "河南省南阳市",
                "挂断"
        ));

        assertEquals("河南省南阳市", result.displayText);
        assertEquals("", result.numberText);
        assertTrue(CallPageTextExtractor.isLikelyLocationText(result.displayText));
    }

    @Test
    public void doesNotTreatShortButtonDigitsAsPhoneNumber() {
        CallPageTextExtractor.Result result = CallPageTextExtractor.extract(Arrays.asList(
                "SIM 1",
                "00:12",
                "键盘"
        ));

        assertTrue(result.isEmpty());
    }

    @Test
    public void detectsUsefulServiceNumbers() {
        assertFalse(CallPageTextExtractor.phoneNumberCandidate("10086").isEmpty());
        assertFalse(CallPageTextExtractor.phoneNumberCandidate("0377-1234567").isEmpty());
        assertFalse(CallPageTextExtractor.phoneNumberCandidate("手机 +86 138 0013 8000").isEmpty());
        assertTrue(CallPageTextExtractor.phoneNumberCandidate("21:11:05").isEmpty());
    }
}
