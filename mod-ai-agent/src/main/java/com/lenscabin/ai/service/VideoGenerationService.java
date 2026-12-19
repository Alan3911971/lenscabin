package com.lenscabin.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
    private static final String CONFIG_QUERY_URL = "ai.video.query_url";
    private static final String CONFIG_MODEL = "ai.video.model";
    private static final String CONFIG_API_KEY = "ai.video.api_key";
    private static final String CONFIG_TIMEOUT = "ai.video.timeout";
    /** 出片时长（秒）：2026-12-02 从硬编码 10 秒降到 5 秒，单条成本直接减半 */
    private static final String CONFIG_DURATION = "ai.video.duration";
    /** 出片分辨率：480p / 720p，直接决定单条成本，也决定扣哪个积分价 */
    private static final String CONFIG_RESOLUTION = "ai.video.resolution";

    /**
     * 创建任务的 OpenAI 风格路径 → 查询任务状态的方舟原生路径。
     * 智云网关只给 POST /v1/videos/generations 放行，GET 同一前缀一律 401；
     * 状态查询走的是另一套 /api/v3/contents/generations/tasks/{id}。
     */
    private static final String[] QUERY_PATH_TRANSLATIONS = {
            "/v1/videos/generations", "/api/v3/contents/generations/tasks",
            "/v1/contents/generations", "/api/v3/contents/generations/tasks",
    };

    private final HttpClient httpClient;
    private final SaasConfigRepository configRepo;

    // 视频本地转存目录（与产品图上传同一套静态映射 /merchant/ai-files/** -> /opt/lenscabin/uploads/ai/）
    @Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String uploadDir;

    @Value("${ai.upload.url-prefix:/merchant/ai-files}")
    private String uploadUrlPrefix;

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

    /**
     * 查询任务状态用的 URL 前缀。
     *
     * <p>不能直接用「创建 URL + /{taskId}」：智云网关的 Key Auth 只放行
     * POST /v1/videos/generations，对 GET /v1/videos/generations/{id} 一律 401，
     * 状态查询得走 /api/v3/contents/generations/tasks/{id}。
     * 结果：任务提交成功、视频在服务端也真的生成好了，平台却永远查不到，
     * 只能卡在 VIDEO_GENERATING 直到被自动愈合按超时判失败（坑 #170）。
     */
    public String getQueryUrl() {
        String explicit = getConfigValue(CONFIG_QUERY_URL, "");
        if (!explicit.isEmpty()) {
            return trimSlash(explicit);
        }
        return translateToQueryUrl(getApiUrl());
    }

    /** 纯函数，不碰配置和数据库，方便直接验证：创建 URL → 查询 URL */
    static String translateToQueryUrl(String apiUrl) {
        String api = trimSlash(apiUrl);
        for (int i = 0; i < QUERY_PATH_TRANSLATIONS.length; i += 2) {
            if (api.endsWith(QUERY_PATH_TRANSLATIONS[i])) {
                return api.substring(0, api.length() - QUERY_PATH_TRANSLATIONS[i].length())
                        + QUERY_PATH_TRANSLATIONS[i + 1];
            }
        }
        return api;
    }

    private static String trimSlash(String s) {
        String v = s == null ? "" : s.trim();
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }

    public String getModel() { return getConfigValue(CONFIG_MODEL, DEFAULT_MODEL); }
    public String getApiKey() { return getConfigValue(CONFIG_API_KEY, ""); }
    public int getTimeoutSeconds() {
        String val = getConfigValue(CONFIG_TIMEOUT, String.valueOf(DEFAULT_TIMEOUT_SECONDS));
        try { return Integer.parseInt(val); } catch (Exception e) { return DEFAULT_TIMEOUT_SECONDS; }
    }

    /** 出片时长（秒），默认 5；方舟 lite 支持 2-12s，超界夹紧避免整单报错 */
    public int getDurationSeconds() {
        String val = getConfigValue(CONFIG_DURATION, "5");
        try {
            int d = Integer.parseInt(val.trim());
            return d < 2 ? 2 : Math.min(d, 12);
        } catch (Exception e) {
            return 5;
        }
    }

    /** 出片分辨率，只认 480p / 720p，其余一律回落 720p */
    public String getResolution() {
        String v = getConfigValue(CONFIG_RESOLUTION, "720p").trim().toLowerCase();
        return ("480p".equals(v) || "1080p".equals(v)) ? v : "720p";
    }

    /**
     * 本次出片该扣哪个积分价。
     * 分辨率直接决定成本（480p 约 1.16 元/5秒，720p 约 2.48 元/5秒），
     * 所以价格必须跟着分辨率走，不能共用一个 credits。
     */
    public String creditActionKey() {
        return "480p".equals(getResolution()) ? "VIDEO_GENERATE_480P" : "VIDEO_GENERATE_720P";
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
     * @return 任务ID（智云 output.task_id / 方舟顶层 id 均已兼容）
     */
    public String submitGeneration(String prompt, List<String> imageUrls, int duration, String ratio) {
        return submitGeneration(prompt, imageUrls, duration, ratio, getResolution());
    }

    public String submitGeneration(String prompt, List<String> imageUrls, int duration, String ratio, String resolution) {
        String apiUrl = getApiUrl();
        String model = getModel();
        String apiKey = getApiKey();

        if (apiKey.isEmpty()) {
            throw new RuntimeException("视频生成未配置：请在SaaS后台配置 ai.video.api_key");
        }

        try {
            Map<String, Object> body = new HashMap<>();
            body.put("model", model);

            // content：文本提示词 + 可选图片（智云/方舟新版 content 混合数组，type=text / image_url）
            List<Map<String, Object>> content = new ArrayList<>();
            content.add(Map.of("type", "text", "text", prompt));

            // 图生视频：产品图作为视觉参考（content[].image_url，智云与方舟通用）
            if (imageUrls != null && !imageUrls.isEmpty()) {
                List<Map<String, Object>> imgs = new ArrayList<>();
                for (String u : imageUrls) {
                    String trimmed = u.trim();
                    if (!trimmed.isEmpty() && trimmed.startsWith("http")) {
                        imgs.add(Map.of("type", "image_url", "image_url", Map.of("url", trimmed)));
                    }
                }
                if (!imgs.isEmpty()) {
                    content.addAll(imgs);
                }
            }
            body.put("content", content);

            // 时长（整数秒）、比例、分辨率、音频、水印
            body.put("duration", duration);
            body.put("ratio", ratio);
            body.put("resolution", resolution == null || resolution.isEmpty() ? "720p" : resolution);
            body.put("generate_audio", true);
            body.put("watermark", false);

            String bodyJson = JSON.writeValueAsString(body);
            log.info("提交视频生成任务: model={}, duration={}s, ratio={}, resolution={}, imageCount={}",
                    model, duration, ratio, resolution, imageUrls == null ? 0 : imageUrls.size());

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
            // 智云返回 output.task_id；方舟返回顶层 id
            String taskId = json.path("output").path("task_id").asText("");
            if (taskId.isEmpty()) {
                taskId = json.path("id").asText("");
            }
            if (taskId.isEmpty()) {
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
        String apiKey = getApiKey();

        if (apiKey.isEmpty()) {
            return VideoGenResult.failed("视频生成未配置");
        }

        try {
            String queryUrl = getQueryUrl() + "/" + taskId;
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(queryUrl))
                    .timeout(Duration.ofSeconds(getTimeoutSeconds()))
                    .header("Authorization", "Bearer " + apiKey)
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            if (code >= 300) {
                // 401/403 是鉴权或查询路径不对，重试一万次也是同样的结果，必须当场判死；
                // 429/5xx 是对方临时扛不住，让任务继续等，别把能出片的单子误杀成失败。
                if (code == 429 || code >= 500) {
                    log.warn("视频状态查询暂时不可用: status={}, taskId={}", code, taskId);
                    return VideoGenResult.queued("查询暂时不可用: HTTP " + code);
                }
                String hint = (code == 401 || code == 403)
                        ? "（鉴权被拒：查 ai.video.api_key 是否有效、ai.video.query_url 是否指向正确的查询端点）"
                        : "";
                log.error("视频生成任务查询失败: status={}, url={}, body={}", code, queryUrl, response.body());
                return VideoGenResult.failed("查询失败: HTTP " + code + " " + hint);
            }

            JsonNode json = JSON.readTree(response.body());
            // 智云返回 output.task_status；方舟返回顶层 status
            String status = json.path("output").path("task_status").asText("");
            if (status.isEmpty()) {
                status = json.path("status").asText("unknown");
            }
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
                        return VideoGenResult.success(videoUrl,
                            json.path("usage").path("completion_tokens").asLong(0));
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

    // ========== 视频本地转存（永久链接） ==========

    /**
     * 把火山TOS签名URL的视频下载到平台本地存储，返回永久可访问URL。
     * 火山返回的签名URL约24小时过期，正式发布前需转存。
     * @param remoteUrl 火山TOS视频URL（签名链接）
     * @param storeId 门店ID（用于目录隔离）
     * @return 本地永久URL（/merchant/ai-files/videos/...）；失败时返回原URL（降级，不阻断流程）
     */
    public String persistVideo(String remoteUrl, Long storeId) {
        if (remoteUrl == null || remoteUrl.isEmpty()) {
            return remoteUrl;
        }
        // 已是本地URL则直接返回
        if (remoteUrl.startsWith(uploadUrlPrefix)) {
            return remoteUrl;
        }
        try {
            String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String fileName = UUID.randomUUID().toString().replace("-", "") + ".mp4";
            String dir = uploadDir + "/videos/" + storeId + "/" + dateStr + "/";
            Files.createDirectories(Paths.get(dir));
            Path target = Paths.get(dir + fileName);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(remoteUrl))
                    .timeout(Duration.ofMinutes(10))
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() >= 300) {
                log.error("视频转存下载失败: status={}, url={}", response.statusCode(), remoteUrl);
                return remoteUrl;
            }
            try (InputStream in = response.body()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            long size = Files.size(target);
            if (size < 1024) {
                log.error("视频转存文件异常过小({}B)，删除回退", size);
                Files.deleteIfExists(target);
                return remoteUrl;
            }
            String localUrl = uploadUrlPrefix + "/videos/" + storeId + "/" + dateStr + "/" + fileName;
            log.info("视频转存成功: {} -> {} ({} bytes)", remoteUrl, localUrl, size);
            return localUrl;
        } catch (Exception e) {
            log.error("视频转存失败: {}, err={}", remoteUrl, e.getMessage());
            return remoteUrl; // 降级：仍使用原签名URL
        }
    }

    // ========== 结果对象 ==========

    public static class VideoGenResult {
        private final String status; // QUEUED / SUCCESS / FAILED
        private final String videoUrl;
        private final String error;
        /** 方舟回传的真实用量（completion_tokens），按 23 元/百万 折算即单条成本，用于成本核算 */
        private final long tokens;

        private VideoGenResult(String status, String videoUrl, String error, long tokens) {
            this.status = status;
            this.videoUrl = videoUrl;
            this.error = error;
            this.tokens = tokens;
        }

        public static VideoGenResult success(String videoUrl) {
            return new VideoGenResult("SUCCESS", videoUrl, null, 0L);
        }

        public static VideoGenResult success(String videoUrl, long tokens) {
            return new VideoGenResult("SUCCESS", videoUrl, null, tokens);
        }

        public static VideoGenResult queued(String msg) {
            return new VideoGenResult("QUEUED", null, msg, 0L);
        }

        public static VideoGenResult failed(String error) {
            return new VideoGenResult("FAILED", null, error, 0L);
        }

        public String getStatus() { return status; }
        public String getVideoUrl() { return videoUrl; }
        public String getError() { return error; }
        public long getTokens() { return tokens; }
    }
}
