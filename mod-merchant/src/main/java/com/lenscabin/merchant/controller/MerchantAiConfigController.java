package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * AI 数字员工中心 — 配置接口（2026-10-21 从 MerchantAiCenterController 拆分）。
 *
 * <p>原 /merchant/api/ai/config* 系列端点：品牌信息、商品数据、提示词模板、AI 模型配置。
 * 继承 AiCenterBaseController 复用 jdbc 与工具方法（cfgOr/setCfg/maskKey/requireLogin 等）。
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class MerchantAiConfigController extends AiCenterBaseController {

    public MerchantAiConfigController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                      ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        super(jdbc, runner, schedulerProvider);
    }

    /** 配置页数据：品牌信息 / 商品数据 / 提示词模板 / AI 模型配置 */
    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;

            /* ---- 品牌信息（lc_saas_config，键前缀 ai.brand.） ---- */
            Map<String, Object> brand = new LinkedHashMap<>();
            brand.put("name", cfgOr("ai.brand.name", "LensCabin"));
            brand.put("industry", cfgOr("ai.brand.industry", "眼镜 / 光学 / 视光健康"));
            brand.put("positioning", cfgOr("ai.brand.positioning", "专业配镜 · 全链路新零售"));
            brand.put("audience", cfgOr("ai.brand.audience", "近视人群 / 时尚人群 / 儿童家长"));
            brand.put("description", cfgOr("ai.brand.description",
                    "LensCabin 是面向眼镜行业的全链路新零售品牌，提供专业验光配镜、近视镜、太阳镜、儿童防控镜片等产品与服务，"
                            + "覆盖线上商城与门店体验。"));
            brand.put("site", cfgOr("ai.brand.site", "https://lenscabin.com"));
            brand.put("inited", !cfgOr("ai.brand.name", "").isEmpty());
            brand.put("savedAt", cfgOr("ai.brand.savedAt", ""));
            r.put("brand", brand);

            /* ---- 商品数据（真实：lc_merchant_product） ---- */
            String enabledCsv = cfgOr("ai.enabled.products", "");
            Set<Long> enabled = new LinkedHashSet<>();
            if (!enabledCsv.isEmpty()) {
                for (String s : enabledCsv.split(",")) {
                    try { enabled.add(Long.parseLong(s.trim())); } catch (Exception ignore) { }
                }
            }
            List<Map<String, Object>> plist = jdbc.queryForList(
                    "SELECT id, name, IFNULL(product_category,'未分类') AS cat, IFNULL(retail_price,0) AS price, "
                            + "IFNULL(spec_json,'') AS spec, IFNULL(stock,0) AS stock, IFNULL(product_no,'') AS pno "
                            + "FROM lc_merchant_product WHERE factory_id = ? ORDER BY id DESC LIMIT 60", factoryId);
            List<Object> products = new ArrayList<>();
            int enabledCnt = 0;
            for (Map<String, Object> m : plist) {
                long id = ((Number) m.get("id")).longValue();
                boolean on = enabledCsv.isEmpty() || enabled.contains(id);
                if (on) enabledCnt++;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", id);
                row.put("name", str(m.get("name")));
                row.put("cat", zhCat(str(m.get("cat"))));
                row.put("price", "¥" + MONEY.format(num(m.get("price"))));
                row.put("spec", str(m.get("spec")).isEmpty() ? "—" : specText(str(m.get("spec"))));
                row.put("stock", ((Number) m.get("stock")).longValue());
                row.put("enabled", on);
                products.add(row);
            }
            Map<String, Object> stat = new LinkedHashMap<>();
            stat.put("total", plist.size());
            stat.put("enabled", enabledCnt);
            stat.put("lowStock", jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_merchant_product WHERE factory_id = ? AND stock IS NOT NULL "
                            + "AND safety_stock IS NOT NULL AND stock < safety_stock", Long.class, factoryId));
            r.put("products", products);
            r.put("productStat", stat);

            /* ---- 提示词模板（真实：lc_ai_prompt_template） ---- */
            ensurePromptTable();
            List<Map<String, Object>> ps = jdbc.queryForList(
                    "SELECT id, prompt_type, name, content_type, IFNULL(content,'') AS content, "
                            + "IFNULL(refs,'') AS refs, created_at FROM lc_ai_prompt_template "
                            + "WHERE factory_id = ? OR factory_id IS NULL ORDER BY id DESC LIMIT 50", factoryId);
            List<Object> prompts = new ArrayList<>();
            for (Map<String, Object> m : ps) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", m.get("id"));
                row.put("type", str(m.get("prompt_type")));
                row.put("name", str(m.get("name")));
                row.put("contentType", str(m.get("content_type")));
                row.put("content", str(m.get("content")));
                row.put("refs", str(m.get("refs")));
                row.put("createdAt", ymd(m.get("created_at")));
                prompts.add(row);
            }
            r.put("prompts", prompts);

            /* ---- AI 模型配置 ---- */
            String realKey = cfgOr("ai.api_key", "");
            if (realKey.isEmpty()) realKey = cfgOr("huoshan.ark_api_key", "");
            Map<String, Object> model = new LinkedHashMap<>();
            model.put("textModel", cfgOr("ai.text.model", "豆包 Doubao-Seed 系列（默认）"));
            model.put("videoModel", cfgOr("ai.video.model", "doubao-seedance 视频模型"));
            model.put("apiKeyMasked", maskKey(realKey));
            model.put("hasKey", !realKey.isEmpty());
            model.put("apiUrl", cfgOr("ai.api_url", ""));
            model.put("temperature", cfgOr("ai.model.temperature", "0.7"));
            model.put("maxToken", cfgOr("ai.model.maxToken", "4096"));
            model.put("timeout", cfgOr("ai.video.timeout", cfgOr("ai.model.timeout", "120")));
            model.put("savedAt", cfgOr("ai.model.savedAt", ""));
            r.put("model", model);

            r.put("success", true);
            r.put("generatedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "配置数据读取失败：" + e.getMessage());
        }
        return r;
    }

    /** 保存品牌信息（真实写入 lc_saas_config） */
    @PostMapping("/config/brand")
    public Map<String, Object> saveBrand(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            setCfg("ai.brand.name", f.getOrDefault("name", ""), "AI 内容生成 - 品牌名称");
            setCfg("ai.brand.industry", f.getOrDefault("industry", ""), "AI 内容生成 - 所属行业");
            setCfg("ai.brand.positioning", f.getOrDefault("positioning", ""), "AI 内容生成 - 品牌定位");
            setCfg("ai.brand.audience", f.getOrDefault("audience", ""), "AI 内容生成 - 目标人群");
            setCfg("ai.brand.description", f.getOrDefault("description", ""), "AI 内容生成 - 品牌描述");
            setCfg("ai.brand.site", f.getOrDefault("site", ""), "AI 内容生成 - 官网地址");
            setCfg("ai.brand.savedAt", FT.format(new Date()), "AI 内容生成 - 品牌信息保存时间");
            r.put("success", true);
            r.put("savedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "保存失败：" + e.getMessage());
        }
        return r;
    }

    /** 保存 AI 模型配置 */
    @PostMapping("/config/model")
    public Map<String, Object> saveModel(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            setCfg("ai.text.model", f.getOrDefault("textModel", ""), "AI 模型 - 内容生成模型");
            setCfg("ai.video.model", f.getOrDefault("videoModel", ""), "AI 模型 - 视频生成模型");
            setCfg("ai.model.temperature", f.getOrDefault("temperature", "0.7"), "AI 模型 - 温度");
            setCfg("ai.model.maxToken", f.getOrDefault("maxToken", "4096"), "AI 模型 - 最大输出 Token");
            setCfg("ai.video.timeout", f.getOrDefault("timeout", "120"), "AI 模型 - 超时秒数");
            String key = f.getOrDefault("apiKey", "").trim();
            if (!key.isEmpty() && !key.contains("*")) {
                setCfg("ai.api_key", key, "AI 模型 - API Key");
            }
            setCfg("ai.model.savedAt", FT.format(new Date()), "AI 模型 - 配置保存时间");
            r.put("success", true);
            r.put("savedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "保存失败：" + e.getMessage());
        }
        return r;
    }

    /** 商品是否参与 AI 生成 */
    @PostMapping("/config/product/toggle")
    public Map<String, Object> toggleProduct(@RequestParam("id") Long id, @RequestParam("enabled") Boolean enabled) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            List<Long> allIds = jdbc.queryForList(
                    "SELECT id FROM lc_merchant_product WHERE factory_id = ?", Long.class, factoryId);
            String csv = cfgOr("ai.enabled.products", "");
            Set<Long> on = new LinkedHashSet<>();
            if (csv.isEmpty()) {
                on.addAll(allIds);
            } else {
                for (String s : csv.split(",")) {
                    try { on.add(Long.parseLong(s.trim())); } catch (Exception ignore) { }
                }
            }
            if (Boolean.TRUE.equals(enabled)) on.add(id); else on.remove(id);
            StringBuilder sb = new StringBuilder();
            for (Long x : on) { if (sb.length() > 0) sb.append(','); sb.append(x); }
            setCfg("ai.enabled.products", sb.toString(), "AI 内容生成 - 参与生成的商品 id 集合");
            r.put("success", true);
            r.put("enabledCount", on.size());
            r.put("total", allIds.size());
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "操作失败：" + e.getMessage());
        }
        return r;
    }

    /** 新建 / 更新提示词模板 */
    @PostMapping("/config/prompt/save")
    public Map<String, Object> savePrompt(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            ensurePromptTable();
            String id = f.get("id");
            String type = f.getOrDefault("type", "选题大纲");
            String name = f.getOrDefault("name", "").trim();
            String contentType = f.getOrDefault("contentType", "文章 / 图文 / 视频");
            String content = f.getOrDefault("content", "");
            String refs = f.getOrDefault("refs", "");
            if (name.isEmpty()) {
                r.put("success", false);
                r.put("error", "模板名称不能为空");
                return r;
            }
            if (id == null || id.isEmpty() || "0".equals(id)) {
                jdbc.update("INSERT INTO lc_ai_prompt_template "
                                + "(factory_id, prompt_type, name, content_type, content, refs, created_at, updated_at) "
                                + "VALUES (?,?,?,?,?,?,NOW(),NOW())",
                        factoryId, type, name, contentType, content, refs);
                r.put("id", jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
            } else {
                jdbc.update("UPDATE lc_ai_prompt_template SET prompt_type=?, name=?, content_type=?, content=?, "
                        + "refs=?, updated_at=NOW() WHERE id=?", type, name, contentType, content, refs, Long.parseLong(id));
                r.put("id", Long.parseLong(id));
            }
            r.put("success", true);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "保存失败：" + e.getMessage());
        }
        return r;
    }

    /** 删除提示词模板 */
    @PostMapping("/config/prompt/delete")
    public Map<String, Object> deletePrompt(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            ensurePromptTable();
            int n = jdbc.update("DELETE FROM lc_ai_prompt_template WHERE id=? AND (factory_id=? OR factory_id IS NULL)",
                    id, factoryId);
            r.put("success", n > 0);
            if (n == 0) r.put("error", "记录不存在或无权删除");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "删除失败：" + e.getMessage());
        }
        return r;
    }
}
