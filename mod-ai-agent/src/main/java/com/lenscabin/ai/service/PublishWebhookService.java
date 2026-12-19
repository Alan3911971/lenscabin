package com.lenscabin.ai.service;

import com.lenscabin.common.entity.AiPublishTask;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.repository.StoreConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 发布 Webhook 通知服务
 * 发布完成后通知配置的回调地址
 */
@Slf4j
@Service
public class PublishWebhookService {

    private static final String WEBHOOK_KEY = "ai_pipeline_webhook_url";
    private static final RestTemplate restTemplate = new RestTemplate();

    private final StoreConfigRepository storeConfigRepository;

    public PublishWebhookService(StoreConfigRepository storeConfigRepository) {
        this.storeConfigRepository = storeConfigRepository;
    }

    /**
     * 发送发布结果通知
     */
    public void notifyPublishResult(ContentPipeline pipeline, List<AiPublishTask> tasks) {
        // 获取 webhook 地址
        String webhookUrl = getWebhookUrl(pipeline.getStoreId());
        if (webhookUrl == null || webhookUrl.trim().isEmpty()) {
            return; // 没配置 webhook，不通知
        }

        try {
            Map<String, Object> payload = buildPayload(pipeline, tasks);
            restTemplate.postForEntity(webhookUrl, payload, String.class);
            log.info("【Webhook】通知发送成功: taskId={}, webhook={}", pipeline.getTaskId(), webhookUrl);
        } catch (Exception e) {
            log.warn("【Webhook】通知发送失败: taskId={}, webhook={}, error={}",
                    pipeline.getTaskId(), webhookUrl, e.getMessage());
        }
    }

    /**
     * 发送定时发布即将执行通知（提前5分钟）
     */
    public void notifyScheduledPublish(ContentPipeline pipeline) {
        String webhookUrl = getWebhookUrl(pipeline.getStoreId());
        if (webhookUrl == null) return;

        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("event", "scheduled_publish_coming");
            payload.put("taskId", pipeline.getTaskId());
            payload.put("title", pipeline.getTitle());
            payload.put("scheduledAt", pipeline.getScheduledAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            payload.put("platforms", pipeline.getPublishPlatforms());
            payload.put("timestamp", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            restTemplate.postForEntity(webhookUrl, payload, String.class);
            log.info("【Webhook】定时发布预告: taskId={}", pipeline.getTaskId());
        } catch (Exception e) {
            log.warn("【Webhook】定时发布预告发送失败: {}", e.getMessage());
        }
    }

    private String getWebhookUrl(Long storeId) {
        return storeConfigRepository.findByStoreIdAndConfigKey(storeId, WEBHOOK_KEY)
                .map(c -> c.getConfigValue())
                .orElse(null);
    }

    private Map<String, Object> buildPayload(ContentPipeline pipeline, List<AiPublishTask> tasks) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("event", "publish_completed");
        payload.put("taskId", pipeline.getTaskId());
        payload.put("title", pipeline.getTitle());
        payload.put("status", pipeline.getPublishStatus());
        payload.put("platforms", pipeline.getPublishPlatforms());
        payload.put("timestamp", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));

        // 各平台结果
        int success = 0, failed = 0;
        for (AiPublishTask t : tasks) {
            if ("SUCCESS".equals(t.getStatus()) || "COMPLETED".equals(t.getStatus())) success++;
            else if ("FAILED".equals(t.getStatus())) failed++;
        }
        payload.put("successCount", success);
        payload.put("failedCount", failed);
        payload.put("totalCount", tasks.size());

        return payload;
    }
}
