package app.cncallguard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DecisionResultTest {
    @Test
    public void notifyResultUsesNotifyActionText() {
        DecisionResult result = DecisionResult.notify(
                "+8613800138000",
                "13800138000",
                "北京 · 移动",
                "命中手机号归属地库，仅展示不拦截",
                30,
                "test"
        );

        assertTrue(result.shouldNotify());
        assertEquals("仅提示", result.actionText());
        assertEquals("138****8000", result.maskedNumber());
    }

    @Test
    public void allowResultDoesNotNotify() {
        DecisionResult result = DecisionResult.allow(
                "13800138000",
                "13800138000",
                "白名单",
                "命中用户白名单",
                "test"
        );

        assertFalse(result.shouldNotify());
        assertEquals("放行", result.actionText());
    }
}
