package com.lenscabin.saas.service;

import com.lenscabin.common.entity.AiCallLog;
import com.lenscabin.common.entity.Site;
import com.lenscabin.common.repository.AiCallLogRepository;
import com.lenscabin.saas.filter.TenantFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class AiModelService {

    private static final Logger log = LoggerFactory.getLogger(AiModelService.class);
    private static final BigDecimal TRYON_COST = new BigDecimal("1.00");
    private static final BigDecimal RECOMMEND_COST = new BigDecimal("0.50");
    private static final BigDecimal ANALYSIS_COST = new BigDecimal("2.00");

    private final BalanceService balanceService;
    private final AiCallLogRepository aiCallLogRepository;

    public AiModelService(BalanceService balanceService, AiCallLogRepository aiCallLogRepository) {
        this.balanceService = balanceService;
        this.aiCallLogRepository = aiCallLogRepository;
    }

    /**
     * AI 试戴：上传用户照片 + 产品图片，返回试戴结果
     */
    @Transactional
    public Map<String, Object> tryOn(Long siteId, Long productId, String productImage,
                                      String userPhotoBase64, String modelName) {
        // 1. 检查余额并扣费
        boolean deducted = balanceService.deduct(siteId, TRYON_COST,
                "AI试戴 productId=" + productId + " model=" + modelName);
        if (!deducted) {
            return Map.of("success", false, "message", "余额不足，请充值", "cost", TRYON_COST);
        }

        try {
            // 2. 调用 AI 模型 (mock, 实际场景接入具体AI API)
            String resultImage = callAiTryonApi(productImage, userPhotoBase64, modelName);

            // 3. 记录调用日志
            AiCallLog callLog = new AiCallLog();
            callLog.setSiteId(siteId);
            callLog.setModelName(modelName != null ? modelName : "default-tryon");
            callLog.setCallType("tryon");
            callLog.setCost(TRYON_COST);
            callLog.setRequestBody("productId=" + productId + " userPhoto=base64:" + (userPhotoBase64 != null ? userPhotoBase64.substring(0, Math.min(50, userPhotoBase64.length())) : "null"));
            callLog.setResponseBody("resultImage=" + (resultImage != null ? resultImage.substring(0, Math.min(100, resultImage.length())) : "null"));
            callLog.setStatus("SUCCESS");
            callLog.setCreatedAt(LocalDateTime.now());
            aiCallLogRepository.save(callLog);

            return Map.of(
                "success", true,
                "message", "试戴成功",
                "resultImage", resultImage,
                "cost", TRYON_COST,
                "model", modelName
            );
        } catch (Exception e) {
            // 失败时退还余额
            balanceService.recharge(siteId, TRYON_COST);
            log.error("AI try-on failed for siteId={}, productId={}", siteId, productId, e);

            // 记录失败日志
            AiCallLog callLog = new AiCallLog();
            callLog.setSiteId(siteId);
            callLog.setModelName(modelName != null ? modelName : "default-tryon");
            callLog.setCallType("tryon");
            callLog.setCost(TRYON_COST);
            callLog.setStatus("FAILED");
            callLog.setCreatedAt(LocalDateTime.now());
            aiCallLogRepository.save(callLog);

            return Map.of(
                "success", false,
                "message", "试戴失败: " + e.getMessage(),
                "cost", TRYON_COST
            );
        }
    }

    /**
     * 虚拟试戴推荐 - 根据用户脸型推荐眼镜
     */
    @Transactional
    public Map<String, Object> recommendByFaceShape(Long siteId, String faceShape,
                                                      List<Long> categoryIds, String modelName) {
        boolean deducted = balanceService.deduct(siteId, RECOMMEND_COST,
                "AI推荐 faceShape=" + faceShape + " model=" + modelName);
        if (!deducted) {
            return Map.of("success", false, "message", "余额不足");
        }

        // Mock 推荐结果
        List<Map<String, Object>> recommendations = new ArrayList<>();
        recommendations.add(Map.of("productId", 1, "reason", "圆形脸适合方形镜框"));
        recommendations.add(Map.of("productId", 3, "reason", "经典百搭款式"));

        return Map.of(
            "success", true,
            "recommendations", recommendations,
            "cost", RECOMMEND_COST
        );
    }

    /**
     * 模拟调用 AI 试戴 API
     * 实际项目中替换为真实 API 调用：如 MiniMax、通义千问 等
     */
    private String callAiTryonApi(String productImage, String userPhoto, String modelName) {
        // Mock: 模拟AI处理耗时
        try { Thread.sleep(500); } catch (InterruptedException ignored) {}

        // 实际应调用 AI 模型的 HTTP API
        // 例如调用 "https://api.minimaxi.com/v1/image/tryon"
        // 返回合成后的试戴图片 base64
        return "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
    }

    public static BigDecimal getTryonCost() { return TRYON_COST; }
    public static BigDecimal getRecommendCost() { return RECOMMEND_COST; }
}
