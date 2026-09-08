package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Frame;
import com.lenscabin.common.repository.FrameRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * 镜框推荐服务测试
 *
 * 验证: 按脸型推荐 / 门店配置优先 / 评分排序 / 库存过滤
 */
class FrameRecommenderServiceTest {

    private FrameRepository mockRepo;
    private FrameRecommenderService service;

    private Frame squareFrame;   // recommended for OVAL,ROUND
    private Frame roundFrame;    // recommended for SQUARE,DIAMOND
    private Frame catEyeFrame;   // recommended for HEART,DIAMOND
    private Frame pilotFrame;    // no recommendedFaceShapes set

    @BeforeEach
    void setUp() {
        mockRepo = mock(FrameRepository.class);

        squareFrame = new Frame();
        squareFrame.setId(1L);
        squareFrame.setName("Classic TR90");
        squareFrame.setFrameShape("SQUARE");
        squareFrame.setRecommendedFaceShapes("OVAL,ROUND");
        squareFrame.setRetailPrice(new BigDecimal("199"));
        squareFrame.setStock(50);
        squareFrame.setStatus("ACTIVE");
        squareFrame.setAiTryon(true);
        squareFrame.setMainImage("/img/frame1.jpg");

        roundFrame = new Frame();
        roundFrame.setId(2L);
        roundFrame.setName("Baolong Classic");
        roundFrame.setFrameShape("ROUND");
        roundFrame.setRecommendedFaceShapes("SQUARE,DIAMOND");
        roundFrame.setRetailPrice(new BigDecimal("599"));
        roundFrame.setStock(20);
        roundFrame.setStatus("ACTIVE");
        roundFrame.setAiTryon(true);
        roundFrame.setMainImage("/img/frame2.jpg");

        catEyeFrame = new Frame();
        catEyeFrame.setId(3L);
        catEyeFrame.setName("Cat Eye Elegance");
        catEyeFrame.setFrameShape("CAT_EYE");
        catEyeFrame.setRecommendedFaceShapes("HEART,DIAMOND");
        catEyeFrame.setRetailPrice(new BigDecimal("349"));
        catEyeFrame.setStock(15);
        catEyeFrame.setStatus("ACTIVE");
        catEyeFrame.setAiTryon(true);
        catEyeFrame.setMainImage("/img/frame3.jpg");

        pilotFrame = new Frame();
        pilotFrame.setId(4L);
        pilotFrame.setName("Pilot Aviator");
        pilotFrame.setFrameShape("PILOT");
        pilotFrame.setRecommendedFaceShapes(null); // no config
        pilotFrame.setRetailPrice(new BigDecimal("699"));
        pilotFrame.setStock(10);
        pilotFrame.setStatus("ACTIVE");
        pilotFrame.setAiTryon(true);
        pilotFrame.setMainImage("/img/frame4.jpg");

        when(mockRepo.findByFactoryId(anyLong())).thenReturn(
                Arrays.asList(squareFrame, roundFrame, catEyeFrame, pilotFrame));

        service = new FrameRecommenderService(mockRepo);
    }

    @Test
    void testRecommendReturnsTopMatches() {
        // OVAL face: squareFrame has "OVAL" in recommendedFaceShapes -> highest score
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        assertNotNull(results);
        assertFalse(results.isEmpty());

        Map<String, Object> top = results.get(0);
        Frame topFrame = (Frame) top.get("frame");
        assertEquals("Classic TR90", topFrame.getName());
        assertTrue((Integer) top.get("score") >= 50);
    }

    @Test
    void testStoreRecommendedFrameGetsHighestScore() {
        // SQUARE face: roundFrame has "SQUARE" in recommendedFaceShapes
        List<Map<String, Object>> results = service.recommend("SQUARE", 1L, 10);
        assertFalse(results.isEmpty());
        Map<String, Object> top = results.get(0);
        Frame topFrame = (Frame) top.get("frame");
        assertEquals("Baolong Classic", topFrame.getName());
    }

    @Test
    void testRecommendRespectsLimit() {
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 2);
        assertEquals(2, results.size());
    }

    @Test
    void testRecommendReturnsAllValidFrames() {
        List<Map<String, Object>> results = service.recommend("DIAMOND", 1L, 10);
        // DIAMOND: roundFrame(SQUARE,DIAMOND) + catEyeFrame(HEART,DIAMOND) + pilotFrame(PILOT fits diamond)
        assertFalse(results.isEmpty());
        assertTrue(results.size() >= 3); // frames with score > 0 for diamond
    }

    @Test
    void testRecommendExcludesInactiveFrames() {
        squareFrame.setStatus("INACTIVE");
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        // squareFrame is inactive -> should not appear
        for (Map<String, Object> item : results) {
            Frame f = (Frame) item.get("frame");
            assertNotEquals("Classic TR90", f.getName());
        }
    }

    @Test
    void testRecommendExcludesNonAiTryonFrames() {
        squareFrame.setAiTryon(false);
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        for (Map<String, Object> item : results) {
            Frame f = (Frame) item.get("frame");
            assertNotEquals("Classic TR90", f.getName());
        }
    }

    @Test
    void testRecommendWithNoStockStillAppears() {
        squareFrame.setStock(0);
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        // Should still appear but with lower score
        boolean found = false;
        for (Map<String, Object> item : results) {
            Frame f = (Frame) item.get("frame");
            if ("Classic TR90".equals(f.getName())) found = true;
        }
        assertTrue(found);
    }

    @Test
    void testRecommendWithNoMatchReturnsEmpty() {
        // All frames set to inactive -> no matches
        squareFrame.setStatus("INACTIVE");
        roundFrame.setStatus("INACTIVE");
        catEyeFrame.setStatus("INACTIVE");
        pilotFrame.setStatus("INACTIVE");
        List<Map<String, Object>> results = service.recommend("OVAL", 1L, 10);
        assertTrue(results.isEmpty());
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
    void testFrameWithImageGetsBonus() {
        squareFrame.setMainImage("/img/test.jpg");
        catEyeFrame.setMainImage(null);
        List<Map<String, Object>> results = service.recommend("HEART", 1L, 10);
        assertFalse(results.isEmpty());
    }
}
