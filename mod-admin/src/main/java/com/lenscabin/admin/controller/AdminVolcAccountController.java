package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.entity.VolcAccount;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.VolcAccountService;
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
import java.util.Optional;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * SaaS后台 - 模型配置（巡检模型供应商多渠道配置）
 *
 * 由原「火山引擎账号配置」改造而来（2026-10-20，设计稿视图D落地）：
 *   · 页面新增「巡检模型·供应商配置」卡片区：智云（聚合）模型 / 火山引擎 / 阿里千问模型 / 百度模型，
 *     支持多渠道并存、单选标记「当前使用」、可动态新增供应商。
 *   · 原火山引擎账号列表 / 切换 / 余额刷新 / 启用禁用 / AI 试戴调用 —— 全部保留、不受影响。
 *   · 供应商配置复用 lc_saas_config 表（configKey=geo.provider.*），与系统配置同源，无需建新表。
 */
@Controller
@RequestMapping("/admin/volc-accounts")
public class AdminVolcAccountController {

    private static final Logger log = LoggerFactory.getLogger(AdminVolcAccountController.class);

    /** 供应商配置在 lc_saas_config 的键前缀 */
    private static final String PROVIDER_PREFIX = "geo.provider.";
    /** 当前使用的供应商 key 存放键 */
    private static final String ACTIVE_KEY = "geo.provider.active";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final VolcAccountService volcAccountService;
    private final SaasConfigRepository saasConfigRepo;

    public AdminVolcAccountController(VolcAccountService volcAccountService,
                                      SaasConfigRepository saasConfigRepo) {
        this.volcAccountService = volcAccountService;
        this.saasConfigRepo = saasConfigRepo;
    }

    /**
     * 账号列表页面（改造后 = 模型配置页，火山账号列表保留在下方）
     */
    @GetMapping
    public String list(Model model) {
        // 自动刷新所有账号的余额
        try {
            volcAccountService.refreshAllBalances();
        } catch (Exception e) {
            log.error("自动刷新账号余额失败", e);
        }
        
        List<VolcAccount> accounts = volcAccountService.findAll();
        Optional<VolcAccount> activeAccount = volcAccountService.findActiveAccount();

        model.addAttribute("accounts", accounts);
        model.addAttribute("activeAccount", activeAccount.orElse(null));
        // 指标卡：口径为全量火山/巡检模型账号
        long enabledCount = 0;
        for (VolcAccount a : accounts) {
            if ("ACTIVE".equals(a.getStatus())) enabledCount++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("账号总数", accounts.size()),
                ListStats.stat("启用中", enabledCount, "ok"),
                ListStats.stat("已禁用", accounts.size() - enabledCount, "warn"),
                ListStats.stat("当前激活", activeAccount.isPresent() ? 1 : 0, "accent")
        ));
        model.addAttribute("pageTitle", "模型配置");
        return "admin/volc-accounts";
    }

    /**
     * 新增账号页面
     */
    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("account", new VolcAccount());
        model.addAttribute("pageTitle", "新增火山账号");
        return "admin/volc-account-form";
    }

    /**
     * 编辑账号页面
     */
    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        Optional<VolcAccount> accountOpt = volcAccountService.findById(id);
        if (accountOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("error", "账号不存在");
            return "redirect:/admin/volc-accounts";
        }

        model.addAttribute("account", accountOpt.get());
        model.addAttribute("pageTitle", "编辑火山账号");
        return "admin/volc-account-form";
    }

    /**
     * 保存账号
     */
    @PostMapping("/save")
    public String save(@ModelAttribute VolcAccount account, RedirectAttributes redirectAttributes) {
        try {
            VolcAccount saved = volcAccountService.save(account);
            redirectAttributes.addFlashAttribute("success", "账号保存成功：" + saved.getAccountName());
        } catch (Exception e) {
            log.error("保存火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "保存失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 删除账号
     */
    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            volcAccountService.delete(id);
            redirectAttributes.addFlashAttribute("success", "账号删除成功");
        } catch (Exception e) {
            log.error("删除火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "删除失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 切换激活账号
     */
    @PostMapping("/switch/{id}")
    public String switchAccount(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            VolcAccount account = volcAccountService.switchAccount(id);
            redirectAttributes.addFlashAttribute("success", "账号切换成功，当前使用：" + account.getAccountName());
        } catch (Exception e) {
            log.error("切换火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "切换失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 启用账号
     */
    @PostMapping("/enable/{id}")
    public String enable(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            volcAccountService.updateStatus(id, "ACTIVE");
            redirectAttributes.addFlashAttribute("success", "账号已启用");
        } catch (Exception e) {
            log.error("启用火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "启用失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 禁用账号
     */
    @PostMapping("/disable/{id}")
    public String disable(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            volcAccountService.updateStatus(id, "DISABLED");
            redirectAttributes.addFlashAttribute("success", "账号已禁用");
        } catch (Exception e) {
            log.error("禁用火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "禁用失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 测试账号连接
     */
    @GetMapping("/test/{id}")
    @ResponseBody
    public String testConnection(@PathVariable Long id) {
        boolean success = volcAccountService.testConnection(id);
        return success ? "连接测试成功" : "连接测试失败";
    }

    /**
     * 刷新账号余额
     */
    @PostMapping("/refresh-balance/{id}")
    public String refreshBalance(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            VolcAccount account = volcAccountService.refreshBalance(id);
            redirectAttributes.addFlashAttribute("success", "余额刷新成功：" + account.getAccountName() + "，余额：" + account.getBalance());
        } catch (Exception e) {
            log.error("刷新火山账号余额失败", e);
            redirectAttributes.addFlashAttribute("error", "余额刷新失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 测试接口：触发余额查询（不需要登录，用于调试）
     */
    @GetMapping("/admin.admin.test-balance")
    @ResponseBody
    public String testBalance() {
        try {
            log.info("测试接口：开始触发余额查询");
            volcAccountService.refreshAllBalances();
            log.info("测试接口：余额查询完成");
            return "余额查询已触发，请查看日志";
        } catch (Exception e) {
            log.error("测试接口：余额查询失败", e);
            return "余额查询失败：" + e.getMessage();
        }
    }

    /* ============================ 巡检模型·供应商配置（复用 lc_saas_config） ============================ */

    /**
     * 供应商配置读取（页面 JS 拉取渲染，脱敏显示）。
     * 存储：lc_saas_config
     *   · geo.provider.active = 当前使用供应商 key（如 model_seller / volc / qwen / baidu）
     *   · geo.provider.list   = JSON 数组 [{key,name,kind,apiKey,baseUrl,endpointId,models:[{name,code}]}, ...]
     * models（聚合模型列表，仅智云聚合渠道使用）原样透传，不做脱敏——模型名称与 ID 非密钥。
     */
    @GetMapping("/providers")
    @ResponseBody
    public Map<String, Object> providers() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            String listJson = configValue(PROVIDER_PREFIX + "list");
            String active = configValue(ACTIVE_KEY);
            List<Map<String, Object>> list = new ArrayList<>();
            if (!listJson.isEmpty()) {
                list = JSON.readValue(listJson, new TypeReference<List<Map<String, Object>>>() {});
            }
            /* 脱敏：apiKey / endpointId 只留后 4 位，其余打码（与系统配置页口径一致）；
               聚合模型列表 models[].apiKey（每模型独立密钥）同样脱敏 */
            for (Map<String, Object> p : list) {
                maskSecret(p, "apiKey");
                maskSecret(p, "endpointId");
                Object models = p.get("models");
                if (models instanceof List) {
                    for (Object mo : (List<?>) models) {
                        if (mo instanceof Map) maskSecret((Map<String, Object>) mo, "apiKey");
                    }
                }
            }
            r.put("list", list);
            r.put("active", active);
        } catch (Exception e) {
            log.error("读取供应商配置失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /**
     * 供应商配置保存（整表替换）。
     * body: { active: "model_seller", list: [{key,name,kind,apiKey,baseUrl,endpointId,models:[{name,code,apiKey}]}, ...] }
     * 规则：
     *   · active 必须指向 list 中的某个 key，否则拒绝（保证「当前使用」永远有实义）；
     *   · 已有 key 且 apiKey 传回的是脱敏串（****** 开头）→ 保留原值不回写，防止展示层覆盖真实密钥；
     *   · models（聚合模型列表）整体透传保存：智云聚合渠道下可配置多个模型（DeepSeek/MiniMax/阿里千问/豆包/Kimi/智谱），
     *     每个模型独立配置 API Key（对应聚合平台每模型一条密钥），多模型额度合并调用；models[].apiKey 同样受脱敏保护；
     *   · 原火山账号列表/切换/余额刷新/启用禁用完全不动。
     */
    @PostMapping("/providers/save")
    @ResponseBody
    public Map<String, Object> saveProviders(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            String active = body.get("active") == null ? "" : String.valueOf(body.get("active")).trim();
            Object raw = body.get("list");
            List<Map<String, Object>> list = new ArrayList<>();
            if (raw instanceof List) {
                for (Object o : (List<?>) raw) {
                    if (o instanceof Map) list.add(new LinkedHashMap<>((Map<String, Object>) o));
                }
            }
            if (list.isEmpty()) {
                r.put("success", false);
                r.put("error", "至少需要一个供应商");
                return r;
            }
            boolean hit = false;
            for (Map<String, Object> p : list) {
                if (active.equals(String.valueOf(p.get("key")))) { hit = true; break; }
            }
            if (!hit) {
                r.put("success", false);
                r.put("error", "「当前使用」必须指向列表中的某个供应商");
                return r;
            }
            /* 脱敏串保护：apiKey/endpointId 若以 ****** 开头则读取旧值保留；
               聚合模型列表 models[].apiKey 同样保护（每模型独立密钥） */
            Map<String, String> old = new LinkedHashMap<>();
            for (Map<String, Object> p : list) {
                String key = String.valueOf(p.get("key"));
                for (String f : new String[]{"apiKey", "endpointId"}) {
                    Object v = p.get(f);
                    if (v != null && String.valueOf(v).startsWith("******")) {
                        old.putIfAbsent(key + "|" + f, f);
                    }
                }
                Object models = p.get("models");
                if (models instanceof List) {
                    int mi = 0;
                    for (Object mo : (List<?>) models) {
                        if (mo instanceof Map) {
                            Object mv = ((Map<?, ?>) mo).get("apiKey");
                            if (mv != null && String.valueOf(mv).startsWith("******")) {
                                old.putIfAbsent(key + "|m" + mi, "m" + mi);
                            }
                            mi++;
                        }
                    }
                }
            }
            if (!old.isEmpty()) {
                List<Map<String, Object>> cur = new ArrayList<>();
                String listJson = configValue(PROVIDER_PREFIX + "list");
                if (!listJson.isEmpty()) cur = JSON.readValue(listJson, new TypeReference<List<Map<String, Object>>>() {});
                for (Map<String, Object> p : list) {
                    String key = String.valueOf(p.get("key"));
                    for (Map<String, Object> c : cur) {
                        if (key.equals(String.valueOf(c.get("key")))) {
                            if (old.containsKey(key + "|apiKey")) p.put("apiKey", String.valueOf(c.get("apiKey")));
                            if (old.containsKey(key + "|endpointId")) p.put("endpointId", String.valueOf(c.get("endpointId")));
                            Object newModels = p.get("models");
                            Object oldModels = c.get("models");
                            if (newModels instanceof List && oldModels instanceof List) {
                                List<?> nl = (List<?>) newModels;
                                List<?> ol = (List<?>) oldModels;
                                for (int i = 0; i < nl.size(); i++) {
                                    if (old.containsKey(key + "|m" + i) && i < ol.size()
                                            && nl.get(i) instanceof Map && ol.get(i) instanceof Map) {
                                        ((Map<String, Object>) nl.get(i)).put("apiKey",
                                                String.valueOf(((Map<?, ?>) ol.get(i)).get("apiKey")));
                                    }
                                }
                            }
                        }
                    }
                }
            }
            setConfig(PROVIDER_PREFIX + "list", JSON.writeValueAsString(list));
            setConfig(ACTIVE_KEY, active);
            // 保存后立即刷新运行态：智云聚合（model_seller）→ 试戴/脸型服务切换智云密钥；火山 → 沿用火山账号
            try {
                volcAccountService.initActiveAccount();
            } catch (Exception e) {
                log.warn("保存后刷新运行态配置失败（不影响已保存数据）: {}", e.getMessage());
            }
            r.put("saved", list.size());
            r.put("active", active);
        } catch (Exception e) {
            log.error("保存供应商配置失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /** 读取 lc_saas_config 某键值（不存在返回空串） */
    private String configValue(String key) {
        try {
            Optional<SaasConfig> c = saasConfigRepo.findByConfigKey(key);
            return c.map(SaasConfig::getConfigValue).orElse("");
        } catch (Exception e) {
            return "";
        }
    }

    /** 写入 lc_saas_config（存在则更新，不存在则新增） */
    private void setConfig(String key, String value) {
        SaasConfig cfg = saasConfigRepo.findByConfigKey(key).orElseGet(() -> {
            SaasConfig c = new SaasConfig();
            c.setConfigKey(key);
            return c;
        });
        cfg.setConfigValue(value);
        cfg.setUpdatedAt(LocalDateTime.now());
        saasConfigRepo.save(cfg);
    }

    /** 脱敏字段：空值不动；长度<=4 全打码；否则 ****** + 后4位 */
    private static void maskSecret(Map<String, Object> p, String field) {
        Object v = p.get(field);
        if (v == null) return;
        String s = String.valueOf(v);
        if (s.trim().isEmpty()) return;
        p.put(field, s.length() <= 4 ? "******" : "******" + s.substring(s.length() - 4));
    }

    /** 截断错误消息（避免把堆栈细节回显到页面） */
    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
