package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.QuotaConsumption;
import com.lenscabin.common.entity.StoreQuotaTryon;
import com.lenscabin.common.repository.QuotaConsumptionRepository;
import com.lenscabin.common.repository.StoreQuotaTryonRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;

/**
 * 火山引擎 SeedEdit 3.0 图生图试戴服务
 *
 * 异步接口：提交任务 → 轮询结果
 * - 提交: CVSync2AsyncSubmitTask (req_key=seededit_v3.0)
 * - 查询: CVSync2AsyncGetResult
 *
 * 参考文档: https://docs.volcengine.com/docs/86081/1804561
 */
@Service
public class HuoshanTryonService {

    private static final Logger log = LoggerFactory.getLogger(HuoshanTryonService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String API_URL = "https://visual.volcengineapi.com";
    private static final String API_HOST = "visual.volcengineapi.com";
    private static final String API_VERSION = "2022-08-31";
    private static final String REQ_KEY = "seededit_v3.0";
    private static final String ARK_API_URL = "https://ark.cn-beijing.volces.com/api/v3/images/generations";

    // 正向提示词（固定文案）
    private static final String POSITIVE_PROMPT_PREFIX =
        "以我上传的人像照片为底图，保持人物脸型、发型、衣服、背景和原始光影不变；" +
        "将我提供的眼镜款式自然佩戴在人物脸部鼻梁位置，" +
        "眼镜框贴合面部透视，镜片轻微透明，有真实反光，" +
        "大小比例符合人眼距离，不遮挡眼睛，不改变人物五官结构，整体像真实试戴照片。";

    private String accessKey = "";
    private String secretKey = "";
    private String region = "cn-north-1";
    private String serviceName = "cv";
    private String arkApiKey = "";
    private String arkModel = "doubao-seedream-3-0-t2i-250415";

    // 轮询配置
    private static final int POLL_INTERVAL_MS = 2000;
    private static final int POLL_MAX_ATTEMPTS = 30;

    private final HttpClient httpClient;
    private final StoreQuotaTryonRepository storeQuotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;

    public HuoshanTryonService(StoreQuotaTryonRepository storeQuotaRepo,
                               QuotaConsumptionRepository consumptionRepo) {
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
        this.storeQuotaRepo = storeQuotaRepo;
        this.consumptionRepo = consumptionRepo;
    }

    /**
     * 配置火山方舟 Ark Bearer Token 模式（优先于 CV AK/SK）
     */
    public void configureArk(String arkKey, String model) {
        this.arkApiKey = arkKey != null ? arkKey : "";
        if (model != null && !model.isBlank()) this.arkModel = model;
        log.info("HuoshanTryonService ARK mode configured (model={})", this.arkModel);
    }

    public void configure(String ak, String sk, String rg) {
        this.accessKey = ak; this.secretKey = sk;
        this.region = rg != null ? rg : "cn-north-1";
    }

    public boolean isConfigured() {
        if (!arkApiKey.isBlank()) return true;
        return accessKey != null && !accessKey.isBlank() && secretKey != null && !secretKey.isBlank();
    }

    /**
     * 检查门店试戴额度是否充足
     * @return true=有额度, false=余额不足
     */
    public boolean checkStoreQuota(Long storeId) {
        if (storeId == null) return true; // 无门店ID时不限制（兼容旧逻辑）
        return storeQuotaRepo.findByStoreId(storeId)
                .map(q -> q.getBalance() > 0)
                .orElse(false);
    }

    /**
     * 获取门店试戴余额
     */
    public int getStoreTryonBalance(Long storeId) {
        if (storeId == null) return -1; // -1 表示不限制
        return storeQuotaRepo.findByStoreId(storeId)
                .map(StoreQuotaTryon::getBalance)
                .orElse(0);
    }

    /**
     * 扣除门店试戴额度（成功后调用）
     */
    private void deductStoreQuota(Long storeId) {
        if (storeId == null) return;
        storeQuotaRepo.findByStoreId(storeId).ifPresent(q -> {
            q.setBalance(Math.max(0, q.getBalance() - 1));
            q.setTotalConsumed(q.getTotalConsumed() + 1);
            storeQuotaRepo.save(q);
        });
        // 记录消耗流水
        QuotaConsumption qc = new QuotaConsumption();
        qc.setStoreId(storeId);
        qc.setQuotaType("TRYON");
        qc.setTryonCount(1);
        qc.setSource("STORE_TRYON");
        qc.setRemark("门店AI试戴消耗");
        consumptionRepo.save(qc);
    }

    /**
     * 执行试戴（异步：提交任务 → 轮询结果）
     * 自动检查门店额度，成功后自动扣除
     */
    public HuoshanResult tryOn(String userPhotoBase64, String frameImageUrl,
                                String frameImageBase64, Long storeId,
                                String frameName, String frameColor, String frameMaterial) {
        // 1. 检查门店额度
        if (storeId != null && !checkStoreQuota(storeId)) {
            return new HuoshanResult(false, null, null, "门店试戴额度不足，请联系商家充值");
        }

        if (!isConfigured()) {
            // 未配置 API 时明确失败，不再返回原图假装成功，也不扣额度
            log.error("Huoshan tryOn aborted: API keys not configured");
            return new HuoshanResult(false, null, null, "AI试戴服务未配置，请联系管理员");
        }

        // Ark Bearer Token 模式（同步）优先
        if (!arkApiKey.isBlank()) {
            return tryOnArk(userPhotoBase64, frameImageUrl, frameImageBase64, frameName, frameColor, frameMaterial, storeId);
        }

        try {
            // 2. 构建 prompt
            String prompt = buildPrompt(frameName, frameColor, frameMaterial);

            // 3. 构建提交任务请求体
            String submitBody = buildSubmitRequest(userPhotoBase64, prompt);
            String submitQuery = "Action=CVSync2AsyncSubmitTask&Version=" + API_VERSION;

            // 4. 签名并提交任务
            String submitResp = signedRequest(submitQuery, submitBody);
            if (submitResp == null) {
                log.error("Huoshan tryOn submit returned empty response");
                return new HuoshanResult(false, null, null, "试戴服务请求失败，请重试");
            }

            JsonNode submitRoot = JSON.readTree(submitResp);
            if (submitRoot.get("code").asInt() != 10000) {
                String errMsg = extractErrorMessage(submitResp, 400);
                log.warn("Submit task failed: {}", errMsg);
                return new HuoshanResult(false, null, null, errMsg);
            }

            String taskId = submitRoot.at("/data/task_id").asText();
            if (taskId == null || taskId.isEmpty()) {
                log.warn("No task_id in submit response");
                return new HuoshanResult(false, null, null, "任务提交失败：无 task_id");
            }
            log.info("Tryon task submitted: {} for store {}", taskId, storeId);

            // 5. 轮询结果
            HuoshanResult result = pollResult(taskId);

            // 6. 成功后扣除门店额度
            if (result.isSuccess() && storeId != null) {
                deductStoreQuota(storeId);
            }

            return result;

        } catch (Exception e) {
            log.error("Huoshan tryOn failed", e);
            return new HuoshanResult(false, null, null, "试戴服务异常，请稍后重试");
        }
    }

    /**
     * 兼容旧签名（无镜框详情）
     */
    public HuoshanResult tryOn(String userPhotoBase64, String frameImageUrl,
                                String frameImageBase64, Long storeId) {
        return tryOn(userPhotoBase64, frameImageUrl, frameImageBase64, storeId, null, null, null);
    }

    /**
     * Ark 同步试戴：POST https://ark.cn-beijing.volces.com/api/v3/images/generations (Bearer Token)
     */
    private HuoshanResult tryOnArk(String userPhotoBase64, String frameImageUrl, String frameImageBase64, String frameName, String frameColor, String frameMaterial, Long storeId) {
        try {
            String frameField = null;
            if (frameImageBase64 != null && !frameImageBase64.isBlank()) {
                frameField = frameImageBase64;
                if (!frameField.startsWith("data:")) {
                    frameField = "data:image/png;base64," + frameField;
                }
            } else if (frameImageUrl != null && !frameImageUrl.isBlank()) {
                // Convert URL to base64 to guarantee Ark API receives the image data
                String b64 = urlToBase64(frameImageUrl);
                frameField = b64 != null ? b64 : frameImageUrl; // fallback to URL if download fails
            }
            String prompt;
            if (frameField != null) {
                prompt = "图1是人物自拍，图2是眼镜产品图。" +
                    "核心规则：眼镜的镜框形状、颜色、材质、镜框粗细必须与图2完全一致，逐像素复制图2中的镜框，" +
                    "禁止创造新的眼镜形状，禁止简化，禁止变形，禁止重新设计，禁止替换为其他款式。" +
                    "将图2中的眼镜精确佩戴到图1人物脸上：镜框对齐眼眶，鼻托落在鼻梁，透视角度与脸型匹配。" +
                    "镜腿处理（最关键）：镜腿颜色、材质、长度、形态必须与图2完全一致，从镜框两侧铰链处自然延伸。" +
                    "镜腿颜色必须是深黑色或与图2镜腿完全一致的深色，不可变浅、不可变蓝、不可变色。" +
                    "镜腿保持笔直的直线形态（与产品图一致的直腿），向前方观察者视角看呈直线延伸，自然架在耳朵上方，末端微微弯曲勾住耳朵。" +
                    "镜腿不可弯曲缠绕头部，不可明显弯向脸侧，不可漂浮在脸前方，不可横穿脸部。" +
                    "正面视角下镜腿大部分被头部和耳朵遮挡，只在太阳穴处可见一小段笔直镜腿自然过渡。" +
                    "镜框与镜腿连接处（桩头铰链）清晰完整，无断裂、无错位、无多余延伸。" +
                    "镜腿有真实阴影，不可出现贴纸感或悬浮感。" +
                    "保持人物五官、脸型、发型、衣服、背景、光线不变。镜片透明，眼睛可透过镜片看见。" +
                    "眼镜整体贴合面部，有真实阴影和光影融合。原生照片质感，看不出合成痕迹。";
            } else {
                prompt = buildPrompt(frameName, frameColor, frameMaterial);
            }
            String photoField = userPhotoBase64;
            if (!photoField.startsWith("data:")) {
                photoField = "data:image/jpeg;base64," + photoField;
            }
            var root = JSON.createObjectNode();
            root.put("model", arkModel);
            root.put("prompt", prompt);
            if (frameField != null) {
                var imgs = JSON.createArrayNode();
                imgs.add(photoField);
                imgs.add(frameField);
                root.set("image", imgs);
            } else {
                root.put("image", photoField);
            }
            root.put("size", "1024x1024");
            root.put("response_format", "url");
            root.put("watermark", false);
            root.put("image_weight", 0.95);
            String body = JSON.writeValueAsString(root);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ARK_API_URL))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + arkApiKey)
                    .timeout(Duration.ofSeconds(60))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                String errMsg = extractErrorMessage(resp.body(), resp.statusCode());
                log.warn("Ark tryon failed HTTP {}: {}", resp.statusCode(), errMsg);
                return new HuoshanResult(false, null, null, errMsg);
            }
            JsonNode respRoot = JSON.readTree(resp.body());
            JsonNode data = respRoot.get("data");
            if (data != null && data.isArray() && data.size() > 0) {
                String img = data.get(0).path("url").asText();
                if (img == null || img.isEmpty()) {
                    img = data.get(0).path("b64_json").asText();
                    if (img != null && !img.isEmpty()) img = "data:image/png;base64," + img;
                }
                if (img != null && !img.isEmpty()) {
                    if (storeId != null) deductStoreQuota(storeId);
                    String rid = respRoot.path("id").asText("ark-" + System.currentTimeMillis());
                    log.info("Ark tryon success for store {} (image len={})", storeId, img.length());
                    return new HuoshanResult(true, img, rid, null);
                }
            }
            log.warn("Ark tryon: no image in response: {}", resp.body().length() > 200 ? resp.body().substring(0, 200) : resp.body());
            return new HuoshanResult(false, null, null, "生成完成但未返回图片");
        } catch (Exception e) {
            log.error("Ark tryon failed", e);
            return new HuoshanResult(false, null, null, "试戴服务异常，请稍后重试");
        }
    }

    /**
     * Download image from URL and convert to base64 data URI.
     * Ensures Ark API actually receives the image data rather than relying on URL fetching.
     */
    private String urlToBase64(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();
            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 200 && resp.body() != null && resp.body().length > 0) {
                String contentType = "image/jpeg";
                if (resp.headers().firstValue("Content-Type").isPresent()) {
                    contentType = resp.headers().firstValue("Content-Type").get();
                    if (contentType.contains(";")) contentType = contentType.split(";")[0].trim();
                }
                String b64 = java.util.Base64.getEncoder().encodeToString(resp.body());
                return "data:" + contentType + ";base64," + b64;
            }
            log.warn("urlToBase64 failed: HTTP {} for {}", resp.statusCode(), url);
        } catch (Exception e) {
            log.warn("urlToBase64 error for {}: {}", url, e.getMessage());
        }
        return null;
    }

    private String buildPrompt(String frameName, String frameColor, String frameMaterial) {
        StringBuilder sb = new StringBuilder(POSITIVE_PROMPT_PREFIX);
        if (frameName != null && !frameName.isEmpty()) {
            sb.append("眼镜款式：").append(frameName);
            if (frameColor != null && !frameColor.isEmpty()) sb.append("，").append(frameColor).append("色");
            if (frameMaterial != null && !frameMaterial.isEmpty()) sb.append("，").append(frameMaterial).append("材质");
            sb.append("。");
        }
        return sb.toString();
    }

    private String buildSubmitRequest(String photoBase64, String prompt) {
        try {
            var root = JSON.createObjectNode();
            root.put("req_key", REQ_KEY);
            var arr = root.putArray("binary_data_base64");
            arr.add(photoBase64);
            root.put("prompt", prompt);
            root.put("seed", -1);
            root.put("scale", 0.5);
            return JSON.writeValueAsString(root);
        } catch (Exception e) {
            throw new RuntimeException("Failed to build request", e);
        }
    }

    private HuoshanResult pollResult(String taskId) throws Exception {
        String queryBody = JSON.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("req_key", REQ_KEY);
            put("task_id", taskId);
            put("req_json", "{\"return_url\":true}");
        }});
        String query = "Action=CVSync2AsyncGetResult&Version=" + API_VERSION;

        for (int i = 0; i < POLL_MAX_ATTEMPTS; i++) {
            Thread.sleep(POLL_INTERVAL_MS);

            String resp = signedRequest(query, queryBody);
            if (resp == null) continue;

            JsonNode root = JSON.readTree(resp);
            if (root.get("code").asInt() != 10000) {
                String errMsg = extractErrorMessage(resp, 400);
                log.warn("Query task failed: {}", errMsg);
                return new HuoshanResult(false, null, null, errMsg);
            }

            String status = root.at("/data/status").asText();
            if ("done".equals(status)) {
                String img = parseImage(resp);
                String rid = extractReqId(resp);
                if (img != null) {
                    log.info("Tryon task done: {}, image length: {}", taskId, img.length());
                    return new HuoshanResult(true, img, rid, null);
                } else {
                    log.warn("Task done but no image in response");
                    return new HuoshanResult(false, null, rid, "生成完成但未返回图片");
                }
            } else if ("not_found".equals(status) || "expired".equals(status)) {
                log.warn("Task {} status: {}", taskId, status);
                return new HuoshanResult(false, null, null, "任务已过期或未找到");
            }
            log.debug("Task {} status: {}, polling...", taskId, status);
        }

        log.warn("Task {} polling timeout after {} attempts", taskId, POLL_MAX_ATTEMPTS);
        return new HuoshanResult(false, null, null, "生成超时，请重试");
    }

    private String signedRequest(String query, String body) throws Exception {
        VolcSignerV4 signer = new VolcSignerV4(accessKey, secretKey, region, serviceName);
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC);
        String xDate = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"));
        LinkedHashMap<String, String> hdrs = new LinkedHashMap<>();
        hdrs.put("content-type", "application/json");
        hdrs.put("host", API_HOST);
        String auth = signer.signWithTime("POST", "/", query, body, hdrs, now);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(API_URL + "/?" + query))
                .header("Content-Type", "application/json")
                .header("Host", API_HOST)
                .header("X-Date", xDate)
                .header("Authorization", auth)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() == 200) {
            return resp.body();
        }
        String errMsg = extractErrorMessage(resp.body(), resp.statusCode());
        throw new RuntimeException("API " + query.split("&")[0] + " 返回 HTTP " + resp.statusCode() + ": " + errMsg);
    }

    private String extractErrorMessage(String body, int statusCode) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode msg = root.get("message");
            if (msg != null && msg.isTextual()) return msg.asText();
            msg = root.at("/ResponseMetadata/Error/Message");
            if (!msg.isMissingNode()) return msg.asText();
            msg = root.at("/error/message");
            if (!msg.isMissingNode()) return msg.asText();
        } catch (Exception ignored) {}
        return "API " + statusCode;
    }

    private String parseImage(String body) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode urls = root.at("/data/image_urls");
            if (urls.isArray() && urls.size() > 0) return urls.get(0).asText();
            JsonNode b64 = root.at("/data/binary_data_base64");
            if (b64.isArray() && b64.size() > 0) return "data:image/jpeg;base64," + b64.get(0).asText();
        } catch (Exception e) {
            log.warn("Failed to parse image: {}", e.getMessage());
        }
        return null;
    }

    private String extractReqId(String body) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode reqId = root.at("/request_id");
            if (!reqId.isMissingNode()) return reqId.asText();
        } catch (Exception ignored) {}
        return "vc-" + System.currentTimeMillis();
    }

    private HuoshanResult simulateTryon(String photo, String frameUrl, String frameBase64) {
        // 未配置/降级时明确失败，禁止把用户原图当作试戴结果返回
        log.warn("Simulated tryon is disabled and returns failure (no API key / fallback)");
        return new HuoshanResult(false, null, null, "AI试戴服务未配置，请联系管理员");
    }

    public static class HuoshanResult {
        private final boolean success; private final String resultImage;
        private final String requestId; private final String error;
        public HuoshanResult(boolean s, String img, String rid, String err) {
            this.success = s; this.resultImage = img; this.requestId = rid; this.error = err;
        }
        public boolean isSuccess() { return success; }
        public String getResultImage() { return resultImage; }
        public String getRequestId() { return requestId; }
        public String getError() { return error; }
    }
}
