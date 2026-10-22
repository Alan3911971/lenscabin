package com.lenscabin.saas.service;

import com.lenscabin.common.entity.VolcAccount;
import com.lenscabin.common.repository.VolcAccountRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 火山引擎多账号管理服务
 * 支持多账号配置、切换和动态调用
 *
 * 智云聚合桥接：当 SaaS 配置 geo.provider.active = model_seller 时，
 * 从 geo.provider.list 读取智云豆包图像模型（Doubao-seedream-4.5）密钥，
 * 注入 HuoshanTryonService 智云模式（优先于火山 Ark/CV）；切回火山时清除智云配置。
 */
@Service
public class VolcAccountService {

    private static final Logger log = LoggerFactory.getLogger(VolcAccountService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final VolcAccountRepository accountRepository;
    private final HuoshanTryonService huoshanTryonService;
    private final FaceAnalyzerService faceAnalyzerService;
    private final SaasConfigRepository saasConfigRepository;

    public VolcAccountService(VolcAccountRepository accountRepository,
                              HuoshanTryonService huoshanTryonService,
                              FaceAnalyzerService faceAnalyzerService,
                              SaasConfigRepository saasConfigRepository) {
        this.accountRepository = accountRepository;
        this.huoshanTryonService = huoshanTryonService;
        this.faceAnalyzerService = faceAnalyzerService;
        this.saasConfigRepository = saasConfigRepository;
    }

    /**
     * 查询所有账号
     */
    public List<VolcAccount> findAll() {
        return accountRepository.findAllByOrderByCreatedAtDesc();
    }

    /**
     * 根据ID查询账号
     */
    public Optional<VolcAccount> findById(Long id) {
        return accountRepository.findById(id);
    }

    /**
     * 查询当前激活的账号
     */
    public Optional<VolcAccount> findActiveAccount() {
        return accountRepository.findByActiveTrue();
    }

    /**
     * 保存账号
     */
    @Transactional
    public VolcAccount save(VolcAccount account) {
        // 检查账号名称是否已存在
        if (account.getId() == null) {
            if (accountRepository.existsByAccountName(account.getAccountName())) {
                throw new RuntimeException("账号名称已存在：" + account.getAccountName());
            }
        } else {
            if (accountRepository.existsByAccountNameAndIdNot(account.getAccountName(), account.getId())) {
                throw new RuntimeException("账号名称已存在：" + account.getAccountName());
            }
        }

        // 如果设置为激活账号，先取消其他账号的激活状态
        if (Boolean.TRUE.equals(account.getActive())) {
            deactivateAllAccounts();
        }

        VolcAccount saved = accountRepository.save(account);
        log.info("火山账号保存成功：id={}, name={}, type={}", saved.getId(), saved.getAccountName(), saved.getAccountType());

        // 如果是激活账号，立即应用配置
        if (Boolean.TRUE.equals(saved.getActive())) {
            applyAccountConfig(saved);
        }

        return saved;
    }

    /**
     * 删除账号
     */
    @Transactional
    public void delete(Long id) {
        Optional<VolcAccount> accountOpt = accountRepository.findById(id);
        if (accountOpt.isPresent()) {
            VolcAccount account = accountOpt.get();
            if (Boolean.TRUE.equals(account.getActive())) {
                throw new RuntimeException("不能删除当前激活的账号，请先切换到其他账号");
            }
            accountRepository.deleteById(id);
            log.info("火山账号删除成功：id={}, name={}", id, account.getAccountName());
        }
    }

    /**
     * 切换激活账号
     */
    @Transactional
    public VolcAccount switchAccount(Long id) {
        Optional<VolcAccount> accountOpt = accountRepository.findById(id);
        if (accountOpt.isEmpty()) {
            throw new RuntimeException("账号不存在：id=" + id);
        }

        VolcAccount account = accountOpt.get();
        if (!"ACTIVE".equals(account.getStatus())) {
            throw new RuntimeException("账号已被禁用，无法切换：" + account.getAccountName());
        }

        // 取消所有账号的激活状态
        deactivateAllAccounts();

        // 设置当前账号为激活状态
        account.setActive(true);
        account.setLastUsedAt(LocalDateTime.now());
        VolcAccount saved = accountRepository.save(account);

        // 应用账号配置
        applyAccountConfig(saved);

        log.info("火山账号切换成功：id={}, name={}, type={}", saved.getId(), saved.getAccountName(), saved.getAccountType());
        return saved;
    }

    /**
     * 启用/禁用账号
     */
    @Transactional
    public VolcAccount updateStatus(Long id, String status) {
        Optional<VolcAccount> accountOpt = accountRepository.findById(id);
        if (accountOpt.isEmpty()) {
            throw new RuntimeException("账号不存在：id=" + id);
        }

        VolcAccount account = accountOpt.get();
        if ("DISABLED".equals(status) && Boolean.TRUE.equals(account.getActive())) {
            throw new RuntimeException("不能禁用当前激活的账号，请先切换到其他账号");
        }

        account.setStatus(status);
        VolcAccount saved = accountRepository.save(account);
        log.info("火山账号状态更新成功：id={}, name={}, status={}", saved.getId(), saved.getAccountName(), status);
        return saved;
    }

    /**
     * 测试账号连接
     */
    public boolean testConnection(Long id) {
        Optional<VolcAccount> accountOpt = accountRepository.findById(id);
        if (accountOpt.isEmpty()) {
            return false;
        }

        VolcAccount account = accountOpt.get();
        try {
            if ("ARK".equals(account.getAccountType())) {
                // ARK模式：检查API Key是否为空
                return account.getArkApiKey() != null && !account.getArkApiKey().isBlank();
            } else {
                // CV模式：检查AK/SK是否为空
                return account.getAccessKey() != null && !account.getAccessKey().isBlank()
                        && account.getSecretKey() != null && !account.getSecretKey().isBlank();
            }
        } catch (Exception e) {
            log.error("测试火山账号连接失败：id={}, name={}", id, account.getAccountName(), e);
            return false;
        }
    }

    /**
     * 取消所有账号的激活状态
     */
    private void deactivateAllAccounts() {
        List<VolcAccount> allAccounts = accountRepository.findAll();
        for (VolcAccount acc : allAccounts) {
            if (Boolean.TRUE.equals(acc.getActive())) {
                acc.setActive(false);
                accountRepository.save(acc);
            }
        }
    }

    /**
     * 应用账号配置到火山服务
     */
    public void applyAccountConfig(VolcAccount account) {
        try {
            if ("ARK".equals(account.getAccountType())) {
                // ARK模式
                huoshanTryonService.configureArk(account.getArkApiKey(), account.getArkModel());
                // 配置脸型分析服务
                if (account.getVisionModel() != null && !account.getVisionModel().isBlank()) {
                    faceAnalyzerService.configureArk(account.getArkApiKey(), account.getVisionModel());
                } else {
                    faceAnalyzerService.configureArk(account.getArkApiKey(), null);
                }
                log.info("火山账号配置已应用（ARK模式）：name={}, model={}", account.getAccountName(), account.getArkModel());
            } else {
                // CV模式
                huoshanTryonService.configure(account.getAccessKey(), account.getSecretKey(), account.getRegion());
                log.info("火山账号配置已应用（CV模式）：name={}, region={}", account.getAccountName(), account.getRegion());
            }
        } catch (Exception e) {
            log.error("应用火山账号配置失败：id={}, name={}", account.getId(), account.getAccountName(), e);
            throw new RuntimeException("应用火山账号配置失败：" + e.getMessage());
        }
    }

    /**
     * 智云聚合桥接：读取 geo.provider.active/list，默认供应商为 model_seller 时
     * 用智云豆包图像模型（Doubao-seedream-4.5）密钥注入试戴服务；否则清除智云配置（沿用火山）
     */
    private void applyZyBridge() {
        try {
            String active = getSaasConfig("geo.provider.active", "");
            if ("model_seller".equals(active)) {
                String listJson = getSaasConfig("geo.provider.list", "");
                String key = null;
                String model = null;
                if (!listJson.isEmpty()) {
                    JsonNode arr = JSON.readTree(listJson);
                    if (arr.isArray()) {
                        for (JsonNode p : arr) {
                            if ("model_seller".equals(p.path("key").asText())) {
                                JsonNode models = p.path("models");
                                for (JsonNode m : models) {
                                    String code = m.path("code").asText("");
                                    String k = m.path("apiKey").asText("");
                                    // 智云图像模型：豆包 Doubao-seedream-4.5（图生图，试戴使用）
                                    if (code.toLowerCase().contains("seedream") && !k.isBlank()) {
                                        key = k;
                                        model = code;
                                        break;
                                    }
                                }
                                break;
                            }
                        }
                    }
                }
                if (key != null) {
                    huoshanTryonService.configureZy(key, model);
                    log.info("智云聚合桥接成功：AI试戴使用 {} (keyLength={})", model, key.length());
                } else {
                    huoshanTryonService.configureZy(null, null);
                    log.warn("智云为默认供应商但未找到豆包图像模型密钥（seedream），AI试戴智云模式未启用");
                }
            } else {
                huoshanTryonService.configureZy(null, null);
            }
        } catch (Exception e) {
            log.error("智云聚合桥接失败，沿用火山配置", e);
            huoshanTryonService.configureZy(null, null);
        }
    }

    private String getSaasConfig(String key, String defaultValue) {
        try {
            SaasConfig cfg = saasConfigRepository.findByConfigKey(key).orElse(null);
            if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                return cfg.getConfigValue();
            }
        } catch (Exception e) {
            log.warn("读取配置[{}]失败: {}", key, e.getMessage());
        }
        return defaultValue;
    }

    /**
     * 初始化时加载激活账号配置
     */
    public void initActiveAccount() {
        // 模型供应商二选一：智云（model_seller）与火山互斥，由 geo.provider.active 决定
        String active = getSaasConfig("geo.provider.active", "");
        boolean zyMode = "model_seller".equals(active);
        if (zyMode) {
            // 智云模式：火山账号不应用（数据保留不动），仅智云生效
            applyZyBridge();
            log.info("模型供应商二选一：当前使用智云（model_seller），火山账号未应用");
            return;
        }
        Optional<VolcAccount> activeAccountOpt = findActiveAccount();
        if (activeAccountOpt.isPresent()) {
            VolcAccount account = activeAccountOpt.get();
            applyAccountConfig(account);
            log.info("初始化加载火山激活账号成功：name={}, type={}", account.getAccountName(), account.getAccountType());
        } else {
            log.warn("未找到火山激活账号，将使用默认配置或模拟模式");
        }
        // 火山模式：清除智云配置，完全切回火山
        applyZyBridge();
    }

    /**
     * 查询账号余额
     */
    @Transactional
    public VolcAccount refreshBalance(Long id) {
        Optional<VolcAccount> accountOpt = accountRepository.findById(id);
        if (accountOpt.isEmpty()) {
            throw new RuntimeException("账号不存在：id=" + id);
        }

        VolcAccount account = accountOpt.get();
        // 1. 图中图剩余次数（管控面 ListModelActivations）
        try {
            String balance = queryBalanceFromVolc(account);
            account.setBalance(balance);
            account.setBalanceUpdatedAt(LocalDateTime.now());
            log.info("火山账号图中图余量查询成功：id={}, name={}, balance={}", account.getId(), account.getAccountName(), balance);
        } catch (Exception e) {
            log.error("查询火山账号图中图余量失败：id={}, name={}", id, account.getAccountName(), e);
            String keepBalance = (account.getBalance() == null || account.getBalance().isBlank()) ? "--" : account.getBalance();
            log.warn("图中图余量查询失败，保留上次值：id={}, name={}, balance={}", id, account.getAccountName(), keepBalance);
            account.setBalance(keepBalance);
            account.setBalanceUpdatedAt(LocalDateTime.now());
        }

        // 2. 资金账户余额（费用中心 QueryBalanceAcct，单位元）
        try {
            String cash = queryCashBalance(account);
            account.setCashBalance(cash);
            account.setCashBalanceUpdatedAt(LocalDateTime.now());
            log.info("火山账号资金余额查询成功：id={}, name={}, cash={}", account.getId(), account.getAccountName(), cash);
        } catch (Exception e) {
            log.error("查询火山账号资金余额失败：id={}, name={}", id, account.getAccountName(), e);
            String keepCash = (account.getCashBalance() == null || account.getCashBalance().isBlank()) ? "--" : account.getCashBalance();
            log.warn("资金余额查询失败，保留上次值：id={}, name={}, cash={}", id, account.getAccountName(), keepCash);
            account.setCashBalance(keepCash);
            account.setCashBalanceUpdatedAt(LocalDateTime.now());
        }

        VolcAccount saved = accountRepository.save(account);
        log.info("火山账号余额刷新完成：id={}, name={}, 图中图={}次, 资金={}元",
            saved.getId(), saved.getAccountName(), saved.getBalance(), saved.getCashBalance());
        return saved;
    }

    /**
     * 批量刷新所有账号的余额
     */
    public void refreshAllBalances() {
        List<VolcAccount> accounts = accountRepository.findAll();
        for (VolcAccount account : accounts) {
            try {
                refreshBalance(account.getId());
            } catch (Exception e) {
                log.error("批量刷新账号余额失败：id={}, name={}", account.getId(), account.getAccountName(), e);
            }
            // 火山管控面openAPI有流控限制（429 FlowLimitExceeded），多账号串行查询之间必须间隔
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                log.warn("批量刷新余额间隔被中断", ie);
            }
        }
    }

    /**
     * 从火山引擎API查询余额
     */
    private String queryBalanceFromVolc(VolcAccount account) {
        try {
            // 对于ARK模式，使用API Key查询余额和剩余调用量
            if ("ARK".equals(account.getAccountType())) {
                return queryArkBalance(account);
            } else {
                // CV模式，使用AK/SK查询余额
                return queryCvBalance(account);
            }
        } catch (Exception e) {
            log.error("调用火山引擎余额查询API失败", e);
            return "--";
        }
    }

    /**
     * 查询火山引擎资金账户余额（元，可用余额）
     * 费用中心OpenAPI：Action=QueryBalanceAcct&Version=2022-01-01，Service=billing，Host=open.volcengineapi.com
     */
    private String queryCashBalance(VolcAccount account) {
        try {
            if (account.getAccessKey() == null || account.getAccessKey().isBlank() ||
                account.getSecretKey() == null || account.getSecretKey().isBlank()) {
                log.warn("账号未配置AK/SK，无法查询资金余额：name={}", account.getAccountName());
                return "--";
            }

            String query = "Action=QueryBalanceAcct&Version=2022-01-01";
            // 费用中心为全局服务：region=cn-north-1，service=billing，host=open.volcengineapi.com
            VolcSignerV4 signer = new VolcSignerV4(
                account.getAccessKey(),
                account.getSecretKey(),
                "cn-north-1",
                "billing",
                "open.volcengineapi.com"
            );

            Map<String, String> headers = new HashMap<>();
            headers.put("host", "open.volcengineapi.com");
            String authorization = signer.sign("GET", "/", query, "", headers);

            String url = "https://open.volcengineapi.com/?" + query;

            RestTemplate restTemplate = new RestTemplate();
            org.springframework.http.HttpHeaders httpHeaders = new org.springframework.http.HttpHeaders();
            httpHeaders.set("Authorization", authorization);
            httpHeaders.set("Content-Type", "application/json");
            httpHeaders.set("X-Date", signer.getLastXDate());
            httpHeaders.set("X-Content-Sha256", signer.getLastContentSha256());

            org.springframework.http.HttpEntity<String> entity = new org.springframework.http.HttpEntity<>(null, httpHeaders);
            // 费用中心限流为单账号5 QPS，遇429等待2秒重试一次
            org.springframework.http.ResponseEntity<String> response = null;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    response = restTemplate.exchange(
                        url,
                        org.springframework.http.HttpMethod.GET,
                        entity,
                        String.class
                    );
                    break;
                } catch (org.springframework.web.client.HttpStatusCodeException hse) {
                    if (hse.getStatusCode().value() == 429 && attempt == 1) {
                        log.warn("资金余额查询触发流控(429)，等待2秒重试：name={}", account.getAccountName());
                        try {
                            Thread.sleep(2000);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            throw hse;
                        }
                    } else {
                        throw hse;
                    }
                }
            }

            String responseBody = response.getBody();
            log.info("火山资金余额查询响应：{}", responseBody);

            if (responseBody != null && responseBody.contains("AvailableBalance")) {
                com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(responseBody);
                String avail = root.at("/Result/AvailableBalance").asText("");
                if (avail != null && !avail.isBlank()) {
                    return avail;
                }
            }
            return "--";
        } catch (Exception e) {
            log.error("调用火山资金余额查询API失败：name={}", account.getAccountName(), e);
            return "--";
        }
    }

    /**
     * 查询ARK模式账号的余额和剩余调用量
     * 使用管控面API（AK/SK签名）查询模型开通详情和免费额度
     */
    private String queryArkBalance(VolcAccount account) {
        try {
            // 检查是否有AK/SK
            if (account.getAccessKey() == null || account.getAccessKey().isBlank() ||
                account.getSecretKey() == null || account.getSecretKey().isBlank()) {
                log.warn("ARK模式账号未配置AK/SK，无法查询余额：name={}", account.getAccountName());
                return "--";
            }

            // 构建查询参数，查询模型开通列表并附带免费额度信息
            // 火山引擎管控面API：Action/Version 放在URL查询参数中，业务参数（WithFreeUsage等）放在POST body中
            String query = "Action=ListModelActivations&Version=2024-01-01";
            String body = "{\"WithFreeUsage\":true,\"PageSize\":100}";

            // 使用V4签名（ARK管控面API）
            // 注意：火山引擎的AK/SK可能带有"ak_"/"sk_"前缀，尝试保留前缀
            String ak = account.getAccessKey();
            String sk = account.getSecretKey();
            log.info("火山引擎ARK余额查询，AK长度={}, SK长度={}, 保留前缀",
                account.getAccessKey() != null ? account.getAccessKey().length() : 0,
                account.getSecretKey() != null ? account.getSecretKey().length() : 0);
            VolcSignerV4 signer = new VolcSignerV4(
                ak,
                sk,
                "cn-beijing",
                "ark"
            );

            Map<String, String> headers = new HashMap<>();
            headers.put("host", "ark.cn-beijing.volcengineapi.com");

            String authorization = signer.sign("POST", "/", query, body, headers);

            // 构建请求URL
            String url = "https://ark.cn-beijing.volcengineapi.com/?" + query;

            // 发送HTTP请求（POST，body中携带WithFreeUsage=true以获取免费资源包剩余量）
            RestTemplate restTemplate = new RestTemplate();
            org.springframework.http.HttpHeaders httpHeaders = new org.springframework.http.HttpHeaders();
            httpHeaders.set("Authorization", authorization);
            httpHeaders.set("Content-Type", "application/json");
            httpHeaders.set("X-Date", signer.getLastXDate()); // 使用签名时的X-Date时间戳，确保一致
            httpHeaders.set("X-Content-Sha256", signer.getLastContentSha256()); // 使用签名时的X-Content-Sha256，确保一致

            org.springframework.http.HttpEntity<String> entity = new org.springframework.http.HttpEntity<>(body, httpHeaders);
            // 火山管控面openAPI有流控限制（429 FlowLimitExceeded），遇到429等待2秒重试一次
            org.springframework.http.ResponseEntity<String> response = null;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    response = restTemplate.exchange(
                        url,
                        org.springframework.http.HttpMethod.POST,
                        entity,
                        String.class
                    );
                    break;
                } catch (org.springframework.web.client.HttpStatusCodeException hse) {
                    if (hse.getStatusCode().value() == 429 && attempt == 1) {
                        log.warn("火山余额查询触发流控(429)，等待2秒重试：name={}", account.getAccountName());
                        try {
                            Thread.sleep(2000);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            throw hse;
                        }
                    } else {
                        throw hse;
                    }
                }
            }

            String responseBody = response.getBody();
            log.info("火山引擎ARK余额查询响应：{}", responseBody);

            // 解析响应，提取免费额度信息
            if (responseBody != null) {
                // 解析FreeResourcePackItems（免费资源包剩余量）和InitialInferenceFreeUsage（初始免费推理额度）
                if (responseBody.contains("FreeResourcePackItems") || responseBody.contains("InitialInferenceFreeUsage")) {
                    try {
                        // 使用Jackson解析JSON
                        com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(responseBody);
                        com.fasterxml.jackson.databind.JsonNode items = root.at("/Result/Items");
                        if (items.isArray() && items.size() > 0) {
                            long seedreamFree = 0;    // 图中图（doubao-seedream系列）免费资源包剩余次数
                            long seedreamConsumed = 0;
                            long totalFree = 0;       // 全模型免费额度（token）
                            long totalConsumed = 0;
                            for (com.fasterxml.jackson.databind.JsonNode item : items) {
                                String modelName = item.has("FoundationModelName") ? item.get("FoundationModelName").asText("") : "";
                                boolean isSeedream = modelName.startsWith("doubao-seedream");
                                // 优先解析 FreeResourcePackItems（免费资源包：图中图次数）
                                com.fasterxml.jackson.databind.JsonNode packs = item.at("/FreeResourcePackItems");
                                if (packs != null && packs.isArray() && packs.size() > 0) {
                                    for (com.fasterxml.jackson.databind.JsonNode pack : packs) {
                                        long total = pack.has("Total") ? pack.get("Total").asLong(0) : 0;
                                        long consumed = pack.has("Consumed") ? pack.get("Consumed").asLong(0) : 0;
                                        if (pack.has("Remaining")) {
                                            long rem = pack.get("Remaining").asLong(0);
                                            if (isSeedream) {
                                                seedreamFree += rem;
                                            } else {
                                                totalFree += rem;
                                            }
                                        } else {
                                            if (isSeedream) {
                                                seedreamFree += total;
                                                seedreamConsumed += consumed;
                                            } else {
                                                totalFree += total;
                                                totalConsumed += consumed;
                                            }
                                        }
                                    }
                                }
                                // 再解析 InitialInferenceFreeUsage（初始免费推理额度，token数）
                                com.fasterxml.jackson.databind.JsonNode freeUsage = item.at("/InitialInferenceFreeUsage");
                                if (freeUsage != null && !freeUsage.isMissingNode()) {
                                    long total = freeUsage.has("Total") ? freeUsage.get("Total").asLong(0) : 0;
                                    long consumed = freeUsage.has("Consumed") ? freeUsage.get("Consumed").asLong(0) : 0;
                                    totalFree += total;
                                    totalConsumed += consumed;
                                }
                            }
                            // 优先返回图中图（seedream）免费剩余次数，让后台直接显示剩余调用量
                            long seedreamRemaining = seedreamFree - seedreamConsumed;
                            if (seedreamRemaining > 0) {
                                return seedreamRemaining + "次";
                            }
                            long remaining = totalFree - totalConsumed;
                            if (remaining > 0) {
                                // 转换为更友好的格式
                                if (remaining > 1000000) {
                                    return String.format("%.1fM", remaining / 1000000.0);
                                } else if (remaining > 1000) {
                                    return String.format("%.1fK", remaining / 1000.0);
                                } else {
                                    return String.valueOf(remaining);
                                }
                            }
                        }
                    } catch (Exception e) {
                        log.warn("解析ARK免费额度失败", e);
                    }
                }

                // 简单字符串解析作为后备
                if (responseBody.contains("Total") && responseBody.contains("Consumed")) {
                    try {
                        int totalStart = responseBody.indexOf("\"Total\":") + 8;
                        int totalEnd = responseBody.indexOf(",", totalStart);
                        if (totalEnd > totalStart) {
                            long total = Long.parseLong(responseBody.substring(totalStart, totalEnd).trim());
                            int consumedStart = responseBody.indexOf("\"Consumed\":") + 11;
                            int consumedEnd = responseBody.indexOf(",", consumedStart);
                            if (consumedEnd > consumedStart) {
                                long consumed = Long.parseLong(responseBody.substring(consumedStart, consumedEnd).trim());
                                long remaining = total - consumed;
                                if (remaining > 0) {
                                    if (remaining > 1000000) {
                                        return String.format("%.1fM", remaining / 1000000.0);
                                    } else if (remaining > 1000) {
                                        return String.format("%.1fK", remaining / 1000.0);
                                    } else {
                                        return String.valueOf(remaining);
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        log.warn("简单解析ARK免费额度失败", e);
                    }
                }
            }

            return "--";
        } catch (Exception e) {
            log.error("查询ARK模式账号余额失败", e);
            return "--";
        }
    }

    /**
     * 查询CV模式账号的余额
     */
    private String queryCvBalance(VolcAccount account) {
        try {
            // 构建查询参数
            String query = "Action=QueryAccountBalance&Version=2022-01-01";
            
            // 使用V4签名
            VolcSignerV4 signer = new VolcSignerV4(
                account.getAccessKey(),
                account.getSecretKey(),
                account.getRegion() != null ? account.getRegion() : "cn-north-1",
                "billing"
            );
            
            Map<String, String> headers = new HashMap<>();
            headers.put("host", "billing.volcengineapi.com");
            
            String authorization = signer.sign("GET", "/", query, "", headers);
            
            // 构建请求URL
            String url = "https://billing.volcengineapi.com/?" + query;
            
            // 发送HTTP请求
            RestTemplate restTemplate = new RestTemplate();
            org.springframework.http.HttpHeaders httpHeaders = new org.springframework.http.HttpHeaders();
            httpHeaders.set("Authorization", authorization);
            httpHeaders.set("Host", "billing.volcengineapi.com");
            httpHeaders.set("X-Date", signer.generateXDate());
            httpHeaders.set("X-Content-Sha256", "");
            
            org.springframework.http.HttpEntity<String> entity = new org.springframework.http.HttpEntity<>(httpHeaders);
            org.springframework.http.ResponseEntity<String> response = restTemplate.exchange(
                url,
                org.springframework.http.HttpMethod.GET,
                entity,
                String.class
            );
            
            String responseBody = response.getBody();
            log.info("火山引擎CV余额查询响应：{}", responseBody);
            
            // 解析响应，提取余额
            if (responseBody != null && responseBody.contains("Balance")) {
                int start = responseBody.indexOf("\"Balance\":") + 10;
                int end = responseBody.indexOf(",", start);
                if (end > start) {
                    return responseBody.substring(start, end).replace("\"", "");
                }
            }
            
            return "--";
        } catch (Exception e) {
            log.error("查询CV模式账号余额失败", e);
            return "--";
        }
    }
}
