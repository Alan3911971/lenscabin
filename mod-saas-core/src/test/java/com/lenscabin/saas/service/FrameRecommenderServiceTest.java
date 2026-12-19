package com.lenscabin.saas.service;

import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 眼镜推荐服务测试（商品表版）
 *
 * 验证: 按脸型推荐 / 评分排序 / 库存过滤 / 形状映射
 */
class FrameRecommenderServiceTest {

    private MerchantProductRepository mockRepo;
    private FrameRecommenderService service;

    private MerchantProduct squareFrame;   // 方形 → OVAL/ROUND 推荐
    private MerchantProduct roundFrame;    // 圆框 → SQUARE/DIAMOND 推荐
    private MerchantProduct catEyeFrame;   // 猫眼 → HEART/DIAMOND 推荐
    private MerchantProduct pilotFrame;    // 飞行员 → OVAL/ROUND/SQUARE/HEART/DIAMOND 推荐

    @BeforeEach
    void setUp() {
        mockRepo = mock(MerchantProductRepository.class);

        squareFrame = product(1L, "Classic TR90", "方形", "TR90", "黑色", "199", 50);
        roundFrame = product(2L, "Baolong Classic", "圆框", "板材", "黑色", "599", 20);
        catEyeFrame = product(3L, "Cat Eye Elegance", "猫眼", "金属", "金色", "349", 15);
        pilotFrame = product(4L, "Pilot Aviator", "飞行员", "金属", "银色", "699", 10);

        when(mockRepo.findByFactoryIdAndStatus(anyLong(), anyString())).thenReturn(
                Arrays.asList(squareFrame, roundFrame, catEyeFrame, pilotFrame));

        service = new FrameRecommenderService(mockRepo);
    }

    private MerchantProduct product(Long id, String name, String shape, String material,
                                    String color, String price, int stock) {
        MerchantProduct p = new MerchantProduct();
        p.setId(id);
        p.setName(name);
        p.setBrand("LensCabin");
        p.setType(MerchantProduct.TYPE_FRAME);
        p.setProductCategory("镜框");
        p.setSpecJson("{\"shape\":\"" + shape + "\",\"material\":\"" + material + "\",\"color\":\"" + color + "\"}");
        p.setRetailPrice(new BigDecimal(price));
        p.setStock(stock);
        p.setStatus("ACTIVE");
        p.setMainImage("/img/frame" + id + ".jpg");
        return p;
    }

    @Test
    void testRecommendReturnsTopMatches() {
        // OVAL 脸型: 方形/飞行员 匹配 → 方形(30+10+10=50) 最高
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        assertNotNull(results);
        assertFalse(results.isEmpty());

        Map<String, Object> top = results.get(0);
        assertEquals("Classic TR90", top.get("frameName"));
        assertTrue((Integer) top.get("score") >= 50);
    }

    @Test
    void testStoreRecommendedFrameGetsHighestScore() {
        // SQUARE 脸型: 圆框 匹配
        List<Map<String, Object>> results = service.recommend("SQUARE", 1L, 10);
        assertFalse(results.isEmpty());
        Map<String, Object> top = results.get(0);
        assertEquals("Baolong Classic", top.get("frameName"));
    }

    @Test
    void testRecommendRespectsLimit() {
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 2);
        assertEquals(2, results.size());
    }

    @Test
    void testRecommendReturnsAllValidFrames() {
        List<Map<String, Object>> results = service.recommend("DIAMOND", 1L, 10);
        // DIAMOND: 圆框/猫眼/飞行员 都匹配
        assertFalse(results.isEmpty());
        assertTrue(results.size() >= 3);
    }

    @Test
    void testResultsAreSortedByScoreDescending() {
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        for (int i = 1; i < results.size(); i++) {
            int prev = (Integer) results.get(i - 1).get("score");
            int curr = (Integer) results.get(i).get("score");
            assertTrue(prev >= curr, "Results should be sorted by score descending");
        }
    }

    @Test
    void testRecommendIncludesMatchReason() {
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        assertFalse(results.isEmpty());
        String reason = (String) results.get(0).get("matchReason");
        assertNotNull(reason);
        assertFalse(reason.isEmpty());
    }

    @Test
    void testGetRecommendationAdvice() {
        String advice = service.getRecommendationAdvice("OVAL");
        assertNotNull(advice);
        assertFalse(advice.isEmpty());
    }

    @Test
    void testGetRecommendationAdviceUnknownFace() {
        String advice = service.getRecommendationAdvice("UNKNOWN");
        assertNotNull(advice);
        assertFalse(advice.isEmpty());
    }

    @Test
    void testNonFrameProductExcluded() {
        MerchantProduct lens = new MerchantProduct();
        lens.setId(99L);
        lens.setName("镜片");
        lens.setType(MerchantProduct.TYPE_LENS);
        lens.setProductCategory("镜片");
        lens.setSpecJson("{\"shape\":\"方形\"}");
        lens.setRetailPrice(new BigDecimal("100"));
        lens.setStock(5);
        lens.setStatus("ACTIVE");
        lens.setMainImage("/img/lens.jpg");
        when(mockRepo.findByFactoryIdAndStatus(anyLong(), anyString()))
                .thenReturn(Arrays.asList(squareFrame, roundFrame, catEyeFrame, pilotFrame, lens));

        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        for (Map<String, Object> item : results) {
            assertNotEquals("镜片", item.get("frameName"));
        }
    }

    // ─────────────────────────────────────────────────────────────
    // 2026-12-13 缺陷回归：人群 / 镜种过滤
    //   现象：成人推荐到儿童镜、儿童推荐到成人镜、选墨镜推荐近视镜
    // ─────────────────────────────────────────────────────────────

    /** 构造指定 type / 品类 / 名称的商品 */
    private MerchantProduct typed(Long id, String name, String type, String category, String shape, int stock) {
        MerchantProduct p = new MerchantProduct();
        p.setId(id);
        p.setName(name);
        p.setBrand("LensCabin");
        p.setType(type);
        p.setProductCategory(category);
        p.setSpecJson("{\"shape\":\"" + shape + "\",\"material\":\"金属\",\"color\":\"黑色\"}");
        p.setRetailPrice(new BigDecimal("299"));
        p.setStock(stock);
        p.setStatus("ACTIVE");
        p.setMainImage("/img/p" + id + ".jpg");
        return p;
    }

    private void stubAll(MerchantProduct... ps) {
        when(mockRepo.findByFactoryIdAndStatus(anyLong(), anyString()))
                .thenReturn(Arrays.asList(ps));
    }

    @Test
    void testAdultNeverGetsKidsFrames() {
        MerchantProduct adult = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        MerchantProduct kid = typed(2L, "TR 88051", MerchantProduct.TYPE_KIDS, "镜框", "方形", 10);
        stubAll(adult, kid);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10, "adult", "myopia");

        assertFalse(r.isEmpty());
        for (Map<String, Object> item : r) {
            assertNotEquals("TR 88051", item.get("frameName"), "成人不应被推荐儿童镜");
            assertEquals(FrameRecommenderService.KIND_FRAME, item.get("kind"));
        }
    }

    @Test
    void testChildrenNeverGetAdultFrames() {
        MerchantProduct adult = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        MerchantProduct kid = typed(2L, "儿童硅胶运动眼镜", MerchantProduct.TYPE_KIDS, "镜框", "圆框", 10);
        stubAll(adult, kid);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10, "children", "children");

        assertEquals(1, r.size());
        assertEquals("儿童硅胶运动眼镜", r.get(0).get("frameName"));
    }

    @Test
    void testSunglassesOnlyReturnsSunglasses() {
        // 关键：id=4「时尚猫眼太阳镜」在真实数据里 type 为空、category=FRAME，
        // 旧实现会把它当普通镜框，且选墨镜时仍推近视镜（本用例锁定该行为）
        MerchantProduct plain = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        MerchantProduct sunByType = typed(2L, "1945 C9-2", MerchantProduct.TYPE_SUNGLASSES, "成镜", "方形", 5);
        MerchantProduct sunByTypeEmpty = typed(3L, "时尚猫眼太阳镜", "", "FRAME", "猫眼", 5);
        stubAll(plain, sunByType, sunByTypeEmpty);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10, "adult", "sunglasses");

        assertEquals(2, r.size(), "选墨镜应只返回墨镜（含 type 为空的墨镜）");
        for (Map<String, Object> item : r) {
            assertEquals(FrameRecommenderService.KIND_SUNGLASSES, item.get("kind"));
            assertNotEquals("商务钛金方形眼镜", item.get("frameName"));
        }
    }

    @Test
    void testMyopiaNeverReturnsSunglasses() {
        MerchantProduct plain = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        MerchantProduct sun = typed(2L, "飞行员款墨镜", "", "FRAME", "飞行员", 5);
        stubAll(plain, sun);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10, "adult", "myopia");

        assertEquals(1, r.size());
        assertEquals("商务钛金方形眼镜", r.get(0).get("frameName"));
    }

    @Test
    void testLensAndGiftNeverRecommended() {
        MerchantProduct plain = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        MerchantProduct lens = typed(2L, "1.74超薄近视镜片", MerchantProduct.TYPE_LENS, "LENS", "方形", 100);
        MerchantProduct gift = typed(3L, "知遇会员礼包", MerchantProduct.TYPE_FRAME, null, "方形", 999);
        stubAll(plain, lens, gift);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10, "adult", "myopia");

        assertEquals(1, r.size(), "镜片与礼包不可出现在试戴推荐里");
        assertEquals("商务钛金方形眼镜", r.get(0).get("frameName"));
    }

    @Test
    void testUnavailableTypeReturnsEmptyNotFallback() {
        // 选泳镜但店里没有泳镜：应返回空列表，由前端提示，绝不能拿近视镜凑数
        MerchantProduct plain = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        stubAll(plain);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10, "adult", "swimming");

        assertTrue(r.isEmpty());
    }

    @Test
    void testKindOfInfersEmptyTypeSunglasses() {
        assertEquals(FrameRecommenderService.KIND_SUNGLASSES,
                FrameRecommenderService.kindOf(typed(4L, "时尚猫眼太阳镜", "", "FRAME", "猫眼", 1)));
        assertEquals(FrameRecommenderService.KIND_KIDS,
                FrameRecommenderService.kindOf(typed(5L, "儿童防蓝光镜", "", "镜框", "圆框", 1)));
        assertEquals(FrameRecommenderService.KIND_LENS,
                FrameRecommenderService.kindOf(typed(6L, "1.56变色镜片", MerchantProduct.TYPE_LENS, "LENS", "", 1)));
        assertEquals(FrameRecommenderService.KIND_OTHER,
                FrameRecommenderService.kindOf(typed(7L, "知遇会员礼包", MerchantProduct.TYPE_FRAME, null, "", 1)));
    }

    @Test
    void testNormalizeAcceptsChineseLabels() {
        assertEquals("sunglasses", FrameRecommenderService.normalizeType("太阳镜"));
        assertEquals("myopia", FrameRecommenderService.normalizeType("近视镜"));
        assertEquals("children", FrameRecommenderService.normalizeAge("儿童"));
        assertEquals("adult", FrameRecommenderService.normalizeAge("成人"));
    }

    @Test
    void testNoSelectionKeepsBackwardCompatibleBehavior() {
        MerchantProduct adult = typed(1L, "商务钛金方形眼镜", MerchantProduct.TYPE_FRAME, "镜框", "方形", 10);
        MerchantProduct kid = typed(2L, "儿童硅胶运动眼镜", MerchantProduct.TYPE_KIDS, "镜框", "圆框", 10);
        stubAll(adult, kid);

        List<Map<String, Object>> r = service.recommend("OVAL", 1L, 10);

        assertEquals(2, r.size(), "不传人群/镜种时保持旧的不过滤行为（老客户端兼容）");
    }

    @Test
    void testKindOfUsesSpecAgeGroupFirst() {
        // type=FRAME 但 spec 明确写了 age_group=儿童 → 必须识别为儿童镜
        MerchantProduct p = typed(10L, "某款镜框", MerchantProduct.TYPE_FRAME, "镜框", "方形", 1);
        p.setSpecJson("{\"shape\":\"方形\",\"age_group\":\"儿童\"}");
        assertEquals(FrameRecommenderService.KIND_KIDS, FrameRecommenderService.kindOf(p));

        // 镜片即使带 age_group=儿童 也不能变成可试戴的儿童镜
        MerchantProduct lens = typed(11L, "儿童防控镜片", MerchantProduct.TYPE_LENS, "LENS", "", 1);
        lens.setSpecJson("{\"age_group\":\"儿童\"}");
        assertEquals(FrameRecommenderService.KIND_LENS, FrameRecommenderService.kindOf(lens));
    }
}
