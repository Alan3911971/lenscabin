package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Frame;
import com.lenscabin.common.repository.FrameRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 镜框推荐服务
 *
 * 根据脸型分析结果，从门店镜架库中推荐适合的镜框。
 * 推荐逻辑:
 *   1. 优先匹配 recommendedFaceShapes 字段（人工配置）
 *   2. 其次匹配 frameShape 与脸型推荐形状的对应关系
 *   3. 按匹配度排序返回
 */
@Service
public class FrameRecommenderService {

    private static final Logger log = LoggerFactory.getLogger(FrameRecommenderService.class);

    private final FrameRepository frameRepository;

    public FrameRecommenderService(FrameRepository frameRepository) {
        this.frameRepository = frameRepository;
    }

    /**
     * 推荐镜框
     * @param faceShape 脸型 (OVAL/ROUND/SQUARE/HEART/DIAMOND)
     * @param factoryId 商家ID（对应镜架所属商家）
     * @param limit     返回数量上限
     * @return 推荐列表, 每项包含frame + matchReason + score
     */
    public List<Map<String, Object>> recommend(String faceShape, Long factoryId, int limit) {
        List<Frame> allFrames = frameRepository.findByFactoryId(factoryId);

        // 获取该脸型推荐的镜框形状
        List<String> recommendedShapes = FaceAnalyzerService.FACE_TO_FRAME
                .getOrDefault(faceShape.toUpperCase(), List.of());

        List<ScoredFrame> scored = new ArrayList<>();

        for (Frame frame : allFrames) {
            if (!"ACTIVE".equals(frame.getStatus())) continue;
            if (Boolean.FALSE.equals(frame.getAiTryon())) continue;

            int score = 0;
            List<String> reasons = new ArrayList<>();

            // 1. 检查 recommendedFaceShapes 字段（最高优先级）
            if (frame.getRecommendedFaceShapes() != null && !frame.getRecommendedFaceShapes().isEmpty()) {
                String[] configured = frame.getRecommendedFaceShapes().split(",");
                for (String cfg : configured) {
                    if (cfg.trim().equalsIgnoreCase(faceShape)) {
                        score += 50;
                        reasons.add("门店推荐这款");
                        break;
                    }
                }
            }

            // 2. 检查 frameShape 是否在推荐形状列表中
            if (frame.getFrameShape() != null && recommendedShapes.contains(frame.getFrameShape().toUpperCase())) {
                score += 30;
                reasons.add("适合" + FaceAnalyzerService.FACE_NAMES.getOrDefault(faceShape, "你的") + "脸型");
            }

            // 3. 有试戴图加分
            if (frame.getMainImage() != null && !frame.getMainImage().isEmpty()) {
                score += 10;
            }

            // 4. 有库存加分
            if (frame.getStock() != null && frame.getStock() > 0) {
                score += 10;
                reasons.add("有现货");
            }

            if (score > 0) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("frame", frame);
                item.put("matchReason", String.join("、", reasons));
                item.put("score", score);
                scored.add(new ScoredFrame(frame, score, item));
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

    // 内部辅助类
    private static class ScoredFrame {
        final Frame frame;
        final int score;
        final Map<String, Object> item;

        ScoredFrame(Frame frame, int score, Map<String, Object> item) {
            this.frame = frame;
            this.score = score;
            this.item = item;
        }
    }
}
