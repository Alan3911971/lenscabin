package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * AI Agent 模型调用服务
 * 9大Agent通过此服务调用大模型API（OpenAI兼容）
 */
@Service
public class AiAgentService {
    private EmailMarketingService emailService;
    private VoiceCallService voiceCallService;
    private VideoPublishService videoPublishService;

    public void setEmailService(EmailMarketingService s) { this.emailService = s; }
    public void setVoiceCallService(VoiceCallService s) { this.voiceCallService = s; }
    public void setVideoPublishService(VideoPublishService s) { this.videoPublishService = s; }

    private static final Logger log = LoggerFactory.getLogger(AiAgentService.class);

    static final String DEFAULT_API_URL = "http://192.168.31.228:20128/v1/chat/completions";
    static final String DEFAULT_MODEL = "priority-fallback";
    static final int DEFAULT_TIMEOUT_SECONDS = 60;

    private final HttpClient httpClient;
    private final int timeoutSeconds;
    private boolean forceSimulate;
    private SaasConfigRepository configRepo;

    public AiAgentService() {
        this(DEFAULT_TIMEOUT_SECONDS);
    }

    AiAgentService(int timeoutSeconds) {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(timeoutSeconds, 30)))
                .build();
        this.timeoutSeconds = timeoutSeconds;
    }

    @Autowired(required = false)
    public void setConfigRepo(SaasConfigRepository repo) { this.configRepo = repo; }

    void setForceSimulate(boolean force) { this.forceSimulate = force; }

    public AgentResult call(String agentType, String userInput, long maxTokens) {
        if (forceSimulate) {
            return simulateResult(agentType, userInput);
        }
        String systemPrompt = buildSystemPrompt(agentType);
        String apiUrl = getApiUrl();
        String model = getModel();
        String apiKey = getApiKey();
        // ── 未配置门禁（2026-11-05，规矩：没配置不许直接调用模型网关）──
        // 旧行为：key 为空时若 URL 也是默认值，则用占位 key "omniroute" 静默直连 192.168.31.228
        // （dev 时期遗留）。生产库无配置时应明确报错，而不是拿着占位 key 去打一个大概率不通的地址。
        // api_url / api_key 任一未配置（DB 与环境变量都取不到）→ 直接拒绝，不回落硬编码默认值。
        if (apiUrl == null || apiUrl.isBlank() || apiKey == null || apiKey.isBlank()) {
            log.warn("[AiAgent] 拒绝调用：模型网关未配置（api_url 或 api_key 缺失），agentType={}", agentType);
            return new AgentResult(false, null, 0,
                    "AI 调用未配置：请在 SaaS 后台「AI配置」填写 ai.api_url 与 ai.api_key（未配置禁止直接调用模型网关）");
        }

        try {
            String body = String.format("""
                {
                    "model": "%s",
                    "messages": [
                        {"role": "system", "content": "%s"},
                        {"role": "user", "content": "%s"}
                    ],
                    "max_tokens": %d,
                    "temperature": 0.7,
                    "stream": false
                }
                """, model,
                systemPrompt.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n"),
                userInput.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n"),
                maxTokens);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                String content = extractContent(response.body());
                long actualTokens = extractTokens(response.body());
                return new AgentResult(true, content, actualTokens, null);
            }
            log.warn("AI API returned status {}: {}", response.statusCode(), response.body());
            return new AgentResult(false, null, 0,
                    "AI API HTTP " + response.statusCode() + ": " + abbrev(response.body(), 200));
        } catch (Exception e) {
            log.error("AI API call failed for agent {}", agentType, e);
            return new AgentResult(false, null, 0, "AI API call failed: " + e.getMessage());
        }
    }

    private static String abbrev(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    private String buildSystemPrompt(String agentType) {
        return switch (agentType) {
            case "PRODUCT" -> """
                你是眼镜行业商品专家。根据用户提供的镜架/镜片信息，生成专业的商品详情描述。用JSON格式返回: {"title":"商品标题","description":"商品描述","features":["卖点1","卖点2"],"targetUsers":"适用人群","style":"搭配建议"}""";
            case "CONTENT" -> """
                你是眼镜行业内容营销专家。根据用户输入的主题，生成一篇300-500字的种草文章。用JSON格式返回: {"title":"标题","content":"正文","tags":["标签1","标签2"]}""";
            case "VIDEO" -> """
                你是短视频创作专家。根据产品信息生成15-60秒种草视频脚本。用JSON格式返回: {"title":"视频标题","script":"口播文案","scenes":["场景1","场景2"],"hashtags":["#标签1","#标签2"]}""";
            case "MARKETING" -> """
                你是营销推广专家。根据促销需求生成活动方案。用JSON格式返回: {"campaignName":"活动名称","strategy":"策略","channels":["渠道1"],"estimatedROI":"预估效果"}""";
            case "DATA" -> """
                你是数据分析专家。根据经营数据给出分析洞察。用JSON格式返回: {"summary":"概览","insights":["洞察1"],"recommendation":"建议"}""";
            case "ORDER_PARSE" -> "你是眼镜店开单助手，只输出严格JSON。近视度数用负数(如275度=-2.75)。";
            case "AFTERSALE" -> """
                你是售后服务专家。根据问题生成回复话术。用JSON格式返回: {"reply":"回复","solution":"方案","followup":"跟进"}""";
            default -> "你是专业商业助手，用JSON格式返回结果。";
        };
    }

    private String getApiKey() {
        if (configRepo != null) {
            try {
                SaasConfig cfg = configRepo.findByConfigKey("ai.api_key").orElse(null);
                if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                    return cfg.getConfigValue();
                }
            } catch (Exception ignored) {}
        }
        String key = System.getenv("OPENAI_API_KEY");
        if (key == null || key.isEmpty()) {
            key = System.getenv("AI_API_KEY");
        }
        return key;
    }

    private String getModel() {
        if (configRepo != null) {
            try {
                SaasConfig cfg = configRepo.findByConfigKey("ai.model").orElse(null);
                if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                    return cfg.getConfigValue();
                }
            } catch (Exception ignored) {}
        }
        String m = System.getenv("AI_MODEL");
        return (m != null && !m.isEmpty()) ? m : DEFAULT_MODEL;
    }

    /** 未配置时返回 null（门禁拦截），不再回落硬编码 dev 地址。 */
    private String getApiUrl() {
        if (configRepo != null) {
            try {
                SaasConfig cfg = configRepo.findByConfigKey("ai.api_url").orElse(null);
                if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                    return cfg.getConfigValue();
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private String extractContent(String responseBody) {
        try {
            int msgIdx = responseBody.indexOf("\"message\"");
            int searchFrom = (msgIdx > 0) ? msgIdx : 0;
            int start = indexOfContentKey(responseBody, searchFrom);
            if (start < 0 && msgIdx > 0) {
                start = indexOfContentKey(responseBody, 0);
            }
            if (start > 0) {
                int end = findContentEnd(responseBody, start);
                if (end > start) {
                    return responseBody.substring(start, end)
                            .replace("\\n", "\n").replace("\\\"", "\"")
                            .replace("\\/", "/");
                }
            }
        } catch (Exception ignored) {}
        return responseBody;
    }

    private static int indexOfContentKey(String body, int fromIdx) {
        int start = body.indexOf("\"content\":\"", fromIdx);
        return (start < 0) ? -1 : start + 11;
    }

    private static int findContentEnd(String body, int fromIdx) {
        int i = fromIdx;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (c == '\\') { i += 2; continue; }
            if (c == '"') { return i; }
            i++;
        }
        return -1;
    }

    private long extractTokens(String responseBody) {
        try {
            int start = responseBody.indexOf("\"total_tokens\":");
            if (start > 0) {
                start += 15;
                int end = responseBody.indexOf(",", start);
                if (end < 0) end = responseBody.indexOf("}", start);
                if (end > start) {
                    return Long.parseLong(responseBody.substring(start, end).trim());
                }
            }
        } catch (Exception ignored) {}
        return 1000L;
    }

    private AgentResult simulateResult(String agentType, String userInput) {
        String output = switch (agentType) {
            case "PRODUCT" -> """
                {"title":"LensCabin 720度系列轻量半框眼镜","description":"采用进口TR90记忆材质，仅重18g。防滑鼻托设计，舒适贴合。","features":["超轻18g","防蓝光可选","弹性记忆材质","多色可选"],"targetUsers":"25-45岁商务人士及学生","style":"建议搭配深色T恤或衬衫"}""";
            case "CONTENT" -> """
                {"title":"2025夏季眼镜搭配指南","content":"夏天来了，一副合适的眼镜不仅能保护眼睛，更是整体穿搭的点睛之笔...","tags":["眼镜搭配","夏季时尚"]}""";
            case "VIDEO" -> """
                {"title":"戴它出街回头率暴增！","script":"（开场）有没有一副眼镜，既能让你看清世界，又能让世界看清你的品味？","scenes":["模特戴镜出街","镜框细节特写","防蓝光测试对比"],"hashtags":["#眼镜推荐","#轻量镜框"]}""";
            case "MARKETING" -> """
                {"campaignName":"开学季配镜节","strategy":"学生套餐8折+免费验光+赠防雾镜布","channels":["门店海报","朋友圈广告"],"estimatedROI":"到店率提升25%"}""";
            case "DATA" -> """
                {"summary":"本月销售环比增长12%，镜架占比65%","insights":["防蓝光镜片需求增长40%","18-35岁群体占比提升"],"recommendation":"建议增加防蓝光产品线"}""";
            case "AFTERSALE" -> """
                {"reply":"非常抱歉给您带来不便，请携带眼镜到店，我们将免费为您调整并赠送清洁液。","solution":"到店免费调整+赠送清洁液","followup":"调整后3天电话回访确认满意度"}""";
            default -> "{\"message\":\"Agent " + agentType + " 已处理您的请求\"}";
        };
        return new AgentResult(true, output, 500L, null);
    }

    public static class AgentResult {
        private final boolean success;
        private final String content;
        private final long tokensUsed;
        private final String error;

        public AgentResult(boolean success, String content, long tokensUsed, String error) {
            this.success = success;
            this.content = content;
            this.tokensUsed = tokensUsed;
            this.error = error;
        }

        public boolean isSuccess() { return success; }
        public String getContent() { return content; }
        public long getTokensUsed() { return tokensUsed; }
        public String getError() { return error; }
    }
}