package com.lenscabin.saas.config;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.entity.VolcAccount;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.repository.VolcAccountRepository;
import com.lenscabin.saas.service.FaceAnalyzerService;
import com.lenscabin.saas.service.HuoshanTryonService;
import com.lenscabin.saas.service.VolcAccountService;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.Optional;

/**
 * 火山引擎配置加载器
 *
 * 启动时自动配置 HuoshanTryonService 和 FaceAnalyzerService。
 * Key 优先级: 数据库激活账号 > 环境变量 > application.yml > SaasConfig 数据库表
 */
@Component
public class HuoshanConfigLoader {

    private static final Logger log = LoggerFactory.getLogger(HuoshanConfigLoader.class);

    private final HuoshanTryonService huoshanTryonService;
    private final FaceAnalyzerService faceAnalyzerService;
    private final SaasConfigRepository configRepo;
    private final VolcAccountRepository volcAccountRepository;
    private final VolcAccountService volcAccountService;

    @Value("${volcengine.access-key:}")
    private String accessKey;

    @Value("${volcengine.secret-key:}")
    private String secretKey;

    @Value("${volcengine.region:cn-north-1}")
    private String region;

    @Value("${volcengine.ark-api-key:}")
    private String arkApiKey;

    @Value("${volcengine.ark-model:}")
    private String arkModel;

    public HuoshanConfigLoader(HuoshanTryonService huoshanTryonService,
                                FaceAnalyzerService faceAnalyzerService,
                                SaasConfigRepository configRepo,
                                VolcAccountRepository volcAccountRepository,
                                VolcAccountService volcAccountService) {
        this.huoshanTryonService = huoshanTryonService;
        this.faceAnalyzerService = faceAnalyzerService;
        this.configRepo = configRepo;
        this.volcAccountRepository = volcAccountRepository;
        this.volcAccountService = volcAccountService;
    }

    @PostConstruct
    public void init() {
        // 设置VolcAccountService到HuoshanTryonService，用于自动切换账号
        huoshanTryonService.setVolcAccountService(volcAccountService);
        log.info("HuoshanTryonService已设置VolcAccountService，启用自动切换账号功能");

        // 0. 优先从数据库加载激活的火山账号配置
        Optional<VolcAccount> activeAccountOpt = volcAccountRepository.findByActiveTrue();
        if (activeAccountOpt.isPresent()) {
            VolcAccount account = activeAccountOpt.get();
            log.info("从数据库加载激活的火山账号配置：name={}, type={}", account.getAccountName(), account.getAccountType());

            if ("ARK".equals(account.getAccountType())) {
                // ARK模式
                huoshanTryonService.configureArk(account.getArkApiKey(), account.getArkModel());
                log.info("HuoshanTryonService configured via db active account (ARK mode, model={})", account.getArkModel());
                // 配置脸型分析服务
                if (account.getVisionModel() != null && !account.getVisionModel().isBlank()) {
                    faceAnalyzerService.configureArk(account.getArkApiKey(), account.getVisionModel());
                } else {
                    faceAnalyzerService.configureArk(account.getArkApiKey(), null);
                }
                log.info("FaceAnalyzerService configured via db active account (vision model={})",
                        account.getVisionModel() != null && !account.getVisionModel().isBlank() ? account.getVisionModel() : "default");
            } else {
                // CV模式
                huoshanTryonService.configure(account.getAccessKey(), account.getSecretKey(), account.getRegion());
                log.info("HuoshanTryonService configured via db active account (CV mode, region={})", account.getRegion());
            }
        } else {
            // 1. 优先环境变量
            String ak = System.getenv("VOLC_ACCESS_KEY");
            String sk = System.getenv("VOLC_SECRET_KEY");
            String source = "env";

            // 2. 其次 application.yml
            if (ak == null || ak.isBlank()) {
                ak = accessKey;
                source = "yml";
            }
            if (sk == null || sk.isBlank()) {
                sk = secretKey;
            }

            // 3. 最后 SaaS 后台 (DB 表 lc_saas_config)
            if ((ak == null || ak.isBlank() || sk == null || sk.isBlank())) {
                Optional<SaasConfig> akCfg = configRepo.findByConfigKey("huoshan.access_key");
                Optional<SaasConfig> skCfg = configRepo.findByConfigKey("huoshan.secret_key");
                if (akCfg.isPresent() && skCfg.isPresent()) {
                    String dbAk = akCfg.get().getConfigValue();
                    String dbSk = skCfg.get().getConfigValue();
                    if (dbAk != null && !dbAk.isBlank()) ak = dbAk;
                    if (dbSk != null && !dbSk.isBlank()) sk = dbSk;
                    source = "db";
                }
            }

            // Ark Bearer Token 模式优先
            String ark = System.getenv("VOLC_ARK_API_KEY");
            String arkSource = "env";
            if (ark == null || ark.isBlank()) { ark = arkApiKey; arkSource = "yml"; }
            String arkModel = this.arkModel;
            if (ark == null || ark.isBlank()) {
                Optional<SaasConfig> arkCfg = configRepo.findByConfigKey("huoshan.ark_api_key");
                if (arkCfg.isPresent() && arkCfg.get().getConfigValue() != null && !arkCfg.get().getConfigValue().isBlank()) {
                    ark = arkCfg.get().getConfigValue();
                    arkSource = "db";
                }
            }
            if (arkModel == null || arkModel.isBlank()) {
                Optional<SaasConfig> modelCfg = configRepo.findByConfigKey("huoshan.ark_model");
                if (modelCfg.isPresent() && modelCfg.get().getConfigValue() != null) arkModel = modelCfg.get().getConfigValue();
            }

            // 视觉模型 (脸型分析)
            String visionModel = "";
            Optional<SaasConfig> vmCfg = configRepo.findByConfigKey("huoshan.ark_vision_model");
            if (vmCfg.isPresent() && vmCfg.get().getConfigValue() != null && !vmCfg.get().getConfigValue().isBlank()) {
                visionModel = vmCfg.get().getConfigValue();
            }

            // 百度 AI 人脸检测 (免费额度, 优先于 Ark 视觉模型)
            String baiduKey = "";
            String baiduSecret = "";
            Optional<SaasConfig> baiduKeyCfg = configRepo.findByConfigKey("baidu.api_key");
            Optional<SaasConfig> baiduSecretCfg = configRepo.findByConfigKey("baidu.secret_key");
            if (baiduKeyCfg.isPresent() && baiduKeyCfg.get().getConfigValue() != null) {
                baiduKey = baiduKeyCfg.get().getConfigValue();
            }
            if (baiduSecretCfg.isPresent() && baiduSecretCfg.get().getConfigValue() != null) {
                baiduSecret = baiduSecretCfg.get().getConfigValue();
            }
            if (baiduKey != null && !baiduKey.isBlank() && baiduSecret != null && !baiduSecret.isBlank()) {
                faceAnalyzerService.configureBaidu(baiduKey, baiduSecret);
                log.info("FaceAnalyzerService Baidu face detect configured via db");
            }

            if (ark != null && !ark.isBlank()) {
                huoshanTryonService.configureArk(ark, arkModel);
                log.info("HuoshanTryonService configured via {} (ARK Bearer mode, model={})", arkSource, arkModel);
                // 同时配置脸型分析服务
                faceAnalyzerService.configureArk(ark, visionModel);
                log.info("FaceAnalyzerService configured via {} (vision model={})", arkSource,
                         visionModel.isBlank() ? "default" : visionModel);
            } else if (ak != null && !ak.isBlank() && sk != null && !sk.isBlank()) {
                huoshanTryonService.configure(ak, sk, region);
                log.info("HuoshanTryonService configured via {} (region={})", source, region);
            } else {
                log.warn("HuoshanTryonService NOT configured - running in SIMULATION mode. " +
                         "Set VOLC_ACCESS_KEY / VOLC_SECRET_KEY env vars, or volcengine.* in application.yml, " +
                         "or huoshan.access_key/secret_key in SaaS Backend, or configure active account in 火山账号配置");
            }
        }

        // 智云聚合桥接（最后执行，覆盖火山配置）：SaaS配置默认供应商为 model_seller 时切换智云密钥；否则保持火山
        volcAccountService.initActiveAccount();
    }
}
