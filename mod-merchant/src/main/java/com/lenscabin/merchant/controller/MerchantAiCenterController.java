package com.lenscabin.merchant.controller;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * AI 数字员工中心 - 配置 / 自动化 真实数据接口（2026-10-11 新增）
 *
 * 背景：ai/config.html、ai/automation.html 此前 100% 是写死的示例数据，
 *       按钮点击只弹 showToast('xxx（演示数据）')，后端除渲染路由外没有任何接口。
 * 方案：本接口提供「真实数据 + 真实写入」；页面加「演示 / 真实」开关（默认真实）。
 *       · 有真实数据来源的模块 → 真实值
 *       · 暂无数据来源的模块 → 页面保留原版演示数据（用户定版，见规矩 50）
 *
 * 存储约定（不新增破坏性 DDL）：
 *   · 品牌信息 / AI 模型配置 / 启用商品集合 → lc_saas_config（键值表，本就是干这个的）
 *   · 提示词模板 → 新表 lc_ai_prompt_template（CREATE TABLE IF NOT EXISTS，首次访问时惰性创建）
 *   · 自动化任务定义与执行历史 → 复用 lc_agent_task（不新增表；定义用 status=SCHEDULED/PAUSED，
 *     历史用 status=COMPLETED/FAILED）
 *
 * SQL 兼容 MySQL 5.7；只查已核实存在的列。
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class MerchantAiCenterController {

    private final JdbcTemplate jdbc;

    /**
     * 内容生产流水线服务（mod-ai-agent）。
     * ★ 用 ObjectProvider 懒取：万一该 bean 在当前上下文不可用，也不能让本控制器初始化失败
     *   （本控制器还负责配置页 / 自动化页的数据读写，启动失败会影响整个后台）。
     *   取不到时「立即执行」接口返回明确错误，而不是 500。
     */
    private final ContentPipelineService pipelineService;

    public MerchantAiCenterController(JdbcTemplate jdbc, ObjectProvider<ContentPipelineService> pipelineServiceProvider) {
        this.jdbc = jdbc;
        this.pipelineService = pipelineServiceProvider == null ? null : pipelineServiceProvider.getIfAvailable();
    }

    private static final DecimalFormat MONEY = new DecimalFormat("#,##0.00");
    private static final SimpleDateFormat FT = new SimpleDateFormat("yyyy-MM-dd HH:mm");
    private static final SimpleDateFormat YMD = new SimpleDateFormat("yyyy-MM-dd");

    /* ============================ 配置页 ============================ */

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
                boolean on = enabledCsv.isEmpty() || enabled.contains(id);   // 未配置过 = 默认全部参与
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

            /* ---- AI 模型配置（真实：复用 lc_saas_config 里现成的 ai.* 键，密钥脱敏） ---- */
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

    /** 保存 AI 模型配置（真实写入；密钥为空或为脱敏值时保持原值不变） */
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
            if (!key.isEmpty() && !key.contains("*")) {          // 脱敏串不回写，避免把真 Key 覆盖成星号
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

    /** 商品是否参与 AI 生成（真实写入 lc_saas_config 的 ai.enabled.products） */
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
                on.addAll(allIds);               // 未配置过 = 默认全部启用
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

    /** 新建 / 更新提示词模板（真实写入 lc_ai_prompt_template） */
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

    /* ============================ 自动化页 ============================ */

    /** 自动化任务：任务定义（SCHEDULED/PAUSED）+ 执行历史（COMPLETED/FAILED） */
    @GetMapping("/automation")
    public Map<String, Object> automation() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, title, IFNULL(agent_type,'') AS atype, status, IFNULL(input_content,'') AS inp, "
                            + "IFNULL(triggered_by,'') AS tby, tokens_used, started_at, completed_at, created_at, "
                            + "IFNULL(error_message,'') AS err FROM lc_agent_task ORDER BY id DESC LIMIT 100");
            List<Object> tasks = new ArrayList<>();
            List<Object> history = new ArrayList<>();
            for (Map<String, Object> m : rows) {
                String status = str(m.get("status")).toUpperCase();
                Map<String, String> inp = parseKv(str(m.get("inp")));
                boolean isDef = "SCHEDULED".equals(status) || "PAUSED".equals(status) || "RUNNING".equals(status);
                if (isDef) {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("id", m.get("id"));
                    t.put("name", str(m.get("title")));
                    t.put("type", "AUTO_PUBLISH".equals(str(m.get("atype"))) ? "自动发布" : "定时生成");
                    t.put("freq", inp.getOrDefault("freq", "每天") + " " + inp.getOrDefault("time", "09:00"));
                    t.put("keywords", inp.getOrDefault("keywords", "—"));
                    t.put("contentType", inp.getOrDefault("contentType", "文章"));
                    t.put("platform", inp.getOrDefault("platform", "—"));
                    t.put("status", "PAUSED".equals(status) ? "PAUSED" : "RUNNING");
                    t.put("lastRun", m.get("completed_at") == null ? "—" : ft(m.get("completed_at")));
                    tasks.add(t);
                } else if ("COMPLETED".equals(status) || "FAILED".equals(status) || "SUCCESS".equals(status)) {
                    Map<String, Object> h = new LinkedHashMap<>();
                    h.put("time", m.get("completed_at") == null ? ft(m.get("created_at")) : ft(m.get("completed_at")));
                    h.put("task", str(m.get("title")));
                    h.put("ok", !"FAILED".equals(status));
                    h.put("result", "FAILED".equals(status) ? str(m.get("err")) : "成功");
                    h.put("count", m.get("tokens_used") == null ? "" : ("消耗 " + m.get("tokens_used") + " tokens"));
                    history.add(h);
                }
            }
            r.put("tasks", tasks);
            r.put("history", history);
            r.put("success", true);
            r.put("generatedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "自动化数据读取失败：" + e.getMessage());
        }
        return r;
    }

    /** 新建自动化任务（真实写入 lc_agent_task，status=SCHEDULED） */
    @PostMapping("/automation/save")
    public Map<String, Object> saveAutomation(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = MerchantSessionUtils.currentStoreId();
            String name = f.getOrDefault("name", "").trim();
            if (name.isEmpty()) {
                r.put("success", false);
                r.put("error", "任务名称不能为空");
                return r;
            }
            String type = f.getOrDefault("type", "定时生成");
            String input = "freq=" + f.getOrDefault("freq", "每天")
                    + ";time=" + f.getOrDefault("time", "09:00")
                    + ";keywords=" + f.getOrDefault("keywords", "")
                    + ";contentType=" + f.getOrDefault("contentType", "文章")
                    + ";platform=" + f.getOrDefault("platform", "");
            boolean startNow = !"创建后暂停".equals(f.getOrDefault("status", "立即启用"));
            jdbc.update("INSERT INTO lc_agent_task "
                            + "(agent_type, title, status, store_id, input_content, triggered_by, tokens_used, created_at) "
                            + "VALUES (?,?,?,?,?,?,?,NOW())",
                    "定时生成".equals(type) ? "SCHEDULE_GEN" : "AUTO_PUBLISH", name,
                    startNow ? "SCHEDULED" : "PAUSED", storeId, input, "page", 0);
            r.put("id", jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
            r.put("success", true);
            r.put("scheduled", startNow);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "创建失败：" + e.getMessage());
        }
        return r;
    }

    /** 暂停 / 启用任务 */
    @PostMapping("/automation/status")
    public Map<String, Object> automationStatus(@RequestParam("id") Long id, @RequestParam("action") String action) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            String st = "pause".equalsIgnoreCase(action) ? "PAUSED" : "SCHEDULED";
            int n = jdbc.update("UPDATE lc_agent_task SET status=? WHERE id=?", st, id);
            r.put("success", n > 0);
            r.put("status", st);
            if (n == 0) r.put("error", "任务不存在");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "操作失败：" + e.getMessage());
        }
        return r;
    }

    /** 删除自动化任务 */
    @PostMapping("/automation/delete")
    public Map<String, Object> automationDelete(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            int n = jdbc.update("DELETE FROM lc_agent_task WHERE id=?", id);
            r.put("success", n > 0);
            if (n == 0) r.put("error", "任务不存在");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "删除失败：" + e.getMessage());
        }
        return r;
    }

    /**
     * 「立即执行一次」：拿任务定义现场跑一条真实的内容生产流水线。
     *
     * ★ 刻意只跑第 1 步（选题策划，STEP_REVIEW 分步审核模式），不跑 FINAL_REVIEW：
     *   ① 一次大模型调用，费用可控（几分钱级）；
     *   ② 后续步骤、视频生成、多平台发布仍要人在「内容生产流水线」页审核，
     *      避免"点一下就把 5 步 + 视频 + 发布全跑掉"——那种费用和内容风险都不可控；
     *   ③ 不出视频、不发布，因此不存在无人值守烧钱。
     *
     * 执行记录写 lc_agent_task（与任务定义行区分）：
     *   · 定义行 status ∈ SCHEDULED/PAUSED/RUNNING，仅回写 completed_at 作为「上次执行」
     *   · 执行行 status ∈ COMPLETED/FAILED，title 前缀「[立即执行]」，triggered_by=manual-run
     */
    @PostMapping("/automation/run")
    public Map<String, Object> runAutomation(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            if (pipelineService == null) {
                r.put("success", false);
                r.put("error", "内容生产流水线服务不可用（AI 模块未加载），无法执行");
                return r;
            }

            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, title, IFNULL(agent_type,'') AS atype, status, IFNULL(input_content,'') AS inp, store_id "
                            + "FROM lc_agent_task WHERE id=?", id);
            if (rows.isEmpty()) {
                r.put("success", false);
                r.put("error", "任务不存在（id=" + id + "）");
                return r;
            }
            Map<String, Object> def = rows.get(0);
            String status = str(def.get("status")).toUpperCase();
            if (!("SCHEDULED".equals(status) || "PAUSED".equals(status) || "RUNNING".equals(status))) {
                r.put("success", false);
                r.put("error", "这是执行历史记录，不是任务定义，不能执行");
                return r;
            }

            String title = str(def.get("title"));
            String atype = str(def.get("atype"));
            String inp = str(def.get("inp"));
            Map<String, String> kv = parseKv(inp);
            String keywords = kv.getOrDefault("keywords", "");
            String contentType = kv.getOrDefault("contentType", "文章");
            String platform = kv.getOrDefault("platform", "");

            /* 门店：优先用定义行自带的 store_id，其次当前会话，最后取该厂商第一个门店 */
            Long storeId = def.get("store_id") == null ? null : ((Number) def.get("store_id")).longValue();
            if (storeId == null) storeId = MerchantSessionUtils.currentStoreId();
            if (storeId == null) {
                List<Long> sids = jdbc.queryForList(
                        "SELECT id FROM lc_store WHERE factory_id=? ORDER BY id LIMIT 1", Long.class, factoryId);
                if (!sids.isEmpty()) storeId = sids.get(0);
            }
            Long userId = MerchantSessionUtils.currentUserId();

            String demand = title
                    + (keywords.isEmpty() ? "" : "｜关键词：" + keywords)
                    + "｜内容类型：" + contentType
                    + (platform.isEmpty() ? "" : "｜目标平台：" + platform);

            String pid = null;
            String stepOut = "";
            long t0 = System.currentTimeMillis();
            try {
                ContentPipeline p = pipelineService.createTask(demand, "STEP_REVIEW", storeId, userId);
                ContentPipeline done = pipelineService.start(p.getTaskId());
                pid = done.getTaskId();
                stepOut = cleanText(done.getStep1Output());
            } catch (Exception ex) {
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                logRun(atype, title, storeId, inp, pid, false, 0, msg, "");
                r.put("success", false);
                r.put("error", "AI 执行失败：" + msg);
                return r;
            }
            long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);

            logRun(atype, title, storeId, inp, pid, true, sec, "", stepOut);
            jdbc.update("UPDATE lc_agent_task SET completed_at=NOW() WHERE id=?", id);

            r.put("success", true);
            r.put("pipelineId", pid);
            r.put("seconds", sec);
            r.put("preview", cut(stepOut, 200));
            r.put("message", "已真实生成选题（流水线号 " + pid + "，耗时 " + sec + "s），去「内容生产流水线」页继续审核");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "执行失败：" + e.getMessage());
        }
        return r;
    }

    /** 写一条执行记录（成功/失败都写，执行历史才有真数据） */
    private void logRun(String atype, String title, Long storeId, String input, String pipelineId,
                        boolean ok, long sec, String err, String output) {
        try {
            String out = "流水线号：" + (pipelineId == null ? "—" : pipelineId)
                    + (ok ? "｜已完成第 1 步（选题策划），等待人工审核" : "｜执行失败")
                    + (sec > 0 ? "｜耗时 " + sec + "s" : "")
                    + (output == null || output.isEmpty() ? "" : "\n" + cut(output, 800));
            jdbc.update("INSERT INTO lc_agent_task (agent_type, title, status, store_id, input_content, "
                            + "output_content, triggered_by, tokens_used, error_message, started_at, completed_at, created_at) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,NOW(),NOW(),NOW())",
                    atype.isEmpty() ? "SCHEDULE_GEN" : atype,
                    cut("[立即执行] " + title, 190),
                    ok ? "COMPLETED" : "FAILED",
                    storeId, cut(input, 900), out, "manual-run", 0,
                    ok ? null : cut(err, 450));
        } catch (Exception ignore) {
            /* 记录失败不影响主流程返回 */
        }
    }

    /* ============================ 工具 ============================ */

    private Long requireLogin(Map<String, Object> r) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId == null) {
            r.put("success", false);
            r.put("error", "未登录或会话已过期");
        }
        return factoryId;
    }

    private String cfgOr(String key, String def) {
        try {
            List<String> v = jdbc.queryForList(
                    "SELECT IFNULL(config_value,'') FROM lc_saas_config WHERE config_key=? LIMIT 1", String.class, key);
            if (v.isEmpty() || v.get(0) == null || v.get(0).trim().isEmpty()) return def;
            return v.get(0);
        } catch (Exception e) {
            return def;
        }
    }

    /** 键值写入（存在则更新，不存在则插入）——MySQL 5.7 无 upsert 语法糖，分两步做 */
    private void setCfg(String key, String value, String desc) {
        int n = jdbc.update("UPDATE lc_saas_config SET config_value=?, description=?, updated_at=NOW() WHERE config_key=?",
                value, desc, key);
        if (n == 0) {
            jdbc.update("INSERT INTO lc_saas_config (config_key, config_value, description, updated_at) VALUES (?,?,?,NOW())",
                    key, value, desc);
        }
    }

    private boolean promptTableReady = false;

    private synchronized void ensurePromptTable() {
        if (promptTableReady) return;
        jdbc.execute("CREATE TABLE IF NOT EXISTS lc_ai_prompt_template ("
                + "id BIGINT NOT NULL AUTO_INCREMENT,"
                + "factory_id BIGINT NULL,"
                + "prompt_type VARCHAR(32) NULL,"
                + "name VARCHAR(128) NOT NULL,"
                + "content_type VARCHAR(64) NULL,"
                + "content TEXT NULL,"
                + "refs VARCHAR(512) NULL,"
                + "created_at DATETIME NULL,"
                + "updated_at DATETIME NULL,"
                + "PRIMARY KEY (id), KEY idx_factory (factory_id)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        promptTableReady = true;
    }

    /** 截断（落库字段有长度限制，超长会直接报错） */
    private String cut(String s, int n) {
        if (s == null) return "";
        String v = s.trim();
        return v.length() <= n ? v : v.substring(0, n) + "…";
    }

    /** 去掉模型偶尔吐出的思维残留，避免 <think> 之类内容进库 */
    private String cleanText(String s) {
        if (s == null) return "";
        String v = s.replaceAll("(?s)<think>.*?</think>", "").trim();
        return v;
    }

    /** input_content 形如 freq=每天;time=09:00;keywords=眼镜类 → 解析为 Map */
    private Map<String, String> parseKv(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String part : s.split(";")) {
            int i = part.indexOf('=');
            if (i > 0) m.put(part.substring(0, i).trim(), part.substring(i + 1).trim());
        }
        return m;
    }

    private String maskKey(String k) {
        if (k == null || k.isEmpty()) return "";
        if (k.length() <= 8) return "****";
        return k.substring(0, 4) + "****************" + k.substring(k.length() - 4);
    }

    /** spec_json 是 JSON，这里只取可读片段（避免前端出现大段 json） */
    private String specText(String json) {
        String s = json.replaceAll("[{}\"\\[\\]]", " ").replaceAll("\\s+", " ").trim();
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /**
     * 库内时间值 → 字符串。注意 MySQL Connector/J 8 返回的可能是 LocalDateTime，
     * 直接丢给 SimpleDateFormat.format() 会抛 "Cannot format given Object as a Date"（本轮踩到）。
     */
    private String ymd(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o);
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    private String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** 商品分类英文枚举 → 中文（库内实际取值：FRAME / LENS / FINISHED / CARE） */
    private String zhCat(String c) {
        if (c == null || c.isEmpty()) return "未分类";
        switch (c.toUpperCase()) {
            case "FRAME": return "镜架";
            case "LENS": return "镜片";
            case "FINISHED": return "成品眼镜";
            case "CARE": return "护理用品";
            case "SUNGLASSES": return "太阳镜";
            case "KIDS": return "儿童镜";
            default: return c;
        }
    }

    private double num(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }
}
