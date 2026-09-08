package com.lenscabin.saas.service;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 脸型分析服务测试
 *
 * 验证: 5种脸型检测 / 推荐形状映射 / 建议文案 / 边界情况
 */
class FaceAnalyzerServiceTest {

    private final FaceAnalyzerService service = new FaceAnalyzerService();

    @Test
    void testAnalyzeReturnsValidFaceShape() {
        Map<String, Object> result = service.analyze("dummy_photo_data");
        assertNotNull(result);
        assertTrue(result.containsKey("faceShape"));
        assertTrue(result.containsKey("faceName"));
        assertTrue(result.containsKey("advice"));
        assertTrue(result.containsKey("confidence"));
        assertTrue(result.containsKey("recommendedFrameShapes"));

        String faceShape = (String) result.get("faceShape");
        assertTrue(List.of("OVAL", "ROUND", "SQUARE", "HEART", "DIAMOND").contains(faceShape),
                "Face shape must be one of the 5 defined shapes");
    }

    @Test
    void testAnalyzeReturnsAllFields() {
        Map<String, Object> result = service.analyze("test_photo");
        assertNotNull(result.get("faceName"));
        assertNotNull(result.get("advice"));
        assertNotNull(result.get("confidence"));
        assertNotNull(result.get("recommendedFrameShapes"));

        assertTrue(((String) result.get("faceName")).length() > 0);
        assertTrue(((String) result.get("advice")).length() > 0);
        assertTrue((Double) result.get("confidence") > 0);
        assertTrue((Integer) ((List<?>) result.get("recommendedFrameShapes")).size() > 0);
    }

    @Test
    void testAllFiveFaceShapesHaveMappings() {
        for (String shape : List.of("OVAL", "ROUND", "SQUARE", "HEART", "DIAMOND")) {
            List<String> recommended = FaceAnalyzerService.FACE_TO_FRAME.get(shape);
            assertNotNull(recommended, "Missing frame shape mapping for: " + shape);
            assertFalse(recommended.isEmpty(), "Empty frame shape mapping for: " + shape);

            String name = FaceAnalyzerService.FACE_NAMES.get(shape);
            assertNotNull(name, "Missing Chinese name for: " + shape);

            String advice = FaceAnalyzerService.FACE_ADVICE.get(shape);
            assertNotNull(advice, "Missing advice for: " + shape);
            assertFalse(advice.isEmpty(), "Empty advice for: " + shape);
        }
    }

    @Test
    void testOvalFaceAcceptsMostShapes() {
        List<String> ovalShapes = FaceAnalyzerService.FACE_TO_FRAME.get("OVAL");
        assertTrue(ovalShapes.size() >= 5,
                "Oval face should accept most frame shapes, got: " + ovalShapes.size());
        assertTrue(ovalShapes.contains("OVAL"));
        assertTrue(ovalShapes.contains("ROUND"));
        assertTrue(ovalShapes.contains("SQUARE"));
    }

    @Test
    void testRoundFacePrefersAngularFrames() {
        List<String> roundShapes = FaceAnalyzerService.FACE_TO_FRAME.get("ROUND");
        assertTrue(roundShapes.contains("SQUARE"));
        assertTrue(roundShapes.contains("RECTANGLE"));
        assertFalse(roundShapes.contains("ROUND"),
                "Round face should NOT recommend round frames");
    }

    @Test
    void testSquareFacePrefersRoundFrames() {
        List<String> squareShapes = FaceAnalyzerService.FACE_TO_FRAME.get("SQUARE");
        assertTrue(squareShapes.contains("OVAL"));
        assertTrue(squareShapes.contains("ROUND"));
        assertFalse(squareShapes.contains("SQUARE"),
                "Square face should NOT recommend square frames");
    }

    @Test
    void testHeartFacePrefersBottomHeavy() {
        List<String> heartShapes = FaceAnalyzerService.FACE_TO_FRAME.get("HEART");
        assertTrue(heartShapes.contains("CAT_EYE"));
        assertTrue(heartShapes.contains("PILOT"));
    }

    @Test
    void testDiamondFacePrefersOvalCatEye() {
        List<String> diamondShapes = FaceAnalyzerService.FACE_TO_FRAME.get("DIAMOND");
        assertTrue(diamondShapes.contains("OVAL"));
        assertTrue(diamondShapes.contains("CAT_EYE"));
    }

    @Test
    void testGetRecommendedFrameShapes() {
        List<String> shapes = service.getRecommendedFrameShapes("OVAL");
        assertEquals(FaceAnalyzerService.FACE_TO_FRAME.get("OVAL"), shapes);
    }

    @Test
    void testGetRecommendedFrameShapesCaseInsensitive() {
        List<String> upper = service.getRecommendedFrameShapes("oval");
        List<String> lower = service.getRecommendedFrameShapes("OVAL");
        assertEquals(upper, lower);
    }

    @Test
    void testGetRecommendedFrameShapesUnknownReturnsEmpty() {
        List<String> shapes = service.getRecommendedFrameShapes("UNKNOWN");
        assertTrue(shapes.isEmpty());
    }

    @Test
    void testGetAllFaceShapes() {
        Map<String, String> all = service.getAllFaceShapes();
        assertEquals(5, all.size());
        assertEquals("鹅蛋脸", all.get("OVAL"));
        assertEquals("圆脸", all.get("ROUND"));
        assertEquals("方脸", all.get("SQUARE"));
        assertEquals("心形脸", all.get("HEART"));
        assertEquals("菱形脸", all.get("DIAMOND"));
    }

    @Test
    void testAdviceIsUniquePerFaceShape() {
        // Each face shape should have different advice
        long uniqueCount = FaceAnalyzerService.FACE_ADVICE.values().stream().distinct().count();
        assertEquals(5, uniqueCount, "Each face shape should have unique advice text");
    }

    @Test
    void testEmptyPhotoAnalyze() {
        // Even with empty photo, should return valid result (simulated)
        Map<String, Object> result = service.analyze("");
        assertNotNull(result.get("faceShape"));
    }

    @Test
    void testNullPhotoAnalyze() {
        Map<String, Object> result = service.analyze(null);
        assertNotNull(result.get("faceShape"));
    }
}
