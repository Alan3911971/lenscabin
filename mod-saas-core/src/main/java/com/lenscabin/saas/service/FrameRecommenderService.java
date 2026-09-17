package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 眼镜推荐服务
 *
 * 根据脸型分析结果，从商家商品库（lc_merchant_product）中推荐适合的眼镜。
 * 推荐逻辑:
 *   1. 按 spec_json.shape（中文形状）映射为英文形状，匹配 FaceAnalyzerService.FACE_TO_FRAME 对应关系
 *   2. 按匹配度排序返回
 */
@Service
public class FrameRecommenderService {

    private static final Logger log = LoggerFactory.getLogger(FrameRecommenderService.class);

    private final MerchantProductRepository productRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 中文镜框形状 → 英文形状（FACE_TO_FRAME 使用英文） */
    private static final Map<String, String> SHAPE_EN = new HashMap<>();

    static {
        SHAPE_EN.put("方形", "SQUARE");
        SHAPE_EN.put("方框", "SQUARE");
        SHAPE_EN.put("方", "SQUARE");
        SHAPE_EN.put("矩形", "RECTANGLE");
        SHAPE_EN.put("圆框", "ROUND");
        SHAPE_EN.put("圆形", "ROUND");
        SHAPE_EN.put("圆", "ROUND");
        SHAPE_EN.put("椭圆", "OVAL");
        SHAPE_EN.put("猫眼", "CAT_EYE");
        SHAPE_EN.put("飞行员", "PILOT");
        SHAPE_EN.put("半框", "RECTANGLE");
        SHAPE_EN.put("眉线", "BROWLINE");
    }

    public FrameRecommenderService(MerchantProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    /**
     * 推荐眼镜
     * @param faceShape 脸型 (OVAL/ROUND/SQUARE/HEART/DIAMOND)
     * @param factoryId 商家ID（对应商品所属商家）
     * @param limit     返回数量上限
     * @return 推荐列表, 每项包含 frameId/frameName/mainImage/retailPrice + matchReason + score
     */
    public List<Map<String, Object>> recommend(String faceShape, Long factoryId, int limit) {
        List<MerchantProduct> products = productRepository.findByFactoryIdAndStatus(factoryId, "ACTIVE");
        if (products == null || products.isEmpty()) {
            return List.of();
        }

        // 获取该脸型推荐的镜框形状
        List<String> recommendedShapes = FaceAnalyzerService.FACE_TO_FRAME
                .getOrDefault(faceShape.toUpperCase(), List.of());

        List<ScoredProduct> scored = new ArrayList<>();

        for (MerchantProduct p : products) {
            // 只推荐镜框类商品（type=FRAME 或 product_category=镜框）
            String type = p.getType();
            String category = p.getProductCategory();
            boolean isFrame = "FRAME".equalsIgnoreCase(type)
                    || (type != null && type.toLowerCase().contains("frame"))
                    || "镜框".equals(category);
            if (!isFrame) continue;

            JsonNode spec = parseSpec(p.getSpecJson());
            String shapeCn = spec != null && spec.has("shape") ? spec.get("shape").asText() : "";
            String shapeEn = shapeCn != null ? SHAPE_EN.get(shapeCn.trim()) : null;

            int score = 0;
            List<String> reasons = new ArrayList<>();

            // 1. 镜框形状匹配该脸型的推荐形状
            if (shapeEn != null && recommendedShapes.contains(shapeEn)) {
                score += 30;
                reasons.add("适合" + FaceAnalyzerService.FACE_NAMES.getOrDefault(faceShape.toUpperCase(), "你的") + "脸型");
            }

            // 2. 有试戴图加分
            if (p.getMainImage() != null && !p.getMainImage().isEmpty()) {
                score += 10;
            }

            // 3. 有库存加分
            if (p.getStock() != null && p.getStock() > 0) {
                score += 10;
                reasons.add("有现货");
            }

            if (score > 0) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("frameId", p.getId());
                item.put("frameName", p.getName());
                item.put("frameShape", shapeCn);
                item.put("brand", p.getBrand());
                item.put("frameMaterial", spec != null && spec.has("material") ? spec.get("material").asText() : "");
                item.put("frameColor", spec != null && spec.has("color") ? spec.get("color").asText() : "");
                item.put("mainImage", p.getMainImage());
                item.put("retailPrice", p.getRetailPrice());
                item.put("matchReason", String.join("、", reasons));
                item.put("score", score);
                scored.add(new ScoredProduct(p, score, item));
            }
        }

        // 按评分降序排列
        scored.sort((a, b) -> Integer.compare(b.score, a.score));

        return scored.stream()
                .limit(limit > 0 ? limit : 10)
                .map(s -> s.item)
                .collect(Collectors.toList());
    }

    /**
     * 获取推荐理由文案（前端展示用）
     */
    public String getRecommendationAdvice(String faceShape) {
        return FaceAnalyzerService.FACE_ADVICE.getOrDefault(faceShape.toUpperCase(),
                "选择适合您脸型的镜框，佩戴更舒适美观。");
    }

    private JsonNode parseSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) return null;
        try {
            return objectMapper.readTree(specJson);
        } catch (Exception e) {
            return null;
        }
    }

    // 内部辅助类
    private static class ScoredProduct {
        final MerchantProduct product;
        final int score;
        final Map<String, Object> item;

        ScoredProduct(MerchantProduct product, int score, Map<String, Object> item) {
            this.product = product;
            this.score = score;
            this.item = item;
        }
    }
}
