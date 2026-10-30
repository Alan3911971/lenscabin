package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.AiCallLog;
import com.lenscabin.common.entity.QuotaConsumption;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.entity.StoreQuotaModel;
import com.lenscabin.common.repository.AiCallLogRepository;
import com.lenscabin.common.repository.QuotaConsumptionRepository;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.repository.StoreQuotaModelRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 模型路由服务
 * <p>
 * 一期对接 OmniRoute 模型聚合网关（OpenAI 兼容接口）。
 * OmniRoute 内部已聚合多家模型，high-availability 模式自动负载均衡+故障转移。
 * </p>
 * <p>
 * 负责：
 * 1. 调用 OmniRoute API（OpenAI 兼容格式）
 * 2. 配额扣费（预扣/实扣/失败退还）
 * 3. 调用日志记录（AiCallLog）
 * 4. 从 SaasConfig 读取配置
 * </p>
 */
@Service
public class ModelRouterService {

    private static final Logger log = LoggerFactory.getLogger(ModelRouterService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    // 默认配置（可被 SaasConfig 覆盖）
    private static final String DEFAULT_API_URL = "http://lingdie.com:20128/v1/chat/completions";
    private static final String DEFAULT_MODEL = "high-availability";
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;
    private static final String DEFAULT_API_KEY = "omniroute";

    // 配置 key
    private static final String CONFIG_API_URL = "ai.omniroute.api_url";
    private static final String CONFIG_MODEL = "ai.omniroute.model";
    private static final String CONFIG_API_KEY = "ai.omniroute.api_key";
    private static final String CONFIG_TIMEOUT = "ai.omniroute.timeout";

    private final HttpClient httpClient;
    private final StoreQuotaModelRepository quotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final AiCallLogRepository aiCallLogRepo;
    private final SaasConfigRepository configRepo;

    @Autowired
    public ModelRouterService(StoreQuotaModelRepository quotaRepo,
                               QuotaConsumptionRepository consumptionRepo,
                               AiCallLogRepository aiCallLogRepo,
                               SaasConfigRepository configRepo) {
        this.quotaRepo = quotaRepo;
        this.consumptionRepo = consumptionRepo;
        this.aiCallLogRepo = aiCallLogRepo;
        this.configRepo = configRepo;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    /**
     * 确保门店有模型额度行。原子扣款靠 UPDATE 生效，行不存在时会直接返回 0 行被误判成「余额不足」，
     * 所以先保证行存在。并发下唯一约束冲突说明已被别的线程建好，忽略即可。
     */
    private void ensureStoreQuotaRow(Long storeId) {
        if (storeId == null || quotaRepo.findByStoreId(storeId).isPresent()) {
            return;
        }
        try {
            StoreQuotaModel n = new StoreQuotaModel();
            n.setStoreId(storeId);
            n.setTotalRecharged(0L);
            n.setTotalConsumed(0L);
            n.setBalance(0L);
            quotaRepo.saveAndFlush(n);
        } catch (Exception e) {
            log.warn("[ModelRouter] 并发创建模型额度行冲突（可忽略）storeId={}", storeId);
        }
    }

    /**
     * 对话补全（带配额扣费，支持多模态图片）
     */
    @Transactional
    public String chatCompletionWithImages(Long storeId, String agentType, String systemPrompt,
                                             String userInput, List<String> imageUrls,
                                             List<ChatMessage> history, int maxTokens) {
        if (imageUrls == null || imageUrls.isEmpty()) {
            return chatCompletion(storeId, agentType, systemPrompt, userInput, history, maxTokens);
        }

        log.info("多模态调用: storeId={}, agentType={}, imageCount={}", storeId, agentType, imageUrls.size());

        ensureStoreQuotaRow(storeId);
        if (quotaRepo.deductBalanceAtomic(storeId, (long) maxTokens) == 0) {
            Long cur = quotaRepo.readBalance(storeId);
            throw new QuotaInsufficientException("模型额度不足，当前剩余: "
                    + (cur != null ? cur : 0) + " token，需要: " + maxTokens);
        }

        long actualTokens = 0;
        boolean success = false;
        String errorMsg = null;
        String resultContent = null;

        try {
            OmniRouteResult r = callOmniRouteApiWithImages(systemPrompt, userInput, imageUrls, history, maxTokens);
            long baseTokens = (r.usageTokens != null)
                    ? r.usageTokens
                    : estimateTokens(resultContent, userInput, systemPrompt);
            actualTokens = baseTokens + imageUrls.size() * 200;
            success = true;
        } catch (Exception e) {
            log.error("OmniRoute多模态API调用失败: agentType={}, storeId={}", agentType, storeId, e);
            errorMsg = e.getMessage();
        }

        long diff = maxTokens - actualTokens;
        if (diff > 0 && success) {
            if (quotaRepo.refundBalanceAtomic(storeId, diff) == 0) {
                log.error("[ModelRouter] 多模态退还预扣额度失败 storeId={} diff={}", storeId, diff);
            }
        } else if (diff < 0 && success) {
            // 实际用量超过预扣（含图片 token 与推理 token）：补扣差额，余额不足保持不为负、记警告
            long extra = -diff;
            int charged = quotaRepo.deductBalanceAtomic(storeId, extra);
            if (charged == 0) {
                log.warn("[ModelRouter] 多模态补扣超额额度失败(余额不足) storeId={} extra={}", storeId, extra);
            }
        } else if (!success) {
            if (quotaRepo.refundBalanceAtomic(storeId, (long) maxTokens) == 0) {
                log.error("[ModelRouter] 多模态调用失败后退还额度异常 storeId={} maxTokens={}", storeId, maxTokens);
            }
        }

        if (success && actualTokens > 0) {
            QuotaConsumption consumption = new QuotaConsumption();
            consumption.setStoreId(storeId);
            consumption.setQuotaType("MODEL");
            consumption.setAgentType(agentType);
            consumption.setModelTokens(actualTokens);
            consumption.setRemark("AI多模态模型调用 - " + agentType);
            consumption.setSource("AGENT");
            consumption.setCreatedAt(LocalDateTime.now());
            consumptionRepo.save(consumption);
        }

        AiCallLog callLog = new AiCallLog();
        callLog.setSiteId(storeId != null ? storeId : 0L);
        callLog.setModelName(getModel());
        callLog.setCallType("chat_multimodal_" + agentType);
        callLog.setCost(new java.math.BigDecimal(actualTokens));
        callLog.setRequestBody(abbrev(systemPrompt + " | " + userInput + " | images:" + imageUrls.size(), 500));
        callLog.setResponseBody(abbrev(resultContent != null ? resultContent : errorMsg, 500));
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
        callLog.setCreatedAt(LocalDateTime.now());
        aiCallLogRepo.save(callLog);

        if (!success) {
            throw new ModelCallException("模型调用失败: " + errorMsg);
        }

        return resultContent;
    }

    /**
     * 对话补全（带配额扣费）
     * @param storeId 门店ID（用于扣费）
     * @param agentType Agent类型（用于日志）
     * @param systemPrompt 系统提示词
     * @param userInput 用户输入
     * @param history 对话历史
     * @param maxTokens 最大token（预扣额度）
     * @return AI 回复内容
     */
    @Transactional
    public String chatCompletion(Long storeId, String agentType, String systemPrompt,
                                  String userInput, List<ChatMessage> history, int maxTokens) {
        return chatCompletion(storeId, agentType, systemPrompt, userInput, history, maxTokens, null);
    }

    /**
     * 对话补全（带配额扣费 + 业务归因）
     *
     * ── 为什么必须有 refId 这个重载（2026-10-31 补）──────────────────
     * lc_quota_consumption 一直有 ref_id 列，但这里从来没往里写值，
     * 于是「这次数字员工任务到底花了多少 token」在流水里是查不出来的：
     * 一次 run 会产生 1~4 条 MODEL 流水，只能按 store_id + agent_type 聚合，
     * 而 MARKETING 和 OPERATIONS 的流水会长得一模一样，无法区分是哪次任务。
     * 后果是「改 Bot 之后有没有变好」永远证明不了 —— 没有 per-run 归因就没有基线。
     *
     * 这里只是把调用方已知的 taskId 透传进来写进 ref_id，**不新增任何列**
     * （生产库 ddl-auto=update 会反向改表，能不动 schema 就不动）。
     *
     * @param refId  业务关联ID（数字员工任务传 lc_agent_task.id）；无则传 null
     */
    @Transactional
    public String chatCompletion(Long storeId, String agentType, String systemPrompt,
                                  String userInput, List<ChatMessage> history, int maxTokens,
                                  Long refId) {
        // 1. 预扣配额（原子 UPDATE，禁止「读-改-写」）
        ensureStoreQuotaRow(storeId);
        if (quotaRepo.deductBalanceAtomic(storeId, (long) maxTokens) == 0) {
            // 影响 0 行 = 余额不足（或并发下被别的调用抢先扣完）——必须拒绝，不许放行
            Long cur = quotaRepo.readBalance(storeId);
            throw new QuotaInsufficientException("模型额度不足，当前剩余: "
                    + (cur != null ? cur : 0) + " token，需要: " + maxTokens);
        }

        long actualTokens = 0;
        boolean success = false;
        String errorMsg = null;
        String resultContent = null;

        try {
            // 2. 调用 OmniRoute API
            OmniRouteResult r = callOmniRouteApi(systemPrompt, userInput, history, maxTokens);
            resultContent = r.content;
            actualTokens = (r.usageTokens != null)
                    ? r.usageTokens
                    : estimateTokens(resultContent, userInput, systemPrompt);
            success = true;
        } catch (Exception e) {
            log.error("OmniRoute API调用失败: agentType={}, storeId={}", agentType, storeId, e);
            errorMsg = e.getMessage();
        }

        // 3. 实扣调整（多退少补，含超额补扣）——原子退还/补扣，不拿内存旧实体做加减再 save
        long diff = maxTokens - actualTokens;
        if (diff > 0 && success) {
            // 多扣了，退还差额
            int refunded = quotaRepo.refundBalanceAtomic(storeId, diff);
            if (refunded == 0) {
                log.error("[ModelRouter] 退还预扣额度失败 storeId={} diff={} agentType={}",
                        storeId, diff, agentType);
            }
        } else if (diff < 0 && success) {
            // 实际用量超过预扣（推理模型 reasoning token 可能使总 token 超出 max_tokens 上限）：补扣差额，
            // 余额不足则保持不为负、记警告（该部分由我方承担），不阻断业务。
            long extra = -diff;
            int charged = quotaRepo.deductBalanceAtomic(storeId, extra);
            if (charged == 0) {
                log.warn("[ModelRouter] 补扣超额额度失败(余额不足) storeId={} extra={} agentType={}",
                        storeId, extra, agentType);
            }
        } else if (!success) {
            // 调用失败，全额退还
            int refunded = quotaRepo.refundBalanceAtomic(storeId, (long) maxTokens);
            if (refunded == 0) {
                log.error("[ModelRouter] 调用失败后退还额度异常 storeId={} maxTokens={} agentType={}",
                        storeId, maxTokens, agentType);
            }
        }

        // 4. 记录消耗流水
        if (success && actualTokens > 0) {
            QuotaConsumption consumption = new QuotaConsumption();
            consumption.setStoreId(storeId);
            consumption.setQuotaType("MODEL");
            consumption.setAgentType(agentType);
            consumption.setModelTokens(actualTokens);
            consumption.setRemark("AI模型调用 - " + agentType);
            consumption.setSource("AGENT");
            consumption.setRefId(refId);
            consumption.setCreatedAt(LocalDateTime.now());
            consumptionRepo.save(consumption);
        }

        // 5. 记录调用日志
        AiCallLog callLog = new AiCallLog();
        callLog.setSiteId(storeId != null ? storeId : 0L);
        callLog.setModelName(getModel());
        callLog.setCallType("chat_" + agentType);
        callLog.setCost(new java.math.BigDecimal(actualTokens));
        callLog.setRequestBody(abbrev(systemPrompt + " | " + userInput, 500));
        callLog.setResponseBody(abbrev(resultContent != null ? resultContent : errorMsg, 500));
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
        callLog.setCreatedAt(LocalDateTime.now());
        aiCallLogRepo.save(callLog);

        if (!success) {
            throw new ModelCallException("模型调用失败: " + errorMsg);
        }

        return resultContent;
    }

    /**
     * 对话补全（简化版，无配额扣费，用于系统内部调用）
     */
    public String chatCompletionNoQuota(String systemPrompt, String userInput,
                                          List<ChatMessage> history, int maxTokens) throws Exception {
        try {
            OmniRouteResult r = callOmniRouteApi(systemPrompt, userInput, history, maxTokens);
            return r.content;
        } catch (Exception e) {
            log.error("OmniRoute API调用失败(无配额)", e);
            throw new ModelCallException("模型调用失败: " + e.getMessage());
        }
    }

    /**
     * 调用 OmniRoute API（OpenAI 兼容格式）
     */
    private OmniRouteResult callOmniRouteApi(String systemPrompt, String userInput,
                                      List<ChatMessage> history, int maxTokens) throws Exception {
        // 构建消息列表
        List<ChatMessage> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isEmpty()) {
            messages.add(ChatMessage.system(systemPrompt));
        }
        if (history != null) {
            messages.addAll(history);
        }
        messages.add(ChatMessage.user(userInput));

        // 构建请求体
        String requestBody = buildRequestBody(messages, maxTokens);
        log.info("OmniRoute请求: url={}, model={}, bodySize={}bytes",
                getApiUrl(), getModel(), requestBody.length());

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(getApiUrl()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + getApiKey())
                .timeout(Duration.ofSeconds(getTimeout()))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        // 最多重试5次，指数退避（2s, 4s, 8s, 16s）
        Exception lastException = null;
        int maxAttempts = 5;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() == 200) {
                    log.info("OmniRoute API调用成功, attempt={}", attempt);
                    return parseResponse(response.body());
                } else {
                    log.error("OmniRoute API返回错误: attempt={}, status={}, body={}",
                            attempt, response.statusCode(), abbrev(response.body(), 200));
                    throw new RuntimeException("OmniRoute API HTTP " + response.statusCode() + ": "
                            + abbrev(response.body(), 200));
                }
            } catch (Exception e) {
                lastException = e;
                log.warn("OmniRoute API调用失败(attempt={}/{}): {}", attempt, maxAttempts, e.getMessage());
                if (attempt < maxAttempts) {
                    // 指数退避：2s, 4s, 8s, 16s
                    long waitMs = (long) Math.pow(2, attempt) * 1000;
                    log.info("等待{}ms后重试...", waitMs);
                    Thread.sleep(waitMs);
                }
            }
        }
        throw lastException;
    }

    /**
     * 调用 OmniRoute API（多模态，带图片）
     */
    private OmniRouteResult callOmniRouteApiWithImages(String systemPrompt, String userInput,
                                                List<String> imageUrls, List<ChatMessage> history,
                                                int maxTokens) throws Exception {
        List<ChatMessage> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isEmpty()) {
            messages.add(ChatMessage.system(systemPrompt));
        }
        if (history != null) {
            messages.addAll(history);
        }
        // 用户消息带图片
        messages.add(ChatMessage.userWithImages(userInput, imageUrls));

        String requestBody = buildRequestBody(messages, maxTokens);

        log.info("多模态请求体: {}", abbrev(requestBody, 300));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(getApiUrl()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + getApiKey())
                .timeout(Duration.ofSeconds(getTimeout()))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() == 200) {
            return parseResponse(response.body());
        } else {
            log.error("OmniRoute多模态API返回错误: status={}, body={}", response.statusCode(),
                    abbrev(response.body(), 200));
            throw new RuntimeException("OmniRoute API HTTP " + response.statusCode() + ": "
                    + abbrev(response.body(), 200));
        }
    }

    /**
     * 构建 OpenAI 兼容请求体（支持多模态）
     */
    private String buildRequestBody(List<ChatMessage> messages, int maxTokens) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("{\"model\":\"").append(escapeJson(getModel())).append("\",");
            sb.append("\"messages\":[");
            for (int i = 0; i < messages.size(); i++) {
                ChatMessage msg = messages.get(i);
                if (i > 0) sb.append(",");
                sb.append("{\"role\":\"").append(escapeJson(msg.getRole())).append("\",");

                if (msg.hasImages()) {
                    // 多模态格式：content 为数组
                    sb.append("\"content\":[");
                    // 文本内容
                    sb.append("{\"type\":\"text\",\"text\":\"").append(escapeJson(msg.getContent() != null ? msg.getContent() : "")).append("\"},");
                    // 图片内容
                    List<String> urls = msg.getImageUrls();
                    for (int j = 0; j < urls.size(); j++) {
                        if (j > 0) sb.append(",");
                        sb.append("{\"type\":\"image_url\",\"image_url\":{\"url\":\"").append(escapeJson(urls.get(j))).append("\"}}");
                    }
                    sb.append("]");
                } else {
                    // 普通文本格式
                    sb.append("\"content\":\"").append(escapeJson(msg.getContent())).append("\"");
                }
                sb.append("}");
            }
            sb.append("],");
            sb.append("\"max_tokens\":").append(maxTokens).append(",");
            sb.append("\"temperature\":0.7,");
            sb.append("\"stream\":false}");
            return sb.toString();
        } catch (Exception e) {
            log.error("构建请求体失败", e);
            return "{}";
        }
    }

    /**
     * 解析 OmniRoute 响应：拆出文本 content 与真实 usage token 数。
     * 解析失败时 content 回退为原文、usage 置 null（调用方回退到字符估算，不阻断业务）。
     */
    private OmniRouteResult parseResponse(String responseBody) {
        try {
            JsonNode root = JSON.readTree(responseBody);
            String content = extractContentFrom(root);
            Long usage = extractUsageTokens(root);
            return new OmniRouteResult(content, usage);
        } catch (Exception e) {
            log.error("解析AI响应失败", e);
            return new OmniRouteResult(responseBody, null);
        }
    }

    private String extractContentFrom(JsonNode root) {
        JsonNode choices = root.get("choices");
        if (choices != null && choices.isArray() && choices.size() > 0) {
            JsonNode message = choices.get(0).get("message");
            if (message != null) {
                JsonNode content = message.get("content");
                if (content != null) {
                    return content.asText();
                }
            }
        }
        return null;
    }

    /**
     * 从 OpenAI 兼容 usage 中真实计费 token 数：prompt + completion + reasoning。
     * 推理模型（如 omniroute auto）会产生 reasoning_tokens，必须计入，否则门店少算。
     * 上游未返回 usage 时返回 null，由调用方回退到字符估算。
     */
    private Long extractUsageTokens(JsonNode root) {
        JsonNode usage = root.get("usage");
        if (usage == null || !usage.isObject()) return null;
        long prompt = optLong(usage, "prompt_tokens");
        long completion = optLong(usage, "completion_tokens");
        long reasoning = optLong(usage, "reasoning_tokens");
        long total = prompt + completion + reasoning;
        return total > 0 ? total : null;
    }

    private static long optLong(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return (v != null && v.isNumber()) ? v.asLong() : 0L;
    }

    /**
     * 估算 token 数（简化估算：字符数/4）
     */
    private long estimateTokens(String result, String input, String systemPrompt) {
        int totalChars = 0;
        if (result != null) totalChars += result.length();
        if (input != null) totalChars += input.length();
        if (systemPrompt != null) totalChars += systemPrompt.length();
        return Math.max(1, totalChars / 4);
    }

    // ========== 配置读取 ==========

    private String getApiUrl() {
        return getConfigValue(CONFIG_API_URL, DEFAULT_API_URL);
    }

    private String getModel() {
        return getConfigValue(CONFIG_MODEL, DEFAULT_MODEL);
    }

    private String getApiKey() {
        return getConfigValue(CONFIG_API_KEY, DEFAULT_API_KEY);
    }

    private int getTimeout() {
        String val = getConfigValue(CONFIG_TIMEOUT, String.valueOf(DEFAULT_TIMEOUT_SECONDS));
        try {
            return Integer.parseInt(val);
        } catch (Exception e) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
    }

    private String getConfigValue(String key, String defaultValue) {
        if (configRepo != null) {
            try {
                SaasConfig cfg = configRepo.findByConfigKey(key).orElse(null);
                if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                    return cfg.getConfigValue();
                }
            } catch (Exception ignored) {}
        }
        return defaultValue;
    }

    // ========== 工具方法 ==========

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String abbrev(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    // ========== 内部异常类 ==========

    public static class QuotaInsufficientException extends RuntimeException {
        public QuotaInsufficientException(String message) {
            super(message);
        }
    }

    public static class ModelCallException extends RuntimeException {
        public ModelCallException(String message) {
            super(message);
        }
    }

    // ========== 内部消息类 ==========

    public static class ChatMessage {
        private String role;
        private String content;
        private List<String> imageUrls; // 多模态：图片URL列表

        public ChatMessage() {}

        public ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
        }

        public static ChatMessage system(String content) {
            return new ChatMessage("system", content);
        }

        public static ChatMessage user(String content) {
            return new ChatMessage("user", content);
        }

        public static ChatMessage userWithImages(String content, List<String> imageUrls) {
            ChatMessage msg = new ChatMessage("user", content);
            msg.imageUrls = imageUrls;
            return msg;
        }

        public static ChatMessage assistant(String content) {
            return new ChatMessage("assistant", content);
        }

        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public List<String> getImageUrls() { return imageUrls; }
        public void setImageUrls(List<String> imageUrls) { this.imageUrls = imageUrls; }
        public boolean hasImages() { return imageUrls != null && !imageUrls.isEmpty(); }
    }

    /**
     * OmniRoute 调用结果：文本 content + 真实用量 token 数（可能为 null）。
     */
    private static class OmniRouteResult {
        final String content;
        final Long usageTokens;
        OmniRouteResult(String content, Long usageTokens) {
            this.content = content;
            this.usageTokens = usageTokens;
        }
    }
}
