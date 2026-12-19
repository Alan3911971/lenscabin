package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * SaaS系统配置读取服务
 * 从lc_saas_config表读取配置项，供各业务服务使用
 */
@Service
public class SaasConfigService {

    private final SaasConfigRepository configRepo;

    public SaasConfigService(SaasConfigRepository configRepo) {
        this.configRepo = configRepo;
    }

    public String get(String key) {
        return configRepo.findByConfigKey(key)
                .map(SaasConfig::getConfigValue)
                .orElse("");
    }

    public String get(String key, String defaultValue) {
        String val = get(key);
        return val.isEmpty() ? defaultValue : val;
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(get(key));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public double getDouble(String key, double defaultValue) {
        try {
            return Double.parseDouble(get(key));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * 获取指定前缀的所有配置
     */
    public Map<String, String> getByPrefix(String prefix) {
        return configRepo.findAll().stream()
                .filter(c -> c.getConfigKey() != null && c.getConfigKey().startsWith(prefix))
                .collect(Collectors.toMap(SaasConfig::getConfigKey, c -> c.getConfigValue() != null ? c.getConfigValue() : ""));
    }
}
