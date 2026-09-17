package com.lenscabin.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 豆包（火山方舟）视频生成服务
 * 配置从 lc_saas_config 读取，支持动态管理，与 OmniRoute 模型网关同一套配置模式：
 *   ai.video.api_url    视频生成API地址（默认火山方舟 v3/videos/generations）
 *   ai.video.model      视频模型（默认 doubao-seedance-1-0-lite）
 *   ai.video.api_key    API Key（火山方舟）
 *   ai.video.timeout    超时秒数（默认 60）
 * 支持：文生视频（脚本→视频）、图生视频（产品图→视频，作为视觉参考）
 * 火山方舟视频生成为异步任务：提交任务 → 轮询任务状态 → 获取视频URL
 */
@Slf4j
@Service
public class VideoGenerationService {

    private static final ObjectMapper JSON = new ObjectMapper();

    // 默认配置（可被 lc_saas_config 覆盖）
    private static final String DEFAULT_API_URL = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks";
    private static final String DEFAULT_MODEL = "doubao-seedance-1-0-pro-250528";
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    // 配置 key（SaaS后台配置）
    private static final String CONFIG_API_URL = "ai.video.api_url";
    private static final String CONFIG_MODEL = "ai.video.model";
    private static final String CONFIG_API_KEY = "ai.video.api_key";
    private static final String CONFIG_TIMEOUT = "ai.video.timeout";

    private final HttpClient httpClient;
    private final SaasConfigRepository configRepo;

    @Autowired
    public VideoGenerationService(SaasConfigRepository configRepo) {
        this.configRepo = configRepo;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    // ========== 配置读取 ==========

    public String getApiUrl() { return getConfigValue(CONFIG_API_URL, DEFAULT_API_URL); }
    public String getModel() { return getConfigValue(CONFIG_MODEL, DEFAULT_MODEL); }
    public String getApiKey() { return getConfigValue(CONFIG_API_KEY, ""); }
    public int getTimeoutSeconds() {
        String val = getConfigValue(CONFIG_TIMEOUT, String.valueOf(DEFAULT_TIMEOUT_SECONDS));
        try { return Integer.parseInt(val); } catch (Exception e) { return DEFAULT_TIMEOUT_SECONDS; }
    }

    private String getConfigValue(String key, String defaultValue) {
        try {
            SaasConfig cfg = configRepo.findByConfigKey(key).orElse(null);
            if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                return cfg.getConfigValue();
            }
        } catch (Exception e) {
            log.warn("读取配置[{}]失败: {}", key, e.getMessage());
        }
        return defaultValue;
    }

    /**
     * 检查视频生成是否已配置
     */
    public boolean isConfigured() {
        String key = getApiKey();
        return key != null && !key.isEmpty() && !"".equals(key);
    }

    // ========== 视频生成 ==========

    /**
     * 提交视频生成任务
     * @param prompt 视频提示词（含脚本内容）
     * @param imageUrls 产品图URL列表（图生视频视觉参考，可空=文生视频）
     * @param duration 时长秒数（默认10）
     * @param ratio 画面比例（默认9:16竖屏，短视频平台）
     * @return 方舟任务ID
     */
    public String submitGeneration(String prompt, List<String> imageUrls, int duration, String ratio) {
        String apiUrl = getApiUrl();
        String model = getModel();
        String apiKey = getApiKey();

        if (apiKey.isEmpty()) {
            throw new RuntimeException("视频生成未配置：请在SaaS后台配置 ai.video.api_key");
        }

        try {
            Map<String, Object> body = new HashMap<>();
            body.put("model", model);

            // content：文本提示词（+ 可选图片）
            List<Map<String, Object>> content = new ArrayList<>();
            content.add(Map.of("type", "text", "text", prompt));
            body.put("content", content);

            // 图生视频：产品图作为视觉参考
            if (imageUrls != null && !imageUrls.isEmpty()) {
                List<String> validImages = new ArrayList<>();
                for (String u : imageUrls) {
                    String trimmed = u.trim();
                    if (!trimmed.isEmpty() && trimmed.startsWith("http")) {
                        validImages.add(trimmed);
                    }
                }
                if (!validImages.isEmpty()) {
                    body.put("image_urls", validImages);
                }
            }

            // 时长（整数秒）、比例、音频、水印
            body.put("duration", duration);
            body.put("ratio", ratio);
            body.put("generate_audio", true);
            body.put("watermark", false);

            String bodyJson = JSON.writeValueAsString(body);
            log.info("提交视频生成任务: model={}, duration={}s, ratio={}, imageCount={}",
                    model, duration, ratio, imageUrls == null ? 0 : imageUrls.size());

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                log.error("视频生成任务提交失败: status={}, body={}", response.statusCode(), response.body());
                throw new RuntimeException("视频生成任务提交失败: HTTP " + response.statusCode() + " - " + response.body());
            }

            JsonNode json = JSON.readTree(response.body());
            String taskId = json.path("id").asText(null);
            if (taskId == null || taskId.isEmpty()) {
                log.error("视频生成任务提交响应无taskId: {}", response.body());
                throw new RuntimeException("视频生成任务提交响应无taskId");
            }
            log.info("视频生成任务提交成功: taskId={}", taskId);
            return taskId;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("提交视频生成任务异常", e);
            throw new RuntimeException("提交视频生成任务异常: " + e.getMessage());
        }
    }

    /**
     * 轮询视频生成任务状态
     * @param taskId 方舟任务ID
     * @return VideoGenResult{status: QUEUED/RUNNING/SUCCESS/FAILED, videoUrl, error}
     */
    public VideoGenResult pollGeneration(String taskId) {
        String apiUrl = getApiUrl();
        String apiKey = getApiKey();

        if (apiKey.isEmpty()) {
            return VideoGenResult.failed("视频生成未配置");
        }

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl + "/" + taskId))
                    .timeout(Duration.ofSeconds(getTimeoutSeconds()))
                    .header("Authorization", "Bearer " + apiKey)
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                log.error("视频生成任务查询失败: status={}, body={}", response.statusCode(), response.body());
                return VideoGenResult.failed("查询失败: HTTP " + response.statusCode());
            }

            JsonNode json = JSON.readTree(response.body());
            String status = json.path("status").asText("unknown");
            switch (status) {
                case "succeeded":
                case "success":
                case "completed":
                    // 提取视频URL（content可能是对象或数组）
                    String videoUrl = null;
                    JsonNode content = json.path("content");
                    if (content.isObject()) {
                        videoUrl = content.path("video_url").asText("");
                        if (videoUrl.isEmpty()) {
                            videoUrl = content.path("url").asText("");
                        }
                    } else if (content.isArray()) {
                        for (JsonNode item : content) {
                            String type = item.path("type").asText("");
                            String url = item.path("video_url").asText("");
                            if ((url.isEmpty())) {
                                url = item.path("url").asText("");
                            }
                            if (!url.isEmpty()) {
                                videoUrl = url;
                                break;
                            }
                        }
                    }
                    if (videoUrl == null || videoUrl.isEmpty()) {
                        videoUrl = json.path("video_url").asText(null);
                    }
                    if (videoUrl != null && !videoUrl.isEmpty()) {
                        log.info("视频生成成功: taskId={}, url={}", taskId, videoUrl);
                        return VideoGenResult.success(videoUrl);
                    }
                    return VideoGenResult.queued("视频URL尚未就绪");
                case "failed":
                case "error":
                    String err = json.path("error").path("message").asText(json.toString());
                    log.error("视频生成失败: taskId={}, error={}", taskId, err);
                    return VideoGenResult.failed(err);
                case "queued":
                case "running":
                case "processing":
                default:
                    return VideoGenResult.queued(status);
            }
        } catch (Exception e) {
            log.warn("轮询视频生成任务异常: taskId={}, err={}", taskId, e.getMessage());
            return VideoGenResult.queued("轮询异常，稍后重试: " + e.getMessage());
        }
    }

    // ========== 结果对象 ==========

    public static class VideoGenResult {
        private final String status; // QUEUED / SUCCESS / FAILED
        private final String videoUrl;
        private final String error;

        private VideoGenResult(String status, String videoUrl, String error) {
            this.status = status;
            this.videoUrl = videoUrl;
            this.error = error;
        }

        public static VideoGenResult success(String videoUrl) {
            return new VideoGenResult("SUCCESS", videoUrl, null);
        }

        public static VideoGenResult queued(String msg) {
            return new VideoGenResult("QUEUED", null, msg);
        }

        public static VideoGenResult failed(String error) {
            return new VideoGenResult("FAILED", null, error);
        }

        public String getStatus() { return status; }
        public String getVideoUrl() { return videoUrl; }
        public String getError() { return error; }
    }
}
