package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.ConfigUpsertPolicy;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.util.ListStats;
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
        // `.key` 后缀（如 tryon.zy.candN.key）同样是密钥行；必须与 fragments/config-row.html 的 isSecret 保持一致
        if (key.endsWith(".key")) return true;
        // geo.provider.list 是内嵌多把模型 apiKey 的 JSON，整体按密钥行处理（坑：曾以明文渲染 7 把 key）
        if (key.contains("geo.provider.list")) return true;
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

    /**
     * 展示分组：库中已存在的键按前缀归组；P2 起把试戴主备治理（{@code tryon.*} / {@code volc.tryon.*}）
     * 单独成组，使「主块/备块/降级参数」与火山静态凭证分开展示。
     *
     * <p>package-private 以便离线单测直接断言归组结果（不启 Spring、不连库）。</p>
     */
    static String groupOf(String key) {
        if (key == null) return "其他";
        if (key.startsWith("quota.")) return "额度配置";
        // 必须早于 huoshan./volcengine. 判断：volc.tryon.* 与 volcengine.* 是不同前缀，但顺序写错会误归组
        if (key.startsWith("tryon.") || key.startsWith("volc.tryon.")) return "试戴主备治理";
        if (key.startsWith("huoshan.")) return "火山引擎";
        if (key.startsWith("volcengine.")) return "火山引擎";
        if (key.startsWith("payment.")) return "支付配置";
        if (key.startsWith("mail.")) return "邮件配置";
        if (key.startsWith("aliyun.")) return "阿里云配置";
        if (key.startsWith("ai.")) return "AI配置";
        return "其他";
    }

    @GetMapping
    public String list(Model model) {
        List<SaasConfig> configs = configRepo.findAll();
        if (configs.isEmpty()) {
            initDefaultConfig();
            configs = configRepo.findAll();
        }
        // S2 §6：先用未脱敏原值解析候选梯队（keyRef 解引用），再进入掩码循环
        Map<String, String> rawAll = new LinkedHashMap<>();
        for (SaasConfig c : configs) {
            rawAll.put(c.getConfigKey(), c.getConfigValue() == null ? "" : c.getConfigValue());
        }
        model.addAttribute("tryonLadder", buildTryonLadder(rawAll));

        // 按分组整理
        Map<String, Map<String, SaasConfig>> groups = new LinkedHashMap<>();
        // MASK-002: 原始值缓存,供模板 hidden 字段回写 (key -> raw value)
        Map<String, String> rawValues = new LinkedHashMap<>();
        for (SaasConfig c : configs) {
            String group = groupOf(c.getConfigKey());
            groups.computeIfAbsent(group, k -> new LinkedHashMap<>());
            // MASK-002: 敏感字段 configValue 脱敏, 原始值缓存到 rawValues
            if (isSecret(c.getConfigKey())) {
                rawValues.put(c.getConfigKey(), c.getConfigValue() == null ? "" : c.getConfigValue());
                c.setConfigValue(mask(c.getConfigValue()));
            }
            groups.get(group).put(c.getConfigKey(), c);
        }

        // P2：白名单已登记但库中尚无行的键 → 渲染为「未初始化」草稿行。
        // 这样运维不必先手工 SQL 建档：保存时 ConfigUpsertPolicy 走 G2 精确命中白名单首次 insert。
        // 只补登记键，不做前缀通配；草稿行的值恒为空串（不伪造任何默认值，缺省语义仍由服务层代码决定）。
        java.util.Set<String> draftKeys = new java.util.LinkedHashSet<>();
        for (String k : ConfigUpsertPolicy.allowedNewKeys()) {
            boolean exists = groups.values().stream().anyMatch(m -> m.containsKey(k));
            if (exists) continue;
            SaasConfig draft = new SaasConfig();
            draft.setConfigKey(k);
            draft.setConfigValue("");
            draft.setDescription(ConfigUpsertPolicy.descriptionOf(k));
            groups.computeIfAbsent(groupOf(k), x -> new LinkedHashMap<>()).put(k, draft);
            draftKeys.add(k);
        }

        // 指标卡：口径为全量配置项（含白名单登记但库中尚无行的待补键），不受下方表单编辑影响
        int totalKeys = 0;
        for (Map<String, SaasConfig> g : groups.values()) {
            totalKeys += g.size();
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("配置项总数", totalKeys),
                ListStats.stat("配置分组", groups.size()),
                ListStats.stat("敏感项（已脱敏）", rawValues.size(), "accent"),
                ListStats.stat("待补键", draftKeys.size(), draftKeys.isEmpty() ? "ok" : "warn")
        ));
        model.addAttribute("groups", groups);
        model.addAttribute("rawValues", rawValues);
        model.addAttribute("draftKeys", draftKeys);
        model.addAttribute("pageTitle", "系统配置");
        return "admin/saas-config";
    }

    /**
     * S2 §6：解析 {@code tryon.candidates.json} 为候选梯队展示行（只读，不改库）。
     * keyRef 解引用用未脱敏原值；对外只暴露 key 尾号 4 位与存在性，绝不回传明文。
     * 展示全部行（含被排除的，标注排除原因），键缺失 / JSON 非法 → 空表（页面显示「未配置」），不抛错。
     */
    private List<Map<String, Object>> buildTryonLadder(Map<String, String> rawAll) {
        String raw = rawAll.get("tryon.candidates.json");
        if (raw == null || raw.isBlank()) {
            return new ArrayList<>();
        }
        return toLadderRows(raw, rawAll);
    }

    /** 解析全部行（含被排除的），标注 usable 与排除原因。 */
    private List<Map<String, Object>> toLadderRows(String raw, Map<String, String> rawAll) {
        List<Map<String, Object>> rows = new ArrayList<>();
        try {
            com.fasterxml.jackson.databind.JsonNode arr =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
            if (!arr.isArray()) return rows;
            // 后台供应商模型清单：默认智云 → model_seller 下的 apiKey；默认火山 → volc 下的 apiKey
            Map<String, Map<String, String>> providerModels = parseProviderModels(rawAll.get("geo.provider.list"));
            boolean volcDefault = !"model_seller".equals(rawAll.getOrDefault("geo.provider.active", "").trim());
            Map<String, String> defaultVendorModels = providerModels.getOrDefault(
                    volcDefault ? "volc" : "model_seller", Map.of());
            for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                Map<String, Object> row = new LinkedHashMap<>();
                int order = n.path("order").asInt(0);
                String code = n.path("code").asText("");
                String keyRef = n.path("keyRef").asText("");
                String provider = n.path("provider").asText("");
                boolean enabled = n.path("enabled").asBoolean(false);
                boolean verified = n.path("verified").asBoolean(false);
                boolean volc = isVolcProvider(provider);
                // 凭证三级回落（与 8081 运行期一致）：本家后台配置 → 候选独立 keyRef → 缺
                String cfgKey = providerModels.getOrDefault(volc ? "volc" : "model_seller", Map.of())
                        .get(code.trim().toLowerCase(java.util.Locale.ROOT));
                String candKey = keyRef.isBlank() ? null : rawAll.get(keyRef);
                String effKey = !isBlank(cfgKey) ? cfgKey : (!isBlank(candKey) ? candKey : null);
                boolean keyPresent = !isBlank(effKey);
                String keySource = !isBlank(cfgKey) ? "后台供应商配置"
                        : (!isBlank(candKey) ? "候选独立 key" : "缺凭证");
                // 与默认供应商不同家的候选，运行期会被直接跳过（D5 不跨钱包）
                boolean crossVendor = !provider.isBlank() && volc != volcDefault;
                boolean usable = enabled && verified && !code.isBlank() && keyPresent && !crossVendor;
                String reason = "";
                if (!enabled) reason = "enabled=false";
                else if (!verified) reason = "verified=false（未实测）";
                else if (code.isBlank()) reason = "code 为空";
                else if (!keyPresent) reason = "无凭证（后台未配该模型且无 keyRef）";
                else if (crossVendor) reason = "与当前默认供应商不同家，运行期跳过";
                row.put("order", order);
                row.put("code", code);
                row.put("provider", provider.isBlank() ? (volcDefault ? "volc(跟随默认)" : "zhiyun(跟随默认)") : provider);
                row.put("protocol", n.path("protocol").asText("ark"));
                row.put("keyRef", keyRef);
                row.put("keySource", keySource);
                row.put("keyTail", keyPresent ? "尾号 " + effKey.substring(Math.max(0, effKey.length() - 4)) : "未配置");
                row.put("usable", usable);
                row.put("reason", reason);
                rows.add(row);
            }
        } catch (Exception e) {
            log.warn("tryonLadder render parse failed: {}", e.getMessage());
        }
        return rows;
    }

    /** {@code geo.provider.list} → providerKey → (小写 code → apiKey)。非法/缺失返回空表，不抛错。 */
    private Map<String, Map<String, String>> parseProviderModels(String raw) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) return out;
        try {
            com.fasterxml.jackson.databind.JsonNode arr =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
            if (!arr.isArray()) return out;
            for (com.fasterxml.jackson.databind.JsonNode p : arr) {
                String pk = p.path("key").asText("");
                if (pk.isBlank()) continue;
                Map<String, String> models = new LinkedHashMap<>();
                for (com.fasterxml.jackson.databind.JsonNode m : p.path("models")) {
                    String code = m.path("code").asText("");
                    String key = m.path("apiKey").asText("");
                    if (!code.isBlank() && !key.isBlank()) {
                        models.put(code.trim().toLowerCase(java.util.Locale.ROOT), key.trim());
                    }
                }
                out.put(pk.trim().toLowerCase(java.util.Locale.ROOT), models);
            }
        } catch (Exception e) {
            log.warn("geo.provider.list render parse failed: {}", e.getMessage());
        }
        return out;
    }

    private static boolean isVolcProvider(String provider) {
        if (provider == null) return false;
        String p = provider.trim().toLowerCase(java.util.Locale.ROOT);
        return "volc".equals(p) || "ark".equals(p) || "huoshan".equals(p) || "volcengine".equals(p);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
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
