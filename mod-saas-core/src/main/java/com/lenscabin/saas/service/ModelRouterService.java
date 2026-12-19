package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.saas.ai.route.TextRetryPolicy;
import com.lenscabin.common.entity.AiCallLog;
import com.lenscabin.common.entity.QuotaConsumption;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.entity.StoreQuotaModel;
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
    // 注意：api_url / api_key 不设硬编码默认值——2026-11-05 门禁改造（规矩：没配置不许直接调用模型网关）。
    // 旧版库无配置时会静默用 lingdie.com:20128 + 占位 key "omniroute" 直连，已删除；
    // 现在未配置会在入口抛 AiNotConfiguredException 明确报错。
    private static final String DEFAULT_MODEL = "high-availability";
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    // 配置 key
    private static final String CONFIG_API_URL = "ai.omniroute.api_url";
    private static final String CONFIG_MODEL = "ai.omniroute.model";
    private static final String CONFIG_API_KEY = "ai.omniroute.api_key";
    private static final String CONFIG_TIMEOUT = "ai.omniroute.timeout";

    // 视觉通道配置（多模态：图片/PDF）。文本通道 ai.omniroute.* 可切到无视觉能力的模型
    // （如 deepseek），此时视觉通道必须保持有视觉能力的模型（如火山 doubao），否则上传
    // 图片/PDF 的数字员工任务会 100% 失败。视觉通道未配置时回落到文本通道（保持历史行为）。
    private static final String CONFIG_VISION_API_URL = "ai.omniroute.vision.api_url";
    private static final String CONFIG_VISION_MODEL = "ai.omniroute.vision.model";
    private static final String CONFIG_VISION_API_KEY = "ai.omniroute.vision.api_key";

    /**
     * 多模态图片地址的公网基址（坑 #197）。
     * 外部模型只接受 http(s)/base64，相对路径必须补全成公网可达地址；
     * 生产只有 lenscabin.com 一个入口，故默认值即生产域名，可用 SaasConfig 覆盖。
     */
    private static final String CONFIG_IMAGE_PUBLIC_BASE = "ai.image.public_base";
    private static final String DEFAULT_IMAGE_PUBLIC_BASE = "https://lenscabin.com";

    private final HttpClient httpClient;
    private final StoreQuotaModelRepository quotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    /**
     * 日志走独立事务写入（{@link AiCallLogWriter}），不再是直接 save。
     * 原因：本类方法是 {@code @Transactional}，调用失败会抛异常导致事务回滚，
     * 直接 save 的 FAILED 日志会被一起滚掉——「报错了但日志查不到」正是这么来的。
     */
    private final AiCallLogWriter aiCallLogWriter;
    private final SaasConfigRepository configRepo;
    /**
     * AI 积分（2026-11-30）：对外计费单位从 token 换成积分，按动作定价。
     * token 仍写 lc_quota_consumption / lc_ai_call_log 做内部成本核算，不对店主展示。
     */
    private final AiCreditService creditService;

    @Autowired
    public ModelRouterService(StoreQuotaModelRepository quotaRepo,
                               QuotaConsumptionRepository consumptionRepo,
                               AiCallLogWriter aiCallLogWriter,
                               SaasConfigRepository configRepo,
                               AiCreditService creditService) {
        this.quotaRepo = quotaRepo;
        this.consumptionRepo = consumptionRepo;
        this.aiCallLogWriter = aiCallLogWriter;
        this.configRepo = configRepo;
        this.creditService = creditService;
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

        // 未配置门禁：在预扣配额之前拦截（不产生任何额度变动）
        ensureAiConfigured();

        log.info("多模态调用: storeId={}, agentType={}, imageCount={}", storeId, agentType, imageUrls.size());

        // ── 坑 #197 定因修复（2026-11-04）──────────────────────────────
        // 生产实证：2026-11-03 19:23 那条 FAILED 的 errorMsg 是
        //   OmniRoute API HTTP 400: {"error":{"code":"InvalidParameter.UnsupportedInput",
        //   "message":"Only base64, http or https URLs are supported"}}
        // 即「相对路径原样透传」确实会被网关拒绝（/ai/upload 返回的是 /merchant/ai-files/...）。
        // 客户端本该自己拼域名（_app_v2/app.js 已拼 location.origin），但服务端不能依赖这一点：
        // 任何一端传相对路径，整条识别链路就必败。在唯一出口统一补全，成本最低、覆盖面最大。
        List<String> normalizedImageUrls = normalizeImageUrls(imageUrls);

        // 1. 预扣 AI 积分（按动作定价，原子 UPDATE；0 分的内部自测动作直接放行）
        int chargeCredits = creditService.creditsOf(agentType);
        boolean creditsCharged = false;
        if (chargeCredits > 0) {
            AiCreditService.ChargeResult cr = creditService.charge(storeId, agentType, "AI多模态调用 - " + agentType);
            if (!cr.ok) {
                throw new QuotaInsufficientException("AI积分不足，当前剩余 " + (cr.balance == null ? 0 : cr.balance)
                        + " 积分，本次需要 " + cr.credits + " 积分，请到「我的 → AI积分」购买");
            }
            creditsCharged = true;
        }

        long actualTokens = 0;
        boolean success = false;
        String errorMsg = null;
        String resultContent = null;

        try {
            OmniRouteResult r = callOmniRouteApiWithImages(systemPrompt, userInput, normalizedImageUrls, history, maxTokens);
            // ── 坑 #200（2026-11-04）：这行曾经缺失，导致多模态永远返回 null ──────────
            // 文本分支（本文件 chatCompletion 里）一直有 `resultContent = r.content;`，
            // 多模态分支漏了 ⇒ 模型明明调用成功（lc_ai_call_log 是 SUCCESS + cost>0），
            // 但 response_body 为空、上层 OrderAssistAgent 报「AI模型调用失败」。
            // 生产 11-03 那版是有这行的（javap 可证 getfield content），是 git 侧丢失。
            resultContent = r.content;
            long baseTokens = (r.usageTokens != null)
                    ? r.usageTokens
                    : estimateTokens(resultContent, userInput, systemPrompt);
            actualTokens = baseTokens + normalizedImageUrls.size() * 200;
            success = true;
        } catch (Exception e) {
            log.error("OmniRoute多模态API调用失败: agentType={}, storeId={}", agentType, storeId, e);
            errorMsg = e.getMessage();
        }

        // 3. 积分结算：按动作固定扣分，不再按 token 多退少补；
        //    失败必须全额退还（对标 WorkBuddy「生成失败不消耗积分」），token 只进流水做成本核算
        if (!success && creditsCharged) {
            creditService.refund(storeId, agentType, chargeCredits, "调用失败退还 - " + agentType);
        } else if (success && creditsCharged && actualTokens > 0) {
            // 扣费发生在调用前，那一刻还没有 token；这里把真实用量补回那条流水，
            // 否则 lc_ai_credit_log.tokens 永远是 0，成本只能反过来查 lc_ai_call_log
            creditService.fillTokens(storeId, agentType, actualTokens);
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
        callLog.setModelName(getVisionModel());
        callLog.setCallType("chat_multimodal_" + agentType);
        callLog.setCost(new java.math.BigDecimal(actualTokens));
        // 坑 #197 连带修复：原写法把 "images:N" 放在 systemPrompt 之后，而这里只截前 500 字，
        // 而 systemPrompt 本身就有 503 字 ⇒ 计数永远被截掉，日志里看不出「这次到底带没带图」。
        // 上一轮排查正是缺了这条信息，才把「相对路径 400」误判成「网关不支持视觉」。计数必须放最前。
        callLog.setRequestBody(abbrev("images:" + normalizedImageUrls.size()
                + " | " + systemPrompt + " | " + userInput, 500));
        callLog.setResponseBody(abbrev(resultContent != null ? resultContent : errorMsg, 500));
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
        callLog.setCreatedAt(LocalDateTime.now());
        // 独立事务写日志：失败日志不能被主事务回滚掉，但写日志失败也绝不能拖垮业务
        try {
            aiCallLogWriter.saveIndependent(callLog);
        } catch (Exception logEx) {
            log.error("[ModelRouter] AI调用日志独立事务写入失败(不影响业务) callType={}",
                    callLog.getCallType(), logEx);
        }

        if (!success) {
            throw new ModelCallException("模型调用失败: " + errorMsg);
        }

        return resultContent;
    }

    /**
     * 多模态识别（<b>不扣 AI 积分</b>）：给「没有门店主体、也没有积分账户」的端用。
     *
     * <p>当前唯一调用方是加工厂端拍单识别 —— 加工厂是独立账号体系，没有 storeId，
     * 走 {@link #chatCompletionWithImages} 会在 charge(storeId) 处炸掉，或者更糟：
     * 拿某个门店的额度替加工厂付费。所以单独开一个无配额入口，只记录调用日志便于排查。</p>
     *
     * <p>日志 siteId 记 0 并带 factoryOcr 标记：这条消耗不属于任何门店，不能混进门店成本。</p>
     */
    public String chatCompletionWithImagesNoQuota(String systemPrompt, String userInput,
                                                  List<String> imageUrls, int maxTokens) {
        if (imageUrls == null || imageUrls.isEmpty()) {
            throw new ModelCallException("没有收到图片");
        }
        ensureAiConfigured();
        List<String> urls = normalizeImageUrls(imageUrls);

        AiCallLog callLog = new AiCallLog();
        callLog.setSiteId(0L);
        callLog.setModelName(getVisionModel());
        callLog.setCallType("chat_multimodal_factory_ocr");
        callLog.setCost(java.math.BigDecimal.ZERO);
        callLog.setRequestBody(abbrev("images:" + urls.size() + " | " + systemPrompt
                + " | " + userInput, 500));
        callLog.setCreatedAt(LocalDateTime.now());

        try {
            OmniRouteResult r = callOmniRouteApiWithImages(systemPrompt, userInput, urls, null, maxTokens);
            callLog.setResponseBody(abbrev(r.content, 500));
            callLog.setStatus("SUCCESS");
            log.info("多模态识别(无配额)成功: imageCount={}", urls.size());
            return r.content;
        } catch (Exception e) {
            callLog.setStatus("FAILED");
            callLog.setResponseBody(abbrev(e.getMessage(), 500));
            log.error("多模态识别(无配额)失败: imageCount={}", urls.size(), e);
            throw new ModelCallException("模型调用失败: " + e.getMessage());
        } finally {
            try {
                aiCallLogWriter.saveIndependent(callLog);
            } catch (Exception logEx) {
                log.error("[ModelRouter] 无配额识别日志写入失败(不影响业务)", logEx);
            }
        }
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
     * 对话补全（带配额扣费 + 业务归因）—— 只返回回复文本，签名与行为保持不变。
     *
     * mod-merchant / mod-ai-agent / 多模态空图分支等第三方调用方零改动。
     * 真正的预扣/实扣/流水/日志都在 {@link #doChatCompletion} 里，本方法与
     * {@link #chatCompletionDetailed} 共用同一份实现，不会重复扣费。
     * 需要「本次真实计费 token 数」的调用方（数字员工引擎的熔断预算）请改用
     * {@link #chatCompletionDetailed}。
     */
    @Transactional
    public String chatCompletion(Long storeId, String agentType, String systemPrompt,
                                  String userInput, List<ChatMessage> history, int maxTokens,
                                  Long refId) {
        return doChatCompletion(storeId, agentType, systemPrompt, userInput, history, maxTokens, refId)
                .content();
    }

    /**
     * 对话补全（详细结果）：回复文本 + 本次真实计费 token 数。
     *
     * ── 为什么要有这个入口（熔断预算与真实计费同源）────────────────────
     * 旧版 AgentEngine 只按「输出字符数 / 4」估算 token 去扣熔断预算，而真实扣费取网关
     * usage 的 prompt_tokens + completion_tokens + reasoning_tokens，即本文件写进
     * QuotaConsumption.modelTokens / AiCallLog.cost 的那个 actualTokens。生产实测两者差
     * 13.6 倍与 80 倍，导致 30000 的 token 熔断形同虚设、AgentTrace.totalTokens 是假值。
     *
     * 这里把「那次扣费实际用的同一个 long」随文本一起返回，跨线程传对象（不用 ThreadLocal），
     * 让引擎的 budget.charge / step.tokens 与扣费、流水、日志严格同源。网关未返回 usage 时，
     * actualTokens 已按 {@link #resolveActualTokens} 回退到与扣费完全同口径的字符估算，
     * 调用方无需、也不许再自行估一次。
     *
     * @return 文本 + 本次真实计费 token 数（不重复扣费、不二次估算）
     */
    @Transactional
    public ChatResult chatCompletionDetailed(Long storeId, String agentType, String systemPrompt,
                                             String userInput, List<ChatMessage> history, int maxTokens,
                                             Long refId) {
        return doChatCompletion(storeId, agentType, systemPrompt, userInput, history, maxTokens, refId);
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
     * 计费/流水/日志主逻辑（唯一实现）：两个 public 入口共用，禁止复制出第二份。
     * protected 是为了让纯 JUnit 桩能替换掉「要连库的那段」，从而在不启 Spring 上下文的前提下
     * 验证 public 入口的签名与返回值；生产里只有本类自己调用它。
     *
     * @param refId  业务关联ID（数字员工任务传 lc_agent_task.id）；无则传 null
     */
    protected ChatResult doChatCompletion(Long storeId, String agentType, String systemPrompt,
                                  String userInput,                                   List<ChatMessage> history, int maxTokens,
                                  Long refId) {
        // 未配置门禁（2026-11-05）：在预扣配额之前拦截，未配置不许直接调用模型网关
        ensureAiConfigured();

        // 1. 预扣 AI 积分（按动作定价，原子 UPDATE；0 分的内部自测动作直接放行）
        int chargeCredits = creditService.creditsOf(agentType);
        boolean creditsCharged = false;
        if (chargeCredits > 0) {
            AiCreditService.ChargeResult cr = creditService.charge(storeId, agentType, "AI调用 - " + agentType);
            if (!cr.ok) {
                // 影响 0 行 = 积分不足（或并发下被别的调用抢先扣完）——必须拒绝，不许放行
                throw new QuotaInsufficientException("AI积分不足，当前剩余 " + (cr.balance == null ? 0 : cr.balance)
                        + " 积分，本次需要 " + cr.credits + " 积分，请到「我的 → AI积分」购买");
            }
            creditsCharged = true;
        }

        long actualTokens = 0;
        boolean success = false;
        String errorMsg = null;
        String resultContent = null;

        try {
            // 2. 调用 OmniRoute API
            OmniRouteResult r = callOmniRouteApi(systemPrompt, userInput, history, maxTokens);
            resultContent = r.content;
            actualTokens = resolveActualTokens(r.usageTokens, resultContent, userInput, systemPrompt);
            success = true;
        } catch (Exception e) {
            log.error("OmniRoute API调用失败: agentType={}, storeId={}", agentType, storeId, e);
            errorMsg = e.getMessage();
        }

        // 3. 积分结算：按动作固定扣分，不再按 token 多退少补；
        //    失败必须全额退还（对标 WorkBuddy「生成失败不消耗积分」），token 只进流水做成本核算
        if (!success && creditsCharged) {
            creditService.refund(storeId, agentType, chargeCredits, "调用失败退还 - " + agentType);
        } else if (success && creditsCharged && actualTokens > 0) {
            // 扣费发生在调用前，那一刻还没有 token；这里把真实用量补回那条流水，
            // 否则 lc_ai_credit_log.tokens 永远是 0，成本只能反过来查 lc_ai_call_log
            creditService.fillTokens(storeId, agentType, actualTokens);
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
        // 独立事务写日志：失败日志不能被主事务回滚掉，但写日志失败也绝不能拖垮业务
        try {
            aiCallLogWriter.saveIndependent(callLog);
        } catch (Exception logEx) {
            log.error("[ModelRouter] AI调用日志独立事务写入失败(不影响业务) callType={}",
                    callLog.getCallType(), logEx);
        }

        if (!success) {
            throw new ModelCallException("模型调用失败: " + errorMsg);
        }

        return new ChatResult(resultContent, actualTokens);
    }

    /**
     * 对话补全（简化版，无配额扣费，用于系统内部调用）
     */
    public String chatCompletionNoQuota(String systemPrompt, String userInput,
                                          List<ChatMessage> history, int maxTokens) throws Exception {
        // 未配置门禁（2026-11-05）：系统内部调用同样不许在未配置时直连网关
        ensureAiConfigured();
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
        String requestBody = buildRequestBody(getModel(), messages, maxTokens);
        log.info("OmniRoute请求: url={}, model={}, bodySize={}bytes",
                getApiUrl(), getModel(), requestBody.length());

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(getApiUrl()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + getApiKey())
                .timeout(Duration.ofSeconds(getTimeout()))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        // ── 重试策略（2026-11-04 从生产包取回，此前 git 丢失）──────────────────
        // 默认（开关关）保持老行为：最多 5 次，指数退避 2/4/8/16s。
        // 开关 `ai.omniroute.retry.classified.enabled` 打开后改为「按错误类别决定」：
        // 只有 429/5xx/超时重试 2 次，欠费、401、404、未知错误一律快速失败。
        // 为什么不是直接改掉老行为：重试次数变少会改变线上失败响应的时间分布，
        // 属于影响面较大且难以回滚的变更，必须先用配置灰度观测。
        Exception lastException = null;
        boolean classifiedRetry = retryFlagEnabled(
                getConfigValue("ai.omniroute.retry.classified.enabled", "false"));
        int maxAttempts = classifiedRetry ? 3 : 5;
        Integer lastStatus = null;
        int attempt = 1;
        while (attempt <= maxAttempts) {
            lastStatus = null;
            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                lastStatus = response.statusCode();

                if (lastStatus == 200) {
                    log.info("OmniRoute API调用成功, attempt={}", attempt);
                    return parseResponse(response.body());
                }
                log.error("OmniRoute API返回错误: attempt={}, status={}, body={}",
                        attempt, lastStatus, abbrev(response.body(), 200));
                throw new RuntimeException("OmniRoute API HTTP " + lastStatus + ": "
                        + abbrev(response.body(), 200));
            } catch (Exception e) {
                lastException = e;
                log.warn("OmniRoute API调用失败(attempt={}/{}): {}", attempt, maxAttempts, e.getMessage());

                if (!classifiedRetry) {
                    if (attempt < maxAttempts) {
                        long waitMs = legacyBackoffMs(attempt);
                        log.info("等待{}ms后重试...", waitMs);
                        Thread.sleep(waitMs);
                    }
                } else {
                    TryonErrorClassifier.Kind kind = TryonErrorClassifier.classify(lastStatus, e, e.getMessage());
                    TextRetryPolicy.RetryDecision decision = TextRetryPolicy.decide(kind, attempt);
                    if (!decision.retry()) {
                        log.info("[分类重试] 放弃重试 kind={}, attempt={}, reason={}",
                                kind, attempt, decision.reason());
                        break;
                    }
                    log.info("[分类重试] kind={}, attempt={}, waitMs={}, reason={}",
                            kind, attempt, decision.backoffMs(), decision.reason());
                    Thread.sleep(decision.backoffMs());
                }
                attempt++;
                continue;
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

        String requestBody = buildRequestBody(getVisionModel(), messages, maxTokens);

        log.info("多模态请求体(视觉通道): url={}, model={}, {}", getVisionApiUrl(), getVisionModel(), abbrev(requestBody, 300));
        if (!imageUrls.isEmpty()) {
            // 只印第一条地址的头部：既能确认是 http(s)/data 还是漏网的相对路径，又不刷爆日志
            log.info("多模态图片地址: count={}, first={}", imageUrls.size(), abbrev(imageUrls.get(0), 120));
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(getVisionApiUrl()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + getVisionApiKey())
                .timeout(Duration.ofSeconds(getTimeout()))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        // 响应日志（2026-11-04 从生产包取回）：排查「SUCCESS 但正文为空」时必须看得到
        // status 与 body 长度，否则只能靠猜。
        log.info("多模态响应: status={}, len={}, body={}",
                response.statusCode(),
                response.body() == null ? 0 : response.body().length(),
                abbrev(response.body(), 240));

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
     * @param modelName 本次实际使用的模型名（文本通道传文本模型，视觉通道传视觉模型），
     *                  用于正确拼接「doubao-seed 必须关思考」等模型专属字段。
     */
    private String buildRequestBody(String modelName, List<ChatMessage> messages, int maxTokens) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("{\"model\":\"").append(escapeJson(modelName)).append("\",");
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
            // ── 火山方舟推理模型必须显式关思考（2026-11-04 从生产包取回，此前 git 丢失）──
            // doubao-seed 系列默认带 thinking，实测单次调用 reasoning_tokens 2137~3592，
            // 两个后果：① 门店开单要等 30s+；② 预扣的 max_tokens 被思考吃光，正文可能空返回。
            // 关掉后同一张验光单 8.5s 出结果、读数一致（生产实测）。
            // 只对 doubao-seed 前缀生效：其他模型（如 MiniMax）不认识该字段，带上会被拒。
            // 大小写不敏感：智云中转的模型名是 "Doubao-Seed-2.0-lite"（大写 D/S），同样带 thinking，
            // 不加 disabled 会白烧推理 token（实测单次多 ~800）。2026-11-10 智云切换时修正。
            if (modelName != null && modelName.toLowerCase().startsWith("doubao-seed")) {
                sb.append("\"thinking\":{\"type\":\"disabled\"},");
            }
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
     * 本次真实计费 token 数的唯一判定点：网关返回 usage 就用 usage（prompt + completion +
     * reasoning），没返回就回退到与计费同源的字符估算。
     *
     * <p>预扣多退少补、QuotaConsumption.modelTokens、AiCallLog.cost，以及对外暴露给引擎的
     * {@link ChatResult#tokens()} 全部取这个返回值 —— 这是「熔断预算与真实计费同源」的关键，
     * 不许任何调用方另起一套估算。抽成 public static 纯函数是为了能被跨包单测直接按住
     * （usage 缺失时不许返回 0 / 负数 / 抛异常）。
     */
    public static long resolveActualTokens(Long usageTokens, String content,
                                           String userInput, String systemPrompt) {
        return usageTokens != null
                ? usageTokens
                : estimateTokens(content, userInput, systemPrompt);
    }

    /**
     * 估算 token 数（简化估算：字符数/4）
     * 算法保持不变；仅改为 static，好让 {@link #resolveActualTokens} 复用（不依赖任何实例状态）。
     */
    private static long estimateTokens(String result, String input, String systemPrompt) {
        int totalChars = 0;
        if (result != null) totalChars += result.length();
        if (input != null) totalChars += input.length();
        if (systemPrompt != null) totalChars += systemPrompt.length();
        return Math.max(1, totalChars / 4);
    }

    // ========== 配置读取 ==========

    /** 读原始配置值：DB 无值返回 null，不回落任何默认（门禁判据用）。 */
    protected String rawConfig(String key) {
        if (configRepo != null) {
            try {
                SaasConfig cfg = configRepo.findByConfigKey(key).orElse(null);
                if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                    return cfg.getConfigValue();
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * 未配置门禁（2026-11-05）：api_url 或 api_key 任一未在库中配置 → 抛 {@link AiNotConfiguredException}，
     * 禁止带着硬编码/占位值直接调用模型网关。必须在预扣配额之前调用（不产生任何额度变动）。
     */
    private void ensureAiConfigured() {
        if (rawConfig(CONFIG_API_URL) == null || rawConfig(CONFIG_API_KEY) == null) {
            log.error("[ModelRouter] 拒绝调用：模型网关未配置（ai.omniroute.api_url 或 ai.omniroute.api_key 缺失）");
            throw new AiNotConfiguredException("AI 模型调用未配置：请在 SaaS 后台「AI配置」填写 "
                    + CONFIG_API_URL + " 与 " + CONFIG_API_KEY + "（未配置禁止直接调用模型网关）");
        }
    }

    protected String getApiUrl() {
        return rawConfig(CONFIG_API_URL);
    }

    protected String getModel() {
        return rawConfig(CONFIG_MODEL) != null ? rawConfig(CONFIG_MODEL) : DEFAULT_MODEL;
    }

    protected String getApiKey() {
        return rawConfig(CONFIG_API_KEY);
    }

    // ── 视觉通道（图片/PDF 多模态专用，与文本通道隔离）──────────────────
    // 文本通道切到无视觉模型（如 deepseek）时，视觉通道回落到文本通道配置（未单独配置时），
    // 保证视觉请求始终走有视觉能力的模型（如火山 doubao），不会因文本换模型而 100% 失败。
    protected String getVisionApiUrl() {
        String v = rawConfig(CONFIG_VISION_API_URL);
        return v != null ? v : getApiUrl();
    }

    protected String getVisionModel() {
        String v = rawConfig(CONFIG_VISION_MODEL);
        return v != null ? v : getModel();
    }

    protected String getVisionApiKey() {
        String v = rawConfig(CONFIG_VISION_API_KEY);
        return v != null ? v : getApiKey();
    }

    private int getTimeout() {
        String val = getConfigValue(CONFIG_TIMEOUT, String.valueOf(DEFAULT_TIMEOUT_SECONDS));
        try {
            return Integer.parseInt(val);
        } catch (Exception e) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
    }

    /**
     * 布尔配置判定。配置值写成 1/on/yes 也算开——运维手填配置时格式并不统一，
     * 只认 "true" 会让开关在线上「填了但不生效」，那种问题排查起来极费时间。
     */
    static boolean retryFlagEnabled(String raw) {
        if (raw == null) {
            return false;
        }
        String v = raw.trim().toLowerCase();
        return v.equals("true") || v.equals("1") || v.equals("on") || v.equals("yes");
    }

    /** 老版重试退避：2^attempt 秒（2s, 4s, 8s, 16s）。开关关闭时沿用，保持线上行为不变。 */
    static long legacyBackoffMs(int attempt) {
        return (long) Math.pow(2, attempt) * 1000L;
    }

    private String getConfigValue(String key, String defaultValue) {
        String v = rawConfig(key);
        return v != null ? v : defaultValue;
    }

    /**
     * 图片地址规范化（坑 #197，2026-11-04）。
     *
     * <p>外部模型/网关只接受三种 {@code image_url.url}：{@code http(s)://}、{@code data:base64}、
     * 或纯 base64；其余（尤其是 {@code /merchant/ai-files/...} 这种站点相对路径）会被直接 400：
     * {@code InvalidParameter.UnsupportedInput: Only base64, http or https URLs are supported}。</p>
     *
     * <p>这里只补全相对路径，其它形态原样放过——不做 dataURL 转换：
     * 10-21 实测把图片转 base64 塞进 draft 的 {@code prescription_image}（varchar 500）
     * 会把列撑爆导致 DRAFT_SAVE_FAILED，那条路已判定为不可用。</p>
     */
    private List<String> normalizeImageUrls(List<String> imageUrls) {
        List<String> out = new ArrayList<>();
        if (imageUrls == null || imageUrls.isEmpty()) {
            return out;
        }
        String base = getImagePublicBase();
        for (String raw : imageUrls) {
            String u = raw == null ? "" : raw.trim();
            if (u.isEmpty()) {
                continue;   // 空串会让网关报 400，直接丢掉而不是原样发出去
            }
            if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("data:")) {
                out.add(u);
            } else if (u.startsWith("/")) {
                out.add(base + u);
                log.info("[ModelRouter] 图片相对路径已补全为公网地址: {} -> {}/…", abbrev(u, 60), base);
            } else {
                out.add(u);   // 纯 base64 等未知形态：不猜，交给网关判定
            }
        }
        return out;
    }

    /** 图片公网基址，去掉结尾斜杠；默认生产域名，可用 SaasConfig 的 ai.image.public_base 覆盖 */
    private String getImagePublicBase() {
        String v = getConfigValue(CONFIG_IMAGE_PUBLIC_BASE, DEFAULT_IMAGE_PUBLIC_BASE);
        v = v == null ? "" : v.trim();
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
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

    /** AI 网关未配置（api_url / api_key 缺失）：拒绝调用，不回落硬编码默认值。 */
    public static class AiNotConfiguredException extends RuntimeException {
        public AiNotConfiguredException(String message) {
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
     * 一次对话补全对外暴露的结果：回复文本 + 本次真实计费 token 数。
     *
     * <p>tokens 与 {@code QuotaConsumption.modelTokens} / {@code AiCallLog.cost} 写的是同一个
     * long（网关 usage，缺失时为同口径字符估算），引擎用它扣熔断预算、写 AgentTrace，
     * 不再按输出字符数另估一套。用 record 而非 ThreadLocal：模型调用在线程池子线程里完成，
     * 结果对象本身就是最可靠的跨线程载体。
     */
    public record ChatResult(String content, long tokens) {}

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
