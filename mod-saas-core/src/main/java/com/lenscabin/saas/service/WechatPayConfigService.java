package com.lenscabin.saas.service;

import com.lenscabin.common.entity.WechatPayConfig;
import com.lenscabin.common.repository.WechatPayConfigRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * 微信支付配置服务
 */
@Service
public class WechatPayConfigService {
    private final WechatPayConfigRepository configRepository;

    public WechatPayConfigService(WechatPayConfigRepository configRepository) {
        this.configRepository = configRepository;
    }

    public List<WechatPayConfig> findAll() {
        return configRepository.findAll();
    }

    public Optional<WechatPayConfig> findById(Long id) {
        return configRepository.findById(id);
    }

    public Optional<WechatPayConfig> findEnabled() {
        return configRepository.findByEnabledTrue();
    }

    @Transactional
    public WechatPayConfig save(WechatPayConfig config) {
        return configRepository.save(config);
    }

    @Transactional
    public WechatPayConfig update(Long id, WechatPayConfig config) {
        WechatPayConfig existing = configRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("微信支付配置不存在"));
        existing.setMchId(config.getMchId());
        existing.setApiCert(config.getApiCert());
        existing.setApiCertRequest(config.getApiCertRequest());
        existing.setApiV2Key(config.getApiV2Key());
        existing.setApiV3Key(config.getApiV3Key());
        existing.setPubKeyId(config.getPubKeyId());
        existing.setWechatPayPublicKey(config.getWechatPayPublicKey());
        existing.setEnabled(config.getEnabled());
        existing.setRemark(config.getRemark());
        return configRepository.save(existing);
    }

    @Transactional
    public void delete(Long id) {
        configRepository.deleteById(id);
    }

    @Transactional
    public void setEnabled(Long id, boolean enabled) {
        WechatPayConfig config = configRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("微信支付配置不存在"));
        // 如果启用新的配置，先禁用其他配置
        if (enabled) {
            configRepository.findAll().forEach(c -> {
                if (!c.getId().equals(id)) {
                    c.setEnabled(false);
                    configRepository.save(c);
                }
            });
        }
        config.setEnabled(enabled);
        configRepository.save(config);
    }
}
