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
}
