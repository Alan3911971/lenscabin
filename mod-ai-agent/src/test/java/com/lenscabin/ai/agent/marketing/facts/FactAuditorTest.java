package com.lenscabin.ai.agent.marketing.facts;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T4 阶段 A2 验收单测（设计稿 §5：≥12 例，覆盖数值/品牌/度数/价格/无来源/冲突）。
 * 纯逻辑测试，不启 Spring、不连库。
 */
class FactAuditorTest {

    private static final String P3 = "1.67防蓝光近视镜片";
    private static final String P5 = "商务钛金方形眼镜";
    private static final String P7 = "1.56变色镜片";

    private List<FactCard> catalog;

    @BeforeEach
    void setUp() {
        catalog = new ArrayList<>();
        // 商品 #3：品牌 明月 / 材质 板材 / 折射率 1.67 / 功能 防蓝光 / 度数 -8.00~+6.00 / 零售价 198 / 市场价 299 / 重量 0.025kg
        product(3L, P3, "brand", "明月");
        product(3L, P3, "material", "板材");
        product(3L, P3, "lens_refractive_index", "1.67");
        product(3L, P3, "lens_function", "防蓝光");
        product(3L, P3, "degree_range", "-8.00~+6.00");
        product(3L, P3, "retail_price", "198");
        product(3L, P3, "market_price", "299");
        product(3L, P3, "weight", "0.025");
        // 商品 #5：材质 纯钛 / 零售价 458
        product(5L, P5, "material", "纯钛");
        product(5L, P5, "retail_price", "458");
        // 商品 #7：折射率 1.56 / 功能 变色 / 零售价 298
        product(7L, P7, "lens_refractive_index", "1.56");
        product(7L, P7, "lens_function", "变色");
        product(7L, P7, "retail_price", "298");
        // ACTIVE 拼团 #9：原价 458 → 团价 380（≈8.3 折）
        activity(9L, P5, "original_price", "458");
        activity(9L, P5, "group_price", "380");
    }

    private void product(Long id, String name, String field, String value) {
        catalog.add(FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, field, name, value, null));
    }

    private void activity(Long id, String name, String field, String value) {
        catalog.add(FactCard.of(FactCard.TYPE_ACTIVITY, "lc_group_buy", id, field, name, value, null));
    }

    private FactAuditor auditor() {
        return new FactAuditor(catalog);
    }

    // ---------- 折射率 ----------

    @Test
    @DisplayName("1. 锚定商品折射率相等 → matched，factId 指到商品行+字段")
    void matchedRefractiveAnchored() {
        FactAuditReport r = auditor().audit(2, "【新品】" + P3 + "，折射率 1.67 清晰视界");
        assertTrue(hasMatched(r, "1.67", "product:lc_merchant_product:3:lens_refractive_index"), r.summary());
        assertFalse(hasUnsourced(r, "1.67"), r.summary());
    }

    @Test
    @DisplayName("2. 锚定商品折射率不符（1.74 vs 实际 1.67）→ contradicted（设计稿验收反例）")
    void contradictedRefractiveAnchored() {
        FactAuditReport r = auditor().audit(2, P3 + " 升级超薄 1.74 体验");
        assertEquals(1, countContradicted(r, "1.74"), r.summary());
        FactAuditReport.Contradiction c = contradictedOf(r, "1.74");
        assertEquals("product:lc_merchant_product:3:lens_refractive_index", c.factId);
        assertEquals("1.67", c.actual);
    }

    @Test
    @DisplayName("3. 无锚定折射率且全店无此值 → unsourced（数值经归一化 1.60→1.6）")
    void unsourcedRefractiveNoAnchor() {
        FactAuditReport r = auditor().audit(2, "1.60 非球面镜片限时特惠");
        assertTrue(hasUnsourced(r, "1.6"), r.summary());
    }

    // ---------- 品牌 ----------

    @Test
    @DisplayName("4. catalog 品牌词 → matched")
    void matchedBrandFromCatalog() {
        FactAuditReport r = auditor().audit(2, "明月品牌镜片，清晰每一天");
        assertTrue(matchedClaimExists(r, "明月"), r.summary());
    }

    @Test
    @DisplayName("5. 行业词库品牌不在 catalog → unsourced（设计稿例子：蔡司）")
    void unsourcedBrandZeiss() {
        FactAuditReport r = auditor().audit(2, "德国蔡司镜片，品质保证");
        assertTrue(hasUnsourced(r, "蔡司"), r.summary());
    }

    // ---------- 功效/同义 ----------

    @Test
    @DisplayName("6. 同义组：catalog 有「防蓝光」，文案写「抗蓝光」→ matched")
    void synonymAntiBlueLightMatched() {
        FactAuditReport r = auditor().audit(2, "抗蓝光眼镜，守护双眼");
        assertTrue(matchedClaimExists(r, "抗蓝光"), r.summary());
    }

    @Test
    @DisplayName("7. 功效/认证高风险词无 catalog 支撑 → unsourced")
    void efficacyClaimUnsourced() {
        FactAuditReport r = auditor().audit(2, "配这款眼镜能有效控制近视加深");
        assertTrue(hasUnsourced(r, "控制近视加深"), r.summary());
    }

    // ---------- 价格 ----------

    @Test
    @DisplayName("8. 无锚定价格与全店任一价格相等 → matched（198=商品3零售价）")
    void matchedPriceGlobal() {
        FactAuditReport r = auditor().audit(3, "今天下单只要 198元");
        assertTrue(hasMatchedFactId(r, "198", "product:lc_merchant_product:3:retail_price"), r.summary());
    }

    @Test
    @DisplayName("9. 锚定商品市场价 → matched（299=商品3 market_price）")
    void matchedPriceMarketAnchored() {
        FactAuditReport r = auditor().audit(3, P3 + " 原价 299元 现有优惠");
        assertTrue(hasMatchedFactId(r, "299", "product:lc_merchant_product:3:market_price"), r.summary());
    }

    @Test
    @DisplayName("10. 锚定商品价格不符（288 vs 零售 198/市价 299）→ contradicted")
    void contradictedPriceAnchored() {
        FactAuditReport r = auditor().audit(3, P3 + " 特价 288元");
        FactAuditReport.Contradiction c = contradictedOf(r, "288");
        assertEquals("198", c.actual, r.summary());
        assertEquals("product:lc_merchant_product:3:retail_price", c.factId);
    }

    @Test
    @DisplayName("11. 无锚定且全店无此价格 → unsourced")
    void unsourcedPriceNoAnchor() {
        FactAuditReport r = auditor().audit(3, "立省 88元");
        assertTrue(hasUnsourced(r, "88"), r.summary());
    }

    // ---------- 度数区间 ----------

    @Test
    @DisplayName("12. 锚定商品度数区间内（0~600度 ≈ 0~6.00D ⊆ -8.00~+6.00）→ matched")
    void matchedDegreeAnchored() {
        FactAuditReport r = auditor().audit(2, P3 + " 适用 0~600度 人群");
        assertTrue(matchedClaimExists(r, "0~600度"), r.summary());
    }

    @Test
    @DisplayName("13. 锚定商品度数区间外（0~1200度）→ contradicted")
    void contradictedDegreeAnchored() {
        FactAuditReport r = auditor().audit(2, P3 + " 最高可配 0~1200度");
        FactAuditReport.Contradiction c = contradictedOf(r, "0~1200度");
        assertEquals("-8.00~+6.00", c.actual, r.summary());
    }

    @Test
    @DisplayName("14. 度数小数口径（-4.00~-2.00度 ⊆ -8.00~+6.00）→ matched")
    void matchedDegreeDecimalAnchored() {
        FactAuditReport r = auditor().audit(2, P3 + " 推荐 -4.00~-2.00度");
        assertTrue(matchedClaimExists(r, "-4.00~-2.00度"), r.summary());
    }

    // ---------- 重量/尺寸 ----------

    @Test
    @DisplayName("15. 锚定商品重量（25g = 0.025kg）→ matched")
    void matchedWeightAnchored() {
        FactAuditReport r = auditor().audit(3, P3 + " 仅 25g 超轻佩戴");
        assertTrue(hasMatchedFactId(r, "25g", "product:lc_merchant_product:3:weight"), r.summary());
    }

    @Test
    @DisplayName("16. 尺寸类（mm）无来源列 → unsourced")
    void unsourcedMeasureMm() {
        FactAuditReport r = auditor().audit(3, "镜框宽度仅 140mm");
        assertTrue(hasUnsourced(r, "140mm"), r.summary());
    }

    // ---------- 材质/折扣/健壮性 ----------

    @Test
    @DisplayName("17. 同义组：catalog「纯钛」+ 文案「钛金属」→ matched；裸「钛」也 matched")
    void titaniumSynonymAndBare() {
        FactAuditor a = auditor();
        assertTrue(matchedClaimExists(a.audit(2, P5 + " 钛金属轻盈镜架"), "钛金属"));
        assertTrue(matchedClaimExists(a.audit(2, "轻量化钛架体验"), "钛"));
    }

    @Test
    @DisplayName("18. ACTIVE 拼团折扣（380/458≈8.3折）→ matched")
    void matchedDiscountFromActiveGroupBuy() {
        FactAuditReport r = auditor().audit(2, P5 + " 拼团立享 8.3折");
        assertTrue(matchedClaimExists(r, "8.3折"), r.summary());
    }

    @Test
    @DisplayName("19. 空 catalog 安全降级 + JSON 结构完整")
    void emptyCatalogSafeAndJsonShape() {
        FactAuditReport r = new FactAuditor(new ArrayList<>()).audit(2, P3 + " 1.67 防蓝光 198元");
        assertEquals(0, r.getMatchedCount());
        assertTrue(r.getUnsourced().isEmpty());
        assertTrue(r.getContradicted().isEmpty());
        String json = r.toJson();
        assertTrue(json.contains("\"step\":2"));
        assertTrue(json.contains("matched"));
        assertTrue(json.contains("unsourced"));
        assertTrue(json.contains("contradicted"));
        // 正常报告 JSON 也含三态键
        String json2 = auditor().audit(2, "蔡司 1.74 " + P3).toJson();
        assertTrue(json2.contains("unsourced"), json2);
        assertTrue(json2.contains("contradicted"), json2);
    }

    // ---------- 断言工具 ----------

    private static boolean hasMatched(FactAuditReport r, String claim, String factId) {
        return r.getMatchedDetails().stream().anyMatch(m -> m.claim.equals(claim) && m.factId.equals(factId));
    }

    private static boolean hasMatchedFactId(FactAuditReport r, String claim, String factId) {
        return hasMatched(r, claim, factId);
    }

    private static boolean matchedClaimExists(FactAuditReport r, String claim) {
        return r.getMatchedDetails().stream().anyMatch(m -> m.claim.equals(claim));
    }

    private static boolean hasUnsourced(FactAuditReport r, String claim) {
        return r.getUnsourced().contains(claim);
    }

    private static FactAuditReport.Contradiction contradictedOf(FactAuditReport r, String claim) {
        return r.getContradicted().stream().filter(c -> c.claim.equals(claim)).findFirst().orElse(null);
    }

    private static int countContradicted(FactAuditReport r, String claim) {
        return (int) r.getContradicted().stream().filter(c -> c.claim.equals(claim)).count();
    }
}
