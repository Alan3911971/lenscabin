package com.lenscabin.saas.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ServiceConfigInitializer {

    private static final Logger log = LoggerFactory.getLogger(ServiceConfigInitializer.class);

    private final SaasConfigService config;
    private final EmailMarketingService emailService;
    private final VoiceCallService voiceCallService;

    public ServiceConfigInitializer(SaasConfigService config,
                                     EmailMarketingService emailService,
                                     VoiceCallService voiceCallService) {
        this.config = config;
        this.emailService = emailService;
        this.voiceCallService = voiceCallService;
    }

    @PostConstruct
    public void init() {
        log.info("正在从系统配置表加载配置到各业务服务...");

        // 1. 邮件服务配置
        String mailHost = config.get("mail.smtp.host", "smtp.qq.com");
        int mailPort = config.getInt("mail.smtp.port", 587);
        String mailUser = config.get("mail.username", "");
        String mailPass = config.get("mail.password", "");
        if (!mailUser.isEmpty() && !mailPass.isEmpty()) {
            emailService.configure(mailHost, mailPort, mailUser, mailPass, "LensCabin");
            log.info("  邮件服务已配置: {}", mailUser);
        }

        // 2. 语音服务配置
        String aliAk = config.get("aliyun.access_key", "");
        String aliSk = config.get("aliyun.secret_key", "");
        if (!aliAk.isEmpty() && !aliSk.isEmpty()) {
            voiceCallService.configure(aliAk, aliSk, "TTS_001", "01012345678");
            log.info("  语音服务已配置");
        }

        log.info("系统配置加载完成");
    }
}
