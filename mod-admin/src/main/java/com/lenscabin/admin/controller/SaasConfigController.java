package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.ConfigUpsertPolicy;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SaaS系统配置管理
 */
@Controller
@RequestMapping("/admin/saas/config")
public class SaasConfigController {

    private static final Logger log = LoggerFactory.getLogger(SaasConfigController.class);

    private final SaasConfigRepository configRepo;

    public SaasConfigController(SaasConfigRepository configRepo) {
        this.configRepo = configRepo;
    }

    /**
     * 敏感关键字并集：命中任一即在 list 返回时掩码，并把原值缓存进 rawValues 供模板 hidden 回写。
     * 必须与 fragments/config-row.html 的 isSecret 关键词完全一致；若两侧错位（后端掩码而模板按普通明文框提交），
     * 保存时会把掩码值（******末4位）当真值写回库中，造成真实凭证被覆盖。
     */
    private static final String[] SECRET_KEYWORDS = {"secret_key", "api_key", "password", "private_key", "token", "mch_id", "mch_key"};

    /** 判断 configKey 是否需要脱敏 */
    private static boolean isSecret(String key) {
        if (key == null) return false;
        for (String k : SECRET_KEYWORDS) {
            if (key.contains(k)) return true;
        }
        return false;
    }

    /** MASK-002 脱敏: null 保空, blank 保空; 否则 mask (后 4 位, 长度<=4 全打码) */
    private static String mask(String v) {
        if (v == null) return null;
        if (v.trim().isEmpty()) return v;
        if (v.length() <= 4) return "******";
        return "******" + v.substring(v.length() - 4);
    }

    @GetMapping
    public String list(Model model) {
        List<SaasConfig> configs = configRepo.findAll();
        if (configs.isEmpty()) {
            initDefaultConfig();
            configs = configRepo.findAll();
        }
        // 按分组整理
        Map<String, Map<String, SaasConfig>> groups = new LinkedHashMap<>();
        // MASK-002: 原始值缓存,供模板 hidden 字段回写 (key -> raw value)
        Map<String, String> rawValues = new LinkedHashMap<>();
        for (SaasConfig c : configs) {
            String group = "其他";
            if (c.getConfigKey().startsWith("quota.")) group = "额度配置";
            else if (c.getConfigKey().startsWith("huoshan.")) group = "火山引擎";
            else if (c.getConfigKey().startsWith("volcengine.")) group = "火山引擎";
            else if (c.getConfigKey().startsWith("payment.")) group = "支付配置";
            else if (c.getConfigKey().startsWith("mail.")) group = "邮件配置";
            else if (c.getConfigKey().startsWith("aliyun.")) group = "阿里云配置";
            else if (c.getConfigKey().startsWith("ai.")) group = "AI配置";

            groups.computeIfAbsent(group, k -> new LinkedHashMap<>());
            // MASK-002: 敏感字段 configValue 脱敏, 原始值缓存到 rawValues
            if (isSecret(c.getConfigKey())) {
                rawValues.put(c.getConfigKey(), c.getConfigValue() == null ? "" : c.getConfigValue());
                c.setConfigValue(mask(c.getConfigValue()));
            }
            groups.get(group).put(c.getConfigKey(), c);
        }
        model.addAttribute("groups", groups);
        model.addAttribute("rawValues", rawValues);
        model.addAttribute("pageTitle", "系统配置");
        return "admin/saas-config";
    }

    @PostMapping("/save")
    public String save(@RequestParam Map<String, String> params, RedirectAttributes ra) {
        List<String> rejectedNewKeys = new ArrayList<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (!entry.getKey().startsWith("config_")) {
                continue;
            }
            String key = entry.getKey().substring(7);
            String value = entry.getValue();
            SaasConfig existing = configRepo.findByConfigKey(key).orElse(null);
            ConfigUpsertPolicy.Decision decision = ConfigUpsertPolicy.decide(key, existing != null);
            if (decision == ConfigUpsertPolicy.Decision.UPDATE_EXISTING) {
                // G1 更新闸门：既有行一律更新，不做白名单拦截，保证既有键零回归
                existing.setConfigValue(value);
                existing.setUpdatedAt(LocalDateTime.now());
                configRepo.save(existing);
            } else if (decision == ConfigUpsertPolicy.Decision.INSERT_NEW) {
                // G2 新建闸门：仅精确命中白名单才首次落库；description 来自策略登记，不写代码默认值
                SaasConfig created = new SaasConfig();
                created.setConfigKey(key);
                created.setConfigValue(value);
                created.setDescription(ConfigUpsertPolicy.descriptionOf(key));
                created.setUpdatedAt(LocalDateTime.now());
                configRepo.save(created);
            } else {
                // 未登记的新键：不 insert、不抛错、不中断其它键；仅记录键名（绝不记录 value，避免密钥进日志）
                rejectedNewKeys.add(key);
            }
        }
        if (!rejectedNewKeys.isEmpty()) {
            log.warn("config.upsert.rejected unlisted new keys skipped (not inserted): {}", rejectedNewKeys);
        }
        ra.addFlashAttribute("success", "配置已保存");
        return "redirect:/admin/saas/config";
    }

    private void initDefaultConfig() {
        Map<String, String[]> defaults = Map.ofEntries(
            Map.entry("quota.tryon.price", new String[]{"0.05", "图生图试戴单价(元/次)"}),
            Map.entry("quota.model.price", new String[]{"0.0001", "模型Token单价(元/token)"}),
            Map.entry("huoshan.access_key", new String[]{"", "火山引擎AccessKey"}),
            Map.entry("huoshan.secret_key", new String[]{"", "火山引擎SecretKey"}),
            Map.entry("huoshan.ark_api_key", new String[]{"", "火山方舟Ark API Key(Bearer Token)"}),
            Map.entry("huoshan.ark_model", new String[]{"doubao-seedream-4-0-250828", "火山方舟图片生成模型"}),
            Map.entry("huoshan.ark_endpoint", new String[]{"https://ark.cn-beijing.volces.com/api/v3", "火山方舟API端点"}),
            Map.entry("payment.wechat.mch_id", new String[]{"", "微信支付商户号"}),
            Map.entry("payment.wechat.api_key", new String[]{"", "微信支付APIv3密钥"}),
            Map.entry("payment.alipay.app_id", new String[]{"", "支付宝APP_ID"}),
            Map.entry("payment.alipay.private_key", new String[]{"", "支付宝应用私钥"}),
            Map.entry("mail.smtp.host", new String[]{"smtp.qq.com", "SMTP服务器地址"}),
            Map.entry("mail.smtp.port", new String[]{"587", "SMTP端口"}),
            Map.entry("mail.username", new String[]{"", "发件人邮箱"}),
            Map.entry("mail.password", new String[]{"", "邮箱授权码"}),
            Map.entry("aliyun.access_key", new String[]{"", "阿里云AccessKey"}),
            Map.entry("aliyun.secret_key", new String[]{"", "阿里云SecretKey"}),
            Map.entry("ai.api_url", new String[]{"http://127.0.0.1:53682/v1/chat/completions", "AI模型API地址"}),
            Map.entry("ai.api_key", new String[]{"", "AI模型API密钥"})
        );
        for (Map.Entry<String, String[]> e : defaults.entrySet()) {
            SaasConfig config = new SaasConfig();
            config.setConfigKey(e.getKey());
            config.setConfigValue(e.getValue()[0]);
            config.setDescription(e.getValue()[1]);
            configRepo.save(config);
        }
    }
}
