package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.QuotaConsumption;
import com.lenscabin.common.entity.StoreQuotaTryon;
import com.lenscabin.common.entity.VolcAccount;
import com.lenscabin.common.repository.QuotaConsumptionRepository;
import com.lenscabin.common.repository.StoreQuotaTryonRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.UUID;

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

    // 智云（TokenHub 聚合）图像生成配置：OpenAI Images 兼容，模型 Doubao-seedream-4.5
    private static final String ZY_API_URL = "https://aigw.telecomjs.com/v1/images/generations";
    private static final String ZY_MODEL = "Doubao-seedream-4.5";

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

    // 智云聚合图像模式（默认供应商切换为 model_seller 时注入）
    private String zyApiKey = "";
    private String zyModel = ZY_MODEL;

    // 轮询配置
    private static final int POLL_INTERVAL_MS = 2000;
    private static final int POLL_MAX_ATTEMPTS = 30;

    private final HttpClient httpClient;
    private final StoreQuotaTryonRepository storeQuotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private VolcAccountService volcAccountService;
    /** P1.2-S-b：试戴主备治理协调层（可选装配；缺失时行为与改造前完全一致）。 */
    private TryonRouteService tryonRouteService;
    /** S2 §6：智云候选梯队（可选装配；空表时行为与单模型路径完全一致）。 */
    private TryonCandidateLadder tryonCandidateLadder;

    // 自动切换配置
    private static final double BALANCE_THRESHOLD = 5.0; // 余额阈值（元），低于此值自动切换
    private static final int MAX_SWITCH_RETRIES = 3; // 最大切换重试次数

    public HuoshanTryonService(StoreQuotaTryonRepository storeQuotaRepo,
                               QuotaConsumptionRepository consumptionRepo) {
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
        this.storeQuotaRepo = storeQuotaRepo;
        this.consumptionRepo = consumptionRepo;
    }

    /**
     * 设置VolcAccountService（用于自动切换账号）
     */
    public void setVolcAccountService(VolcAccountService volcAccountService) {
        this.volcAccountService = volcAccountService;
    }

    /**
     * P1.2-S-b：注入主备治理协调层（可选）。用 setter 注入而非构造参数，避免与
     * {@code HuoshanConfigLoader} 形成装配顺序耦合；缺失时所有治理分支短路，行为等价改造前。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTryonRouteService(TryonRouteService tryonRouteService) {
        this.tryonRouteService = tryonRouteService;
    }

    /**
     * S2 §6：注入候选梯队读取器（可选）。空表/异常时试戴链回落单模型路径，默认零行为变化。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTryonCandidateLadder(TryonCandidateLadder tryonCandidateLadder) {
        this.tryonCandidateLadder = tryonCandidateLadder;
    }

    /**
     * P1.2-S-b：备块可用性门禁 —— 配置开关 {@code volc.tryon.ark.enabled} 打开 <b>且</b> ARK key 非空。
     *
     * <p>任一不满足即视为「无可用备块」：Governor 只累计计数与事件，不切备（灰度 G1，S3 §3.2/§6.1）。
     * 这条门禁保证「没有真实备块凭证时绝不会把线上流量打到备」。</p>
     *
     * <p>public 供只读状态接口复用，避免面板另写一份判定导致口径分叉。</p>
     */
    public boolean isStandbyBlockUsable() {
        if (tryonRouteService == null || !tryonRouteService.isStandbyBlockEnabled()) {
            return false;
        }
        return arkApiKey != null && !arkApiKey.isBlank();
    }

    /**
     * 检查当前账号余额并自动切换（如果余额不足）
     * @return true=当前账号有余额或切换成功, false=所有账号余额都不足
     */
    private boolean checkAndSwitchAccountIfNeeded() {
        if (volcAccountService == null) {
            return true; // 未配置自动切换服务时，不检查
        }

        try {
            // 获取当前激活账号
            var activeAccountOpt = volcAccountService.findActiveAccount();
            if (activeAccountOpt.isEmpty()) {
                return true; // 没有激活账号时，不检查
            }

            var activeAccount = activeAccountOpt.get();
            String balance = activeAccount.getBalance();

            // 如果余额为空或"--"，先刷新余额
            if (balance == null || balance.equals("--")) {
                try {
                    activeAccount = volcAccountService.refreshBalance(activeAccount.getId());
                    balance = activeAccount.getBalance();
                } catch (Exception e) {
                    log.warn("刷新账号余额失败: {}", e.getMessage());
                    return true; // 刷新失败时，不切换，继续使用当前账号
                }
            }

            // 检查余额是否低于阈值
            if (balance != null && !balance.equals("--")) {
                try {
                    // 移除可能的单位符号，转换为数字
                    String balanceNum = balance.replace("¥", "").replace("元", "").replace("K", "").replace("M", "").replace("次", "").trim();
                    double balanceValue = Double.parseDouble(balanceNum);
                    if (balanceValue >= BALANCE_THRESHOLD) {
                        return true; // 余额充足，不需要切换
                    }
                } catch (NumberFormatException e) {
                    log.warn("解析余额失败: {}", balance);
                    return true; // 解析失败时，不切换，继续使用当前账号
                }
            }

            // 余额无法确定（"--"或null，通常是因为火山余额查询接口暂不可用）时，
            // 不能据此判定余额不足，应放行调用（真实余额不足时火山API会返回错误，届时再提示）
            if (balance == null || balance.equals("--")) {
                log.warn("当前账号余额无法确定({})，跳过余额检查，继续使用当前账号: name={}", balance, activeAccount.getAccountName());
                return true;
            }

            // 到这里说明余额是数字且低于阈值，才尝试切换到另一个有余额的账号
            log.info("当前账号余额不足，尝试自动切换账号: balance={}", balance);
            return switchToAvailableAccount();

        } catch (Exception e) {
            log.error("检查并切换账号失败", e);
            return true; // 检查失败时，不切换，继续使用当前账号
        }
    }

    /**
     * 切换到另一个有余额的账号
     * @return true=切换成功, false=没有可用账号
     */
    private boolean switchToAvailableAccount() {
        if (volcAccountService == null) {
            return false;
        }

        try {
            var allAccounts = volcAccountService.findAll();
            var activeAccountOpt = volcAccountService.findActiveAccount();
            Long activeAccountId = activeAccountOpt.map(VolcAccount::getId).orElse(null);

            // 遍历所有账号，找到第一个有余额的账号
            for (var account : allAccounts) {
                // 跳过当前激活账号和禁用账号
                if (account.getId().equals(activeAccountId) || !"ACTIVE".equals(account.getStatus())) {
                    continue;
                }

                // 刷新该账号的余额
                try {
                    var refreshedAccount = volcAccountService.refreshBalance(account.getId());
                    String balance = refreshedAccount.getBalance();

                    if (balance != null && !balance.equals("--")) {
                        try {
                            String balanceNum = balance.replace("¥", "").replace("元", "").replace("K", "").replace("M", "").replace("次", "").trim();
                            double balanceValue = Double.parseDouble(balanceNum);
                            if (balanceValue >= BALANCE_THRESHOLD) {
                                // 找到有余额的账号，切换到该账号
                                log.info("切换到有余额的账号: name={}, balance={}", refreshedAccount.getAccountName(), balance);
                                volcAccountService.switchAccount(refreshedAccount.getId());
                                return true;
                            }
                        } catch (NumberFormatException e) {
                            log.warn("解析余额失败: {}", balance);
                        }
                    }
                } catch (Exception e) {
                    log.warn("刷新账号余额失败: name={}, error={}", account.getAccountName(), e.getMessage());
                }
            }

            // 遍历所有账号后没有找到明确有余额的账号（可能是余额查询接口暂不可用），
            // 不能据此拦截，继续使用当前账号调用（真实余额不足由火山API返回错误）
            log.warn("没有找到明确有余额的账号（余额查询可能失败），继续使用当前账号");
            return true;

        } catch (Exception e) {
            log.error("切换到可用账号失败", e);
            return false;
        }
    }

    /**
     * 是否为真欠费 / 额度不足错误（阶段 1 口径拆分）：统一复用
     * {@link TryonErrorClassifier#isQuotaExhaustedText(String)}，仅识别欠费文案。
     * <p>刻意不再命中 {@code 429} / {@code rate limit}：限流属于可重试的临时错误，
     * 不触发火山同池换号、不向智云分支返回"请充值"误导文案（D5：欠费不跨块、不替付）；
     * 限流在观测层归类为 RATE_LIMIT_429，是否退避 / 降级留阶段 2。</p>
     */
    static boolean isBalanceInsufficientError(String errorMessage) {
        return TryonErrorClassifier.isQuotaExhaustedText(errorMessage);
    }

    /**
     * P1.2-S-b：上游失败只读观测。用统一 {@link TryonErrorClassifier} 记录错误类别
     * （欠费 / 限流 / 超时 / 5xx / 401 等），<b>不改变</b>既有换号、重试判定与返回值；
     * 旧判定逻辑保持原样，待协调层（coordinator + Governor）接线后再以治理决策替换。
     */
    private void observeUpstreamError(String stage, String message) {
        TryonErrorClassifier.Kind kind = TryonErrorClassifier.classify(null, null, message);
        log.warn("[AI试戴观测] stage={} kind={} degradable={} msg={}",
                stage, kind, TryonErrorClassifier.isDegradable(kind), message);
    }

    /**
     * 配置火山方舟 Ark Bearer Token 模式（优先于 CV AK/SK）
     */
    /**
     * 配置智云（TokenHub 聚合）图像模式（优先于火山 Ark/CV 模式）
     * @param apiKey 智云豆包（Doubao-seedream-4.5）密钥；传空则清除智云配置（切回火山）
     * @param model 智云图像模型 ID（默认 Doubao-seedream-4.5）
     */
    public void configureZy(String apiKey, String model) {
        if (apiKey != null && !apiKey.isBlank()) {
            this.zyApiKey = apiKey;
            this.zyModel = (model != null && !model.isBlank()) ? model : ZY_MODEL;
            log.info("HuoshanTryonService ZY(智云聚合) mode configured (model={}, keyLength={})", this.zyModel, apiKey.length());
        } else {
            this.zyApiKey = "";
            this.zyModel = ZY_MODEL;
            log.info("HuoshanTryonService ZY(智云聚合) mode cleared (switch back to Volc)");
        }
    }

    public void configureArk(String arkKey, String model) {
        // 只有当 arkKey 不为空时才更新，避免被空值重置
        if (arkKey != null && !arkKey.isBlank()) {
            this.arkApiKey = arkKey;
            log.info("HuoshanTryonService ARK mode configured (model={}, keyLength={})", this.arkModel, arkKey.length());
        } else {
            log.warn("HuoshanTryonService configureArk called with empty key, keeping current config (currentKeyLength={})", this.arkApiKey != null ? this.arkApiKey.length() : 0);
        }
        if (model != null && !model.isBlank()) this.arkModel = model;
    }

    public void configure(String ak, String sk, String rg) {
        // 只有当 ak 和 sk 不为空时才更新，避免被空值重置
        if (ak != null && !ak.isBlank() && sk != null && !sk.isBlank()) {
            this.accessKey = ak; this.secretKey = sk;
            this.region = rg != null ? rg : "cn-north-1";
            log.info("HuoshanTryonService CV mode configured (region={})", this.region);
        } else {
            log.warn("HuoshanTryonService configure called with empty keys, keeping current config");
        }
    }

    public boolean isConfigured() {
        if (zyApiKey != null && !zyApiKey.isBlank()) return true;
        if (arkApiKey != null && !arkApiKey.isBlank()) return true;
        return accessKey != null && !accessKey.isBlank() && secretKey != null && !secretKey.isBlank();
    }

    /**
     * 检查门店试戴额度是否充足
     * @return true=有额度, false=余额不足
     */
    public boolean checkStoreQuota(Long storeId) {
        if (storeId == null) return true; // 无门店ID时不限制（兼容旧逻辑）
        // balance 列可为 NULL（DDL 未加 NOT NULL），直接 getBalance() > 0 会拆箱 NPE 变成 500
        return storeQuotaRepo.findByStoreId(storeId)
                .map(q -> q.getBalance() != null && q.getBalance() > 0)
                .orElse(false);
    }

    /**
     * 获取门店试戴余额
     */
    public int getStoreTryonBalance(Long storeId) {
        if (storeId == null) return -1; // -1 表示不限制
        // balance 列可为 NULL，直接 unbox 成 int 会 NPE
        Long bal = storeQuotaRepo.readBalance(storeId);
        return bal == null ? 0 : bal.intValue();
    }

    /**
     * D2-A：试戴成功后原子扣减门店试戴次数。
     * @return true=扣减成功（已写消耗流水，可交付成功图）；
     *         false=扣减影响 0 行（余额不足或无额度行），调用方不得交付成功图、不得写成功流水；
     *         storeId 为 null 表示无门店不限制，直接放行（返回 true）。
     */
    // package-private：供同包单元测试直接验证 D2-A 扣账判定；非公开对外契约
    boolean chargeTryonQuota(Long storeId) {
        if (storeId == null) return true;

        // 原子扣减：WHERE 带余额门槛，影响 0 行 = 余额不足/无额度行；不得以扣不到仍放行
        Long b = storeQuotaRepo.readBalance(storeId);
        int cur = b == null ? 0 : b.intValue();
        int deducted = storeQuotaRepo.deductBalanceAtomic(storeId, 1);
        if (deducted == 0) {
            log.error("[AI试戴] D2-A 扣减0行：不交付成功图、不写消耗流水 storeId={} balance={}", storeId, cur);
            return false;
        }

        // 记录消耗流水
        QuotaConsumption qc = new QuotaConsumption();
        qc.setStoreId(storeId);
        qc.setQuotaType("TRYON");
        qc.setTryonCount(1);
        qc.setSource("STORE_TRYON");
        qc.setRemark("门店AI试戴消耗");
        consumptionRepo.save(qc);
        return true;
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
            // 未配置 API 时，尝试从数据库重新加载配置
            log.warn("Huoshan tryOn: API keys not configured, attempting to reload from database...");
            try {
                if (volcAccountService != null) {
                    volcAccountService.initActiveAccount();
                    log.info("Huoshan tryOn: reloaded config from database, isConfigured={}", isConfigured());
                }
            } catch (Exception e) {
                log.error("Huoshan tryOn: failed to reload config from database", e);
            }

            // 重新加载后再次检查
            if (!isConfigured()) {
                log.error("Huoshan tryOn aborted: API keys still not configured after reload");
                return new HuoshanResult(false, null, null, "AI试戴服务未配置，请联系管理员");
            }
        }

        // 火山默认时的候选梯队：按火山配置（huoshan.ark_api_key + 后台 volc 模型清单）逐模型降级。
        // 失败不改写原有单模型路径（下面 arkApiKey 分支），仅在其前多给一次多模型机会。
        if (isVolcDefault() && tryonCandidateLadder != null) {
            java.util.List<TryonCandidateLadder.Candidate> volcLadder = tryonCandidateLadder.usable();
            if (!volcLadder.isEmpty()) {
                HuoshanResult ladderResult = tryOnLadder(volcLadder, userPhotoBase64, frameImageUrl,
                        frameImageBase64, frameName, frameColor, frameMaterial, storeId);
                if (ladderResult != null) {
                    if (ladderResult.isSuccess()) {
                        return ladderResult;
                    }
                    if (ladderStepDecision(ladderResult.getError()) != StepDecision.NEXT) {
                        return ladderResult; // 门店额度不足 / 供应商欠费：回落也无益，直接返回
                    }
                }
                log.warn("[AI试戴梯队] 火山默认模式梯队未出图，回落单模型路径（arkModel={}）", arkModel);
            }
        }

        // 智云聚合模式优先（geo.provider.active=model_seller 时由 VolcAccountService 注入）
        if (zyApiKey != null && !zyApiKey.isBlank()) {
            // P1.2-S-b：Governor 接管选路。
            // 默认 tryon.standby.enabled=false → decide() 恒 PRIMARY，本段与改造前完全等价；
            // 只有显式打开治理开关、且备块（volc.tryon.ark.enabled + ARK key）可用时才可能走备。
            boolean standbyUsable = isStandbyBlockUsable();
            TryonRouteService.Decision decision = tryonRouteService != null
                    ? tryonRouteService.decide(standbyUsable) : null;

            if (decision != null && decision.role() == TryonRouteService.Role.STANDBY) {
                log.warn("[AI试戴治理] 选路=备块 reason={}（达阈后跨请求切备，单请求不横跳）", decision.reason());
                HuoshanResult standbyResult = tryOnArkWithRetry(userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId, 0);
                // 备结果只留痕，不更新主失败计数 / 主成功 streak（S3 §4 补充规则 1）
                tryonRouteService.onStandbyResult(standbyResult.isSuccess(), standbyResult.getError());
                return standbyResult;
            }

            // S2 §6：候选梯队非空时按序尝试（块内顺序调用，欠费即停）；空表回落单模型路径（默认零行为变化）
            java.util.List<TryonCandidateLadder.Candidate> ladder = tryonCandidateLadder != null
                    ? tryonCandidateLadder.usable() : java.util.List.of();
            HuoshanResult primaryResult;
            if (ladder.isEmpty()) {
                primaryResult = tryOnZyWithRetry(userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId, 0);
            } else {
                // 梯队可能因「与当前默认供应商不同家 / 缺供应商配置」而一个候选都跑不了 → null 表示回落单模型
                primaryResult = tryOnLadder(ladder, userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId);
                if (primaryResult == null) {
                    primaryResult = tryOnZyWithRetry(userPhotoBase64, frameImageUrl, frameImageBase64,
                            frameName, frameColor, frameMaterial, storeId, 0);
                }
            }
            if (tryonRouteService != null) {
                // 主结果回写：成功清零并累计 streak，失败按六类矩阵决定是否推进降级
                tryonRouteService.onPrimaryResult(primaryResult.isSuccess(), primaryResult.getError());
            }
            return primaryResult;
        }

        // 2. 检查当前账号余额并自动切换（如果余额不足）
        if (!checkAndSwitchAccountIfNeeded()) {
            log.error("所有火山账号余额都不足");
            return new HuoshanResult(false, null, null, "AI试戴服务余额不足，请联系管理员充值");
        }

        // Ark Bearer Token 模式（同步）优先
        if (arkApiKey != null && !arkApiKey.isBlank()) {
            return tryOnArkWithRetry(userPhotoBase64, frameImageUrl, frameImageBase64, frameName, frameColor, frameMaterial, storeId, 0);
        }

        try {
            // 3. 构建 prompt
            String prompt = buildPrompt(frameName, frameColor, frameMaterial);

            // 4. 构建提交任务请求体
            String submitBody = buildSubmitRequest(userPhotoBase64, prompt);
            String submitQuery = "Action=CVSync2AsyncSubmitTask&Version=" + API_VERSION;

            // 5. 签名并提交任务
            String submitResp = signedRequest(submitQuery, submitBody);
            if (submitResp == null) {
                log.error("Huoshan tryOn submit returned empty response");
                return new HuoshanResult(false, null, null, "试戴服务请求失败，请重试");
            }

            JsonNode submitRoot = JSON.readTree(submitResp);
            if (submitRoot.get("code").asInt() != 10000) {
                String errMsg = extractErrorMessage(submitResp, 400);
                log.warn("Submit task failed: {}", errMsg);
                observeUpstreamError("cv.submit", errMsg);

                // 如果是余额不足错误，尝试自动切换账号并重试
                if (isBalanceInsufficientError(errMsg)) {
                    log.info("检测到余额不足错误，尝试自动切换账号并重试");
                    if (switchToAvailableAccount()) {
                        // 切换成功，重新提交任务
                        submitResp = signedRequest(submitQuery, submitBody);
                        if (submitResp != null) {
                            submitRoot = JSON.readTree(submitResp);
                            if (submitRoot.get("code").asInt() == 10000) {
                                String taskId = submitRoot.at("/data/task_id").asText();
                                if (taskId != null && !taskId.isEmpty()) {
                                    log.info("Tryon task submitted after switch: {} for store {}", taskId, storeId);
                                    HuoshanResult result = pollResult(taskId);
                                    // D2-A：扣减0行不交付成功图、不写成功流水
                                    if (result.isSuccess() && storeId != null && !chargeTryonQuota(storeId)) {
                                        return new HuoshanResult(false, null, null, "门店试戴额度不足，请联系商家充值");
                                    }
                                    return result;
                                }
                            }
                        }
                    }
                }

                return new HuoshanResult(false, null, null, errMsg);
            }

            String taskId = submitRoot.at("/data/task_id").asText();
            if (taskId == null || taskId.isEmpty()) {
                log.warn("No task_id in submit response");
                return new HuoshanResult(false, null, null, "任务提交失败：无 task_id");
            }
            log.info("Tryon task submitted: {} for store {}", taskId, storeId);

            // 6. 轮询结果
            HuoshanResult result = pollResult(taskId);

            // 7. 成功后扣除门店额度
            // D2-A：扣减0行不交付成功图、不写成功流水
            if (result.isSuccess() && storeId != null && !chargeTryonQuota(storeId)) {
                return new HuoshanResult(false, null, null, "门店试戴额度不足，请联系商家充值");
            }

            return result;

        } catch (Exception e) {
            log.error("Huoshan tryOn failed", e);
            return new HuoshanResult(false, null, null, "试戴服务异常，请稍后重试");
        }
    }

    /**
     * ARK模式试戴（带自动切换重试）
     */
    private HuoshanResult tryOnArkWithRetry(String userPhotoBase64, String frameImageUrl,
                                              String frameImageBase64, String frameName,
                                              String frameColor, String frameMaterial,
                                              Long storeId, int retryCount) {
        HuoshanResult result = tryOnArk(userPhotoBase64, frameImageUrl, frameImageBase64,
                frameName, frameColor, frameMaterial, storeId);

        if (!result.isSuccess()) {
            observeUpstreamError("ark", result.getError());
        }
        // 如果失败且是余额不足错误，尝试自动切换账号并重试
        if (!result.isSuccess() && retryCount < MAX_SWITCH_RETRIES &&
                isBalanceInsufficientError(result.getError())) {
            log.info("ARK模式检测到余额不足错误，尝试自动切换账号并重试 (retryCount={})", retryCount);
            if (switchToAvailableAccount()) {
                return tryOnArkWithRetry(userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId, retryCount + 1);
            }
        }

        return result;
    }

    /**
     * 智云聚合模式试戴（带余额不足重试）：POST https://aigw.telecomjs.com/v1/images/generations
     * OpenAI Images 兼容：model / prompt / image(数组，图生图) / size / response_format=url
     * 注意：智云网关自动注入 watermark=false，无需也不应传 watermark/image_weight（非 OpenAI Images 参数）
     */
    private HuoshanResult tryOnZyWithRetry(String userPhotoBase64, String frameImageUrl,
                                            String frameImageBase64, String frameName,
                                            String frameColor, String frameMaterial,
                                            Long storeId, int retryCount) {
        HuoshanResult result = tryOnZy(zyModel, zyApiKey, userPhotoBase64, frameImageUrl, frameImageBase64,
                frameName, frameColor, frameMaterial, storeId);
        if (!result.isSuccess()) {
            observeUpstreamError("zy", result.getError());
        }
        // 智云余额不足/额度不足错误：记录明确文案（智云为总账号统一额度，不切火山账号）
        if (!result.isSuccess() && retryCount < 1 && isBalanceInsufficientError(result.getError())) {
            log.warn("智云模式余额不足，不再重试（智云为总账号统一额度，请充值后重试）: {}", result.getError());
            return new HuoshanResult(false, null, null, "AI试戴余额不足（智云），请联系管理员充值");
        }
        return result;
    }

    /**
     * S2 §6：候选梯队按序尝试。块内顺序调用，仅对超时 / 5xx / 429 / 404 / 401
     * 等可降级错误尝试下一候选；供应商欠费即停（D5：不跨钱包替付）；门店本地额度不足即停
     * （用户侧问题，与供应商无关）。全部失败返回最后一个错误。
     *
     * <p><b>2026-11-05 14:06 用户口径</b>：默认智云 → 梯队全部候选按<b>智云的配置</b>放行
     * （{@code geo.provider.list} → model_seller 下该模型的 apiKey）；默认火山 → 按<b>火山配置</b>放行
     * （{@code huoshan.ark_api_key}）。两家互斥，<b>非同家候选直接跳过</b>，绝不跨钱包替付。</p>
     *
     * @return 最后一个失败结果；<b>没有任何候选可跑时返回 {@code null}</b>，由调用方回落单模型路径
     */
    private HuoshanResult tryOnLadder(java.util.List<TryonCandidateLadder.Candidate> ladder,
                                       String userPhotoBase64, String frameImageUrl, String frameImageBase64,
                                       String frameName, String frameColor, String frameMaterial, Long storeId) {
        boolean volcDefault = isVolcDefault();
        String vendor = volcDefault ? "volc" : "zhiyun";
        HuoshanResult last = null;
        int skippedVendor = 0;
        int skippedNoKey = 0;
        for (TryonCandidateLadder.Candidate c : ladder) {
            // 按默认供应商过滤：智云默认只跑智云候选，火山默认只跑火山候选（未标注 provider = 跟随默认）
            if (!candidateFitsVendor(c.provider(), volcDefault)) {
                skippedVendor++;
                continue;
            }
            // 通道派发：provider 决定打哪家上游（火山直连 / 智云网关），protocol 决定请求体形状。
            LadderChannel channel = ladderChannel(c.provider(), c.protocol(), volcDefault);
            // 凭证按供应商配置放行：后台配置 > 候选独立 key > 供应商默认 key
            String key = resolveLadderKey(c, channel);
            if (key.isBlank()) {
                skippedNoKey++;
                log.warn("[AI试戴梯队] rank={} provider={} code={} 无可用凭证，跳过（默认供应商={} 未给该模型配置 key）",
                        c.order(), c.provider(), c.code(), vendor);
                continue;
            }
            long t0 = System.currentTimeMillis();
            HuoshanResult r;
            if (channel == LadderChannel.VOLC) {
                r = tryOnArkModel(c.code(), key, userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId, false);
            } else if (channel == LadderChannel.ZY_QWEN_CHAT) {
                r = tryOnZyQwenChat(c.code(), key, userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId);
            } else {
                r = tryOnZy(c.code(), key, userPhotoBase64, frameImageUrl, frameImageBase64,
                        frameName, frameColor, frameMaterial, storeId);
            }
            long ms = System.currentTimeMillis() - t0;
            if (r.isSuccess()) {
                log.info("[AI试戴梯队] rank={} provider={} code={} proto={} keySource={} 成功 {}ms",
                        c.order(), c.provider(), c.code(), c.protocol(), keySource(c, channel), ms);
                return r;
            }
            StepDecision d = ladderStepDecision(r.getError());
            observeUpstreamError("ladder#" + c.order(), r.getError());
            log.warn("[AI试戴梯队] rank={} provider={} code={} proto={} 失败 decision={} {}ms msg={}",
                    c.order(), c.provider(), c.code(), c.protocol(), d, ms, r.getError());
            last = r;
            if (d != StepDecision.NEXT) {
                break;
            }
        }
        if (last == null) {
            log.warn("[AI试戴梯队] 无可执行候选（默认供应商={} 跨家跳过={} 缺凭证跳过={}），回落单模型路径",
                    vendor, skippedVendor, skippedNoKey);
            return null;
        }
        return last;
    }

    /** 当前默认供应商是否为火山（以 {@code geo.provider.active} 为准；未配置时按智云 key 是否注入兜底）。 */
    boolean isVolcDefault() {
        String active = tryonCandidateLadder != null ? tryonCandidateLadder.activeProvider() : "";
        return isVolcDefault(active, zyApiKey);
    }

    /**
     * 纯函数（供单测）：默认供应商是否火山。
     * <p>配置了 {@code geo.provider.active} 就只认它 —— 这样后台展示与运行期口径一致；
     * 未配置（空）时才用「智云 key 是否注入」兜底，保持改造前的行为。</p>
     */
    static boolean isVolcDefault(String activeProvider, String zyKey) {
        if (activeProvider != null && !activeProvider.isBlank()) {
            return !TryonCandidateLadder.PK_ZY.equalsIgnoreCase(activeProvider.trim());
        }
        return zyKey == null || zyKey.isBlank();
    }

    /**
     * 候选是否属于当前默认供应商（纯函数，供单测）。
     * <p>未标注 provider 的候选跟随默认；显式标注的必须与默认同家 ——
     * 两家是互斥二选一（{@code geo.provider.active}），跨家调用等于拿别家的钱包付钱（D5）。</p>
     */
    static boolean candidateFitsVendor(String provider, boolean volcDefault) {
        if (provider == null || provider.isBlank()) {
            return true;
        }
        return isVolcProvider(provider) == volcDefault;
    }

    /** provider 是否火山直连（volc/ark/huoshan/volcengine，不区分大小写）。 */
    static boolean isVolcProvider(String provider) {
        if (provider == null) {
            return false;
        }
        String p = provider.trim().toLowerCase(java.util.Locale.ROOT);
        return "volc".equals(p) || "ark".equals(p) || "huoshan".equals(p) || "volcengine".equals(p);
    }

    /**
     * 梯队凭证三级回落（纯函数，供单测）：后台供应商配置 → 候选独立 key → 供应商默认 key。
     *
     * <p>「默认智云的全部根据智云的配置放行」的落点：只要运营在 SaaS 后台给该模型配了 apiKey，
     * 就用那把 key，不必再维护 {@code tryon.zy.candN.key} 这类独立行；配置里没有该模型时才用独立 key。</p>
     */
    static String pickLadderKey(String configuredKey, String candidateKey, String vendorDefaultKey) {
        if (configuredKey != null && !configuredKey.isBlank()) {
            return configuredKey.trim();
        }
        if (candidateKey != null && !candidateKey.isBlank()) {
            return candidateKey.trim();
        }
        return vendorDefaultKey == null ? "" : vendorDefaultKey.trim();
    }

    /** 该候选最终用的凭证来自哪一层（仅用于日志与排查）。 */
    private String keySource(TryonCandidateLadder.Candidate c, LadderChannel channel) {
        String configured = ladderConfiguredKey(c, channel);
        if (!configured.isBlank()) {
            return "provider-config";
        }
        if (c.key() != null && !c.key().isBlank()) {
            return "candidate-keyRef";
        }
        return "vendor-default";
    }

    /** 解析候选用哪个凭证（见 {@link #pickLadderKey} 的三级回落）。 */
    private String resolveLadderKey(TryonCandidateLadder.Candidate c, LadderChannel channel) {
        String vendorDefault = channel == LadderChannel.VOLC
                ? (arkApiKey == null ? "" : arkApiKey)
                : (zyApiKey == null ? "" : zyApiKey);
        return pickLadderKey(ladderConfiguredKey(c, channel), c.key(), vendorDefault);
    }

    /** 后台供应商配置里为该模型配的 apiKey（无则空串）。 */
    private String ladderConfiguredKey(TryonCandidateLadder.Candidate c, LadderChannel channel) {
        if (tryonCandidateLadder == null) {
            return "";
        }
        String providerKey = channel == LadderChannel.VOLC
                ? TryonCandidateLadder.PK_VOLC : TryonCandidateLadder.PK_ZY;
        return tryonCandidateLadder.configuredKey(providerKey, c.code());
    }

    /** 梯队的上游通道。 */
    enum LadderChannel { VOLC, ZY_QWEN_CHAT, ZY_ARK }

    /**
     * provider + protocol + 默认供应商 → 上游通道（纯函数，供单测）。
     * <p>provider 为 volc/ark/huoshan/volcengine（不区分大小写）走火山方舟直连；
     * 其余（含 zhiyun）走智云网关，再按 protocol 区分 qwen_chat 异构协议。
     * <b>provider 缺省时跟随 SaaS 后台默认供应商</b>（{@code volcDefault=true} → 火山，否则智云）。</p>
     */
    static LadderChannel ladderChannel(String provider, String protocol, boolean volcDefault) {
        if (isVolcProvider(provider)) {
            return LadderChannel.VOLC;
        }
        if (provider == null || provider.isBlank()) {
            return volcDefault ? LadderChannel.VOLC
                    : (TryonCandidateLadder.Candidate.P_QWEN_CHAT.equalsIgnoreCase(
                            protocol == null ? "" : protocol.trim())
                        ? LadderChannel.ZY_QWEN_CHAT : LadderChannel.ZY_ARK);
        }
        String proto = protocol == null ? "" : protocol.trim();
        return TryonCandidateLadder.Candidate.P_QWEN_CHAT.equalsIgnoreCase(proto)
                ? LadderChannel.ZY_QWEN_CHAT : LadderChannel.ZY_ARK;
    }

    /** 缺省默认供应商=智云（兼容旧调用：老候选表未声明 provider 时按智云网关）。 */
    static LadderChannel ladderChannel(String provider, String protocol) {
        return ladderChannel(provider, protocol, false);
    }

    /** 梯队步进判定。 */
    enum StepDecision {
        /** 尝试下一候选。 */
        NEXT,
        /** 门店本地额度不足：终止（用户侧问题）。 */
        STOP_LOCAL_QUOTA,
        /** 供应商欠费：终止（D5 不跨钱包替付）。 */
        STOP_PROVIDER_QUOTA
    }

    /**
     * 梯队步进判定（package-private 供单测）：
     * 门店本地额度不足 → 终止；供应商欠费/额度耗尽 → 终止（D5）；其余（超时/5xx/429/404/401/未知）→ 下一候选。
     */
    static StepDecision ladderStepDecision(String errorMessage) {
        String msg = errorMessage == null ? "" : errorMessage;
        if (msg.contains("门店试戴额度不足")) {
            return StepDecision.STOP_LOCAL_QUOTA;
        }
        if (isBalanceInsufficientError(msg)) {
            return StepDecision.STOP_PROVIDER_QUOTA;
        }
        return StepDecision.NEXT;
    }

    private HuoshanResult tryOnZy(String model, String apiKey, String userPhotoBase64, String frameImageUrl, String frameImageBase64,
                                  String frameName, String frameColor, String frameMaterial, Long storeId) {
        try {
            // 镜框图：优先 base64，其次 URL 转 base64（保证网关收到图片数据）
            String frameField = null;
            if (frameImageBase64 != null && !frameImageBase64.isBlank()) {
                frameField = frameImageBase64;
                if (!frameField.startsWith("data:")) {
                    frameField = "data:image/png;base64," + frameField;
                }
            } else if (frameImageUrl != null && !frameImageUrl.isBlank()) {
                String b64 = urlToBase64(frameImageUrl);
                frameField = b64 != null ? b64 : frameImageUrl;
            }
            String prompt;
            if (frameField != null) {
                prompt = "图1是人物自拍，图2是眼镜产品图。" +
                    "核心规则：眼镜的镜框形状、颜色、材质、镜框粗细、镜片颜色、镜片透明度必须与图2完全一致，逐像素复制图2中的镜框和镜片，" +
                    "禁止创造新的眼镜形状，禁止简化，禁止变形，禁止重新设计，禁止替换为其他款式，禁止改变镜片颜色。" +
                    "将图2中的眼镜精确佩戴到图1人物脸上：镜框对齐眼眶，鼻托落在鼻梁，透视角度与脸型匹配。" +
                    "保持人物五官、脸型、发型、衣服、背景、光线不变。镜片颜色和透明度与图2完全一致：墨镜保留深色镜片，普通眼镜保留透明镜片。" +
                    "眼镜整体贴合面部，有真实阴影和光影融合。原生照片质感，看不出合成痕迹。";
            } else {
                prompt = buildPrompt(frameName, frameColor, frameMaterial);
            }
            String photoField = userPhotoBase64;
            if (!photoField.startsWith("data:")) {
                photoField = "data:image/jpeg;base64," + photoField;
            }
            var root = JSON.createObjectNode();
            root.put("model", model);
            root.put("prompt", prompt);
            if (frameField != null) {
                var imgs = JSON.createArrayNode();
                imgs.add(photoField);
                imgs.add(frameField);
                root.set("image", imgs);
            } else {
                root.put("image", photoField);
            }
            root.put("size", "2048x2048");
            root.put("response_format", "url");
            String body = JSON.writeValueAsString(root);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ZY_API_URL))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(Duration.ofSeconds(120))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                String errMsg = extractErrorMessage(resp.body(), resp.statusCode());
                log.warn("ZY tryon failed HTTP {}: {}", resp.statusCode(), errMsg);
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
                    String localImgUrl = downloadAndSaveImage(img);
                    String rid = respRoot.path("id").asText("zy-" + System.currentTimeMillis());
                    // D2-A：扣减0行不交付成功图、不写成功流水（已落盘临时图待 S6 统一清理，不向用户返回）
                    if (storeId != null && !chargeTryonQuota(storeId)) {
                        return new HuoshanResult(false, null, rid, "门店试戴额度不足，请联系商家充值");
                    }
                    log.info("ZY tryon success for store {} (image len={}, localUrl={})", storeId, localImgUrl.length(), localImgUrl);
                    return new HuoshanResult(true, localImgUrl, rid, null);
                }
            }
            String errMsg = respRoot.path("error").path("message").asText(resp.body());
            log.warn("ZY tryon: no image in response: {}", errMsg.length() > 300 ? errMsg.substring(0, 300) : errMsg);
            return new HuoshanResult(false, null, null, "生成完成但未返回图片");
        } catch (Exception e) {
            log.error("ZY tryon failed", e);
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
     * qwen_chat 协议适配器：智云网关上 qwen-image 系列不走 OpenAI-images 同构参数
     * （传 {@code prompt/image/size} 会 400 {@code Field required: input}），而是 chat 式
     * {@code input.messages[].content[]}（{@code {image:...}} / {@code {text:...}} 混排）。
     * 响应结构（2026-11-05 生产实测）：{@code output.choices[0].message.content[].image}（URL）。
     * 图片字段兼容 URL 与 data URI（DashScope 多模态两种都收，与 ark 路径同形）。
     */
    private HuoshanResult tryOnZyQwenChat(String model, String apiKey, String userPhotoBase64, String frameImageUrl,
                                          String frameImageBase64, String frameName, String frameColor,
                                          String frameMaterial, Long storeId) {
        try {
            // 镜框图：优先 base64，其次 URL 转 base64（与 tryOnZy 同口径）
            String frameField = null;
            if (frameImageBase64 != null && !frameImageBase64.isBlank()) {
                frameField = frameImageBase64;
                if (!frameField.startsWith("data:")) {
                    frameField = "data:image/png;base64," + frameField;
                }
            } else if (frameImageUrl != null && !frameImageUrl.isBlank()) {
                String b64 = urlToBase64(frameImageUrl);
                frameField = b64 != null ? b64 : frameImageUrl;
            }
            String prompt;
            if (frameField != null) {
                prompt = "图1是人物自拍，图2是眼镜产品图。" +
                    "核心规则：眼镜的镜框形状、颜色、材质、镜框粗细、镜片颜色、镜片透明度必须与图2完全一致，逐像素复制图2中的镜框和镜片，" +
                    "禁止创造新的眼镜形状，禁止简化，禁止变形，禁止重新设计，禁止替换为其他款式，禁止改变镜片颜色。" +
                    "将图2中的眼镜精确佩戴到图1人物脸上：镜框对齐眼眶，鼻托落在鼻梁，透视角度与脸型匹配。" +
                    "保持人物五官、脸型、发型、衣服、背景、光线不变。镜片颜色和透明度与图2完全一致：墨镜保留深色镜片，普通眼镜保留透明镜片。" +
                    "眼镜整体贴合面部，有真实阴影和光影融合。原生照片质感，看不出合成痕迹。";
            } else {
                prompt = buildPrompt(frameName, frameColor, frameMaterial);
            }
            String photoField = userPhotoBase64;
            if (!photoField.startsWith("data:")) {
                photoField = "data:image/jpeg;base64," + photoField;
            }
            var content = JSON.createArrayNode();
            var img1 = JSON.createObjectNode();
            img1.put("image", photoField);
            content.add(img1);
            if (frameField != null) {
                var img2 = JSON.createObjectNode();
                img2.put("image", frameField);
                content.add(img2);
            }
            var txt = JSON.createObjectNode();
            txt.put("text", prompt);
            content.add(txt);
            var message = JSON.createObjectNode();
            message.put("role", "user");
            message.set("content", content);
            var messages = JSON.createArrayNode();
            messages.add(message);
            var input = JSON.createObjectNode();
            input.set("messages", messages);
            var root = JSON.createObjectNode();
            root.put("model", model);
            root.set("input", input);
            String body = JSON.writeValueAsString(root);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ZY_API_URL))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(Duration.ofSeconds(120))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                String errMsg = extractErrorMessage(resp.body(), resp.statusCode());
                log.warn("ZY qwen_chat tryon failed HTTP {}: {}", resp.statusCode(), errMsg);
                return new HuoshanResult(false, null, null, errMsg);
            }
            JsonNode respRoot = JSON.readTree(resp.body());
            String img = qwenChatImage(respRoot);
            if (img != null && !img.isEmpty()) {
                String localImgUrl = downloadAndSaveImage(img);
                String rid = respRoot.path("request_id").asText("zyq-" + System.currentTimeMillis());
                // D2-A：扣减0行不交付成功图、不写成功流水（与 ark 路径同口径）
                if (storeId != null && !chargeTryonQuota(storeId)) {
                    return new HuoshanResult(false, null, rid, "门店试戴额度不足，请联系商家充值");
                }
                log.info("ZY qwen_chat tryon success for store {} (image len={}, localUrl={})",
                        storeId, localImgUrl.length(), localImgUrl);
                return new HuoshanResult(true, localImgUrl, rid, null);
            }
            String errMsg = respRoot.path("message").asText(resp.body());
            log.warn("ZY qwen_chat: no image in response: {}", errMsg.length() > 300 ? errMsg.substring(0, 300) : errMsg);
            return new HuoshanResult(false, null, null, "生成完成但未返回图片");
        } catch (Exception e) {
            log.error("ZY qwen_chat tryon failed", e);
            return new HuoshanResult(false, null, null, "试戴服务异常，请稍后重试");
        }
    }

    /**
     * qwen_chat 响应取图（package-private 供单测）：
     * {@code output.choices[0].message.content[]} 数组中第一个非空 {@code image} 字段
     * （URL 或 data URI）。无内容 / 结构不符返回 null。
     */
    static String qwenChatImage(JsonNode respRoot) {
        JsonNode content = respRoot.at("/output/choices/0/message/content");
        if (content.isArray()) {
            for (JsonNode item : content) {
                String img = item.path("image").asText("");
                if (!img.isEmpty()) {
                    return img;
                }
            }
        }
        return null;
    }

    /**
     * Ark 同步试戴：POST https://ark.cn-beijing.volces.com/api/v3/images/generations (Bearer Token)
     */
    private HuoshanResult tryOnArk(String userPhotoBase64, String frameImageUrl, String frameImageBase64, String frameName, String frameColor, String frameMaterial, Long storeId) {
        // 单模型/备块链路沿用配置的 arkModel + arkApiKey，保留既有 image_weight=0.95 调参
        return tryOnArkModel(arkModel, arkApiKey, userPhotoBase64, frameImageUrl, frameImageBase64,
                frameName, frameColor, frameMaterial, storeId, true);
    }

    /**
     * 火山方舟直连·指定模型与 key（梯队候选专用）。
     * <p>与 {@link #tryOnArk} 的差别：①model/key 由候选提供，不再读全局配置；
     * ②梯队路径不传 {@code image_weight}——实测 4.0/4.5/5.0/5.0-pro 在不传该参数时均 200 出图，
     * 避免新模型对未知参数报错。</p>
     */
    private HuoshanResult tryOnArkModel(String model, String apiKey, String userPhotoBase64, String frameImageUrl,
                                        String frameImageBase64, String frameName, String frameColor,
                                        String frameMaterial, Long storeId, boolean withImageWeight) {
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
                    "核心规则：眼镜的镜框形状、颜色、材质、镜框粗细、镜片颜色、镜片透明度必须与图2完全一致，逐像素复制图2中的镜框和镜片，" +
                    "禁止创造新的眼镜形状，禁止简化，禁止变形，禁止重新设计，禁止替换为其他款式，禁止改变镜片颜色。" +
                    "将图2中的眼镜精确佩戴到图1人物脸上：镜框对齐眼眶，鼻托落在鼻梁，透视角度与脸型匹配。" +
                    "保持人物五官、脸型、发型、衣服、背景、光线不变。镜片颜色和透明度与图2完全一致：墨镜保留深色镜片，普通眼镜保留透明镜片。" +
                    "眼镜整体贴合面部，有真实阴影和光影融合。原生照片质感，看不出合成痕迹。";
            } else {
                prompt = buildPrompt(frameName, frameColor, frameMaterial);
            }
            String photoField = userPhotoBase64;
            if (!photoField.startsWith("data:")) {
                photoField = "data:image/jpeg;base64," + photoField;
            }
            var root = JSON.createObjectNode();
            root.put("model", model);
            root.put("prompt", prompt);
            if (frameField != null) {
                var imgs = JSON.createArrayNode();
                imgs.add(photoField);
                imgs.add(frameField);
                root.set("image", imgs);
            } else {
                root.put("image", photoField);
            }
            // 5.0 模型要求输出分辨率 >= 3686400 像素（如 2048x2048）；4.0 也支持 2048
            root.put("size", "2048x2048");
            root.put("response_format", "url");
            root.put("watermark", false);
            if (withImageWeight) {
                root.put("image_weight", 0.95);
            }
            String body = JSON.writeValueAsString(root);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ARK_API_URL))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(Duration.ofSeconds(90))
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
                    // 下载图片并保存到本地服务器，解决TOS签名URL过期问题
                    String localImgUrl = downloadAndSaveImage(img);
                    String rid = respRoot.path("id").asText("ark-" + System.currentTimeMillis());
                    // D2-A：扣减0行不交付成功图、不写成功流水（已落盘临时图待 S6 统一清理，不向用户返回）
                    if (storeId != null && !chargeTryonQuota(storeId)) {
                        return new HuoshanResult(false, null, rid, "门店试戴额度不足，请联系商家充值");
                    }
                    log.info("Ark tryon success for store {} (image len={}, localUrl={})", storeId, localImgUrl.length(), localImgUrl);
                    return new HuoshanResult(true, localImgUrl, rid, null);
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

    /**
     * 下载图片并保存到本地服务器，返回本地访问URL
     * 解决火山引擎TOS签名URL过期导致图片无法访问的问题
     * @param imageUrl 原始图片URL（火山引擎TOS签名URL）
     * @return 本地访问URL，如果下载失败则返回原始URL
     */
    private String downloadAndSaveImage(String imageUrl) {
        if (imageUrl == null || imageUrl.isEmpty() || imageUrl.startsWith("data:")) {
            return imageUrl; // base64数据不需要下载
        }

        try {
            // 下载图片
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(imageUrl))
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();
            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());

            if (resp.statusCode() != 200 || resp.body() == null || resp.body().length == 0) {
                log.warn("downloadAndSaveImage failed: HTTP {} for {}", resp.statusCode(), imageUrl);
                return imageUrl; // 下载失败，返回原始URL
            }

            // 确定文件扩展名
            String extension = "jpg";
            if (resp.headers().firstValue("Content-Type").isPresent()) {
                String contentType = resp.headers().firstValue("Content-Type").get();
                if (contentType.contains("png")) {
                    extension = "png";
                } else if (contentType.contains("webp")) {
                    extension = "webp";
                } else if (contentType.contains("gif")) {
                    extension = "gif";
                }
            }

            // 生成文件名：日期/UUID.extension
            String dateStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String uuid = UUID.randomUUID().toString().replace("-", "");
            String fileName = uuid + "." + extension;
            String relativePath = "tryon/" + dateStr + "/" + fileName;

            // 保存文件到本地
            String uploadDir = System.getProperty("lenscabin.upload.dir", "./uploads");
            Path targetPath = Paths.get(uploadDir, relativePath);
            Files.createDirectories(targetPath.getParent());
            Files.write(targetPath, resp.body());

            log.info("downloadAndSaveImage success: saved to {}, size={} bytes", targetPath, resp.body().length);

            // 返回本地访问URL
            return "/uploads/" + relativePath;
        } catch (Exception e) {
            log.error("downloadAndSaveImage error for {}: {}", imageUrl, e.getMessage());
            return imageUrl; // 保存失败，返回原始URL
        }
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
                    // 下载图片并保存到本地服务器，解决TOS签名URL过期问题
                    String localImgUrl = downloadAndSaveImage(img);
                    log.info("Tryon task done: {}, image length: {}, localUrl: {}", taskId, localImgUrl.length(), localImgUrl);
                    return new HuoshanResult(true, localImgUrl, rid, null);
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
        // 智云网关部分错误（如欠费）是纯文本 body，不是 JSON —— 兜底带原文片段，
        // 供 ladderStepDecision 的欠费/额度语义判定使用（坑 #209）。
        if (body != null && !body.isBlank()) {
            String s = body.trim();
            return s.length() > 200 ? s.substring(0, 200) : s;
        }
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
