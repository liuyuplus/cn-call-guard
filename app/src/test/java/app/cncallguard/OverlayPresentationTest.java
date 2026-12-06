package app.cncallguard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayPresentationTest {
    @Test
    public void locationTitleDoesNotAppendConfidence() {
        DecisionResult result = DecisionResult.notify(
                "13800138000",
                "13800138000",
                "山东省济宁市",
                "命中手机号归属地库，仅展示不拦截",
                30,
                "test"
        );

        assertEquals("山东省济宁市", OverlayPresentation.title(result));
        assertEquals("命中手机号归属地库", OverlayPresentation.detail(result));
        assertEquals("仅提示", OverlayPresentation.badgeText(result));
        assertFalse(OverlayPresentation.isRisk(result));
    }

    @Test
    public void blacklistUsesShortTitleAndRiskBadge() {
        DecisionResult result = DecisionResult.notify(
                "13900000001",
                "13900000001",
                "黑名单",
                "命中用户黑名单，当前默认策略为仅提示",
                95,
                "用户规则"
        );

        assertEquals("黑名单", OverlayPresentation.title(result));
        assertEquals("命中用户黑名单", OverlayPresentation.detail(result));
        assertEquals("风险", OverlayPresentation.badgeText(result));
        assertTrue(OverlayPresentation.isRisk(result));
    }

    @Test
    public void serviceNumberTitleDoesNotTreatDianhuaAsRiskTitle() {
        DecisionResult result = DecisionResult.notify(
                "4008001018",
                "4008001018",
                "400/800 服务号",
                "企业服务号，建议识别但不拦截",
                45,
                "离线前缀规则"
        );

        assertEquals("400/800 服务号", OverlayPresentation.title(result));
        assertEquals("仅提示", OverlayPresentation.badgeText(result));
        assertFalse(OverlayPresentation.isRisk(result));
    }

    @Test
    public void emptyLabelFallsBackToDisplayNumber() {
        DecisionResult result = DecisionResult.notify(
                "13800138000",
                "13800138000",
                "   ",
                "",
                20,
                "test"
        );

        assertEquals("13800138000", OverlayPresentation.title(result));
        assertEquals("仅提示，不接管三星通话按钮", OverlayPresentation.detail(result));
    }

    @Test
    public void topOffsetStaysInCallerToControlGap() {
        int y = OverlayPresentation.topOffsetPx(3120, 3.5f);

        assertEquals(1123, y);
        assertTrue(y >= Math.round(220 * 3.5f));
        assertTrue(y <= Math.round(360 * 3.5f));
        assertTrue(y + Math.round(96 * 3.5f) <= Math.round(3120 * 0.48f));
    }

    @Test
    public void maxWidthLeavesSideMargins() {
        assertEquals(Math.round(340 * 3.5f), OverlayPresentation.maxWidthPx(1440, 3.5f));
        assertEquals(340, OverlayPresentation.maxWidthPx(400, 1f));
        assertEquals(272, OverlayPresentation.maxWidthPx(320, 1f));
    }

    @Test
    public void selectsMinimalMonochromeIconKindByCallerSemantics() {
        assertEquals(OverlayPresentation.ICON_PIN, OverlayPresentation.iconKind(
                DecisionResult.notify("13800138000", "13800138000", "湖北省武汉市 · 电信", "中国电信", 30, "CN offline seed phone_location_prefix")));
        assertEquals(OverlayPresentation.ICON_CHECK, OverlayPresentation.iconKind(
                DecisionResult.notify("96110", "96110", "国家反诈中心", "反诈预警", 30, "内置政务短号")));
        assertEquals(OverlayPresentation.ICON_GLOBE, OverlayPresentation.iconKind(
                DecisionResult.notify("+85291234567", "85291234567", "境外 · 中国香港", "国际区号", 65, "国际区号表")));
        assertEquals(OverlayPresentation.ICON_ALERT, OverlayPresentation.iconKind(
                DecisionResult.notify("01050876506", "01050876506", "诈骗", "命中离线骚扰标记库", 90, "PhoneNumber marked.db")));
    }
}
