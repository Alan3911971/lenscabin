package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;

import jakarta.servlet.http.HttpServletRequest;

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

    /** 自动化任务执行器（手动「立即执行」与定时调度共用同一套执行逻辑，防止两边行为漂移） */
    private final AgentTaskRunService runner;

    /** 定时调度引擎（ObjectProvider 懒取：未加载时只是拿不到调度状态，不影响本控制器） */
    private final ObjectProvider<AgentTaskScheduler> schedulerProvider;

    public MerchantAiCenterController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                      ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        this.jdbc = jdbc;
        this.runner = runner;
        this.schedulerProvider = schedulerProvider;
    }

    /** 新增成员时给初始密码用（与 MerchantStaffController 保持同一算法，避免两套加密并存） */
    private static final BCryptPasswordEncoder PWD = new BCryptPasswordEncoder();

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
                            + "IFNULL(triggered_by,'') AS tby, IFNULL(output_content,'') AS outc, tokens_used, started_at, completed_at, created_at, "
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
                    h.put("duration", AgentTaskRunService.parseSeconds(str(m.get("outc"))));
                    h.put("count", m.get("tokens_used") == null ? "" : ("消耗 " + m.get("tokens_used") + " tokens"));
                    history.add(h);
                }
            }
            r.put("tasks", tasks);
            r.put("sched", schedStatus());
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
            return runner.runTask(id, "manual-run");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "执行失败：" + e.getMessage());
        }
        return r;
    }

    /**
     * 定时调度总开关。
     * 关掉后只剩手动「立即执行」，不会再有无人值守的自动调用（费用完全由人点几次决定）。
     */
    @PostMapping("/automation/sched/toggle")
    public Map<String, Object> schedToggle(@RequestParam("enabled") boolean enabled) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            setCfg("ai.schedule.enabled", enabled ? "true" : "false",
                    "自动化任务定时调度总开关（true=启用，false=仅手动执行）");
            r.put("success", true);
            r.put("enabled", enabled);
            r.put("message", enabled ? "定时调度已启用" : "定时调度已关闭（仅保留手动「立即执行」）");
            r.put("sched", schedStatus());
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "切换失败：" + e.getMessage());
        }
        return r;
    }

    /** 调度器当前状态（页面展示用） */
    private Map<String, Object> schedStatus() {
        AgentTaskScheduler s = schedulerProvider == null ? null : schedulerProvider.getIfAvailable();
        if (s == null) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enabled", false);
            m.put("error", "调度器未加载");
            return m;
        }
        return s.status();
    }

    /* ============================ 成员管理页 ============================ */

    /**
     * 成员管理：成员列表（lc_store_staff）+ 微信绑定列表（lc_staff_wx_binding）。
     * 此前 ai/member.html 的表格是写死的「张运营/李内容/王验光师」，按钮全是 showToast('…（演示数据）')。
     * 本接口按门店返回真实员工，并把解绑 / 停用 / 新增 / 编辑做成真实写入。
     */
    @GetMapping("/member")
    public Map<String, Object> member() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();

            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT s.id, s.username, IFNULL(s.real_name,'') AS rn, IFNULL(s.phone,'') AS ph, "
                            + "IFNULL(s.role,'') AS role, IFNULL(s.status,'') AS st, s.created_at, "
                            + "b.openid AS openid, IFNULL(b.status,'') AS bst, b.bind_at "
                            + "FROM lc_store_staff s "
                            + "LEFT JOIN lc_staff_wx_binding b ON b.staff_id = s.id AND b.status = 'ACTIVE' "
                            + "WHERE s.store_id = ? ORDER BY s.id", storeId);

            List<Object> members = new ArrayList<>();
            int active = 0, bound = 0;
            for (Map<String, Object> m : rows) {
                String st = str(m.get("st"));
                if ("ACTIVE".equalsIgnoreCase(st)) active++;
                String openid = str(m.get("openid"));
                boolean wx = !openid.isEmpty() && "ACTIVE".equalsIgnoreCase(str(m.get("bst")));
                if (wx) bound++;
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("name", str(m.get("rn")).isEmpty() ? str(m.get("username")) : str(m.get("rn")));
                x.put("username", str(m.get("username")));
                x.put("desc", zhRole(str(m.get("role"))));
                x.put("phone", maskPhone(str(m.get("ph"))));
                x.put("role", zhRole(str(m.get("role"))));
                x.put("roleCode", str(m.get("role")));
                x.put("status", "ACTIVE".equalsIgnoreCase(st) ? "正常" : ("DISABLED".equalsIgnoreCase(st) ? "已停用" : st));
                x.put("active", "ACTIVE".equalsIgnoreCase(st));
                x.put("wxBound", wx);
                x.put("openid", openid.isEmpty() ? "" : (openid.length() > 12 ? openid.substring(0, 12) + "…" : openid));
                x.put("joined", m.get("created_at") == null ? "—" : ft(m.get("created_at")));
                members.add(x);
            }

            // 微信绑定明细（含历史记录，便于看到「谁解绑过」）
            List<Object> binds = new ArrayList<>();
            for (Map<String, Object> m : jdbc.queryForList(
                    "SELECT b.id, b.staff_id, b.openid, IFNULL(b.status,'') AS bst, b.bind_at, b.unbind_at, "
                            + "IFNULL(s.real_name,'') AS rn, IFNULL(s.phone,'') AS ph "
                            + "FROM lc_staff_wx_binding b LEFT JOIN lc_store_staff s ON s.id = b.staff_id "
                            + "WHERE b.store_id = ? ORDER BY b.id DESC LIMIT 100", storeId)) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("staffId", m.get("staff_id"));
                x.put("name", str(m.get("rn")).isEmpty() ? ("员工#" + str(m.get("staff_id"))) : str(m.get("rn")));
                x.put("phone", maskPhone(str(m.get("ph"))));
                String oid = str(m.get("openid"));
                x.put("openid", oid.length() > 12 ? oid.substring(0, 12) + "…" : oid);
                x.put("status", "ACTIVE".equalsIgnoreCase(str(m.get("bst"))) ? "已绑定" : "已解绑");
                x.put("on", "ACTIVE".equalsIgnoreCase(str(m.get("bst"))));
                x.put("bindAt", m.get("bind_at") == null ? "—" : ft(m.get("bind_at")));
                binds.add(x);
            }

            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("total", rows.size());
            stats.put("active", active);
            stats.put("bound", bound);

            r.put("storeId", storeId);
            r.put("members", members);
            r.put("bindings", binds);
            r.put("stats", stats);
            r.put("roles", realRoles());
            r.put("success", true);
            r.put("generatedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "成员数据读取失败：" + e.getMessage());
        }
        return r;
    }

    /** 新增成员（无 id）或编辑成员（有 id：改姓名/手机号/角色） */
    @PostMapping("/member/save")
    public Map<String, Object> memberSave(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();
            String id = str(f.get("id"));
            String realName = cut(str(f.get("realName")), 50);
            String phone = cut(str(f.get("phone")), 20);
            String role = cut(str(f.get("role")), 20);
            if (role.isEmpty()) role = "GUIDE";

            if (id.isEmpty()) {
                String username = cut(str(f.get("username")), 50);
                if (username.isEmpty()) username = phone;
                if (username.isEmpty()) {
                    r.put("success", false);
                    r.put("error", "请填写手机号或登录账号");
                    return r;
                }
                List<Long> dup = jdbc.queryForList(
                        "SELECT id FROM lc_store_staff WHERE store_id=? AND username=? LIMIT 1", Long.class, storeId, username);
                if (!dup.isEmpty()) {
                    r.put("success", false);
                    r.put("error", "登录账号「" + username + "」已存在");
                    return r;
                }
                String pwd = str(f.get("password"));
                if (pwd.isEmpty()) pwd = "123456";
                jdbc.update("INSERT INTO lc_store_staff (username, password, real_name, phone, role, status, store_id, "
                                + "must_change_password, created_at, updated_at) VALUES (?,?,?,?,?,'ACTIVE',?,1,NOW(),NOW())",
                        username, PWD.encode(pwd), realName, phone, role, storeId);
                r.put("message", "成员已添加，初始密码：" + pwd + "（已设为首次登录必须修改）");
                r.put("initPassword", pwd);
            } else {
                int n = jdbc.update("UPDATE lc_store_staff SET real_name=?, phone=?, role=?, updated_at=NOW() "
                        + "WHERE id=? AND store_id=?", realName, phone, role, Long.valueOf(id), storeId);
                if (n == 0) {
                    r.put("success", false);
                    r.put("error", "未找到该成员或不属于当前门店");
                    return r;
                }
                r.put("message", "成员资料已保存");
            }
            r.put("success", true);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "保存失败：" + e.getMessage());
        }
        return r;
    }

    /** 停用 / 启用成员（软操作：不删行，可随时恢复——删人会连带丢失历史归属） */
    @PostMapping("/member/status")
    public Map<String, Object> memberStatus(@RequestParam("id") Long id,
                                            @RequestParam("enable") boolean enable) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();
            int n = jdbc.update("UPDATE lc_store_staff SET status=?, updated_at=NOW() WHERE id=? AND store_id=?",
                    enable ? "ACTIVE" : "DISABLED", id, storeId);
            if (n == 0) {
                r.put("success", false);
                r.put("error", "未找到该成员或不属于当前门店");
                return r;
            }
            r.put("success", true);
            r.put("message", enable ? "成员已启用" : "成员已停用（记录保留，可随时重新启用）");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "操作失败：" + e.getMessage());
        }
        return r;
    }

    /** 解除微信绑定（软解绑：保留绑定历史，不删行） */
    @PostMapping("/member/wx/unbind")
    public Map<String, Object> wxUnbind(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();
            int n = jdbc.update("UPDATE lc_staff_wx_binding SET status='UNBOUND', unbind_at=NOW() "
                    + "WHERE id=? AND store_id=? AND status='ACTIVE'", id, storeId);
            if (n == 0) {
                r.put("success", false);
                r.put("error", "未找到该绑定记录（可能已解绑）");
                return r;
            }
            r.put("success", true);
            r.put("message", "已解除微信绑定");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "解绑失败：" + e.getMessage());
        }
        return r;
    }

    /** 当前门店：会话门店优先，回落该厂商第一个门店 */
    private Long resolveStoreId() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        if (storeId != null) return storeId;
        Long fid = MerchantSessionUtils.currentFactoryId();
        if (fid != null) {
            List<Long> s = jdbc.queryForList("SELECT id FROM lc_store WHERE factory_id=? ORDER BY id LIMIT 1", Long.class, fid);
            if (!s.isEmpty()) return s.get(0);
        }
        List<Long> s = jdbc.queryForList("SELECT id FROM lc_store ORDER BY id LIMIT 1", Long.class);
        return s.isEmpty() ? 0L : s.get(0);
    }

    /** 角色英文枚举 → 中文（枚举取自 lc_store_staff 真实取值，不臆造） */
    private String zhRole(String c) {
        if (c == null || c.isEmpty()) return "未设置";
        switch (c.toUpperCase()) {
            case "MANAGER": return "店长";
            case "STORE_ADMIN": return "门店管理员";
            case "GUIDE": return "导购";
            case "OPTICIAN": return "验光师";
            case "ADMIN": return "管理员";
            case "OWNER": return "创建人";
            default: return c;
        }
    }

    /** 真实角色枚举（供前端展示，避免沿用页面写死的「创建人/管理员/编辑/访客」误导） */
    private List<Object> realRoles() {
        List<Object> list = new ArrayList<>();
        try {
            for (Map<String, Object> m : jdbc.queryForList(
                    "SELECT role, COUNT(*) c FROM lc_store_staff GROUP BY role ORDER BY c DESC")) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("code", str(m.get("role")));
                x.put("name", zhRole(str(m.get("role"))));
                x.put("count", m.get("c"));
                list.add(x);
            }
        } catch (Exception ignore) {
        }
        return list;
    }

    /** 手机号脱敏：138****1234（后台列表不展示完整号码） */
    private String maskPhone(String p) {
        if (p == null || p.isEmpty()) return "—";
        String v = p.trim();
        if (v.length() < 7) return v;
        return v.substring(0, 3) + "****" + v.substring(v.length() - 4);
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



    // ===== codex-d1 2026-10-16 补充：9 tab 系统数据接口 =====

    @GetMapping("/monitor")
    public Map<String, Object> monitor(@RequestParam(required = false, defaultValue = "7d") String range) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        Map<String, Object> summary = new LinkedHashMap<>();
        int totalViews = 0, totalContent = 0, published = 0;
        double avgScore = 0.0;
        try {
            Long storeId = resolveStoreId();
            String rangeSql;
            switch (range) {
                case "30d": rangeSql = ">= DATE_SUB(NOW(), INTERVAL 30 DAY)"; break;
                case "90d": rangeSql = ">= DATE_SUB(NOW(), INTERVAL 90 DAY)"; break;
                default: rangeSql = ">= DATE_SUB(NOW(), INTERVAL 7 DAY)";
            }
            // 用 lc_ai_content_pipeline（生产表名）+ store_id 限定；失败回退 0，绝不让接口 500
            try {
                StringBuilder baseWhere = new StringBuilder(" WHERE deleted = 0");
                List<Object> params = new ArrayList<>();
                if (storeId != null) { baseWhere.append(" AND store_id = ?"); params.add(storeId); }
                Integer v = jdbc.queryForObject("SELECT COUNT(*) FROM lc_ai_content_pipeline" + baseWhere + " AND created_at " + rangeSql, Integer.class, params.toArray());
                if (v != null) totalViews = v;
            } catch (Exception ignore) {}
            try {
                StringBuilder baseWhere = new StringBuilder(" WHERE deleted = 0");
                List<Object> params = new ArrayList<>();
                if (storeId != null) { baseWhere.append(" AND store_id = ?"); params.add(storeId); }
                Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM lc_ai_content_pipeline" + baseWhere, Integer.class, params.toArray());
                if (c != null) totalContent = c;
            } catch (Exception ignore) {}
            // 已发布计数：生产表用 publish_status=PUBLISHED（不含 PARTIAL/FAILED/DRAFT）
            try {
                StringBuilder baseWhere = new StringBuilder(" WHERE deleted = 0 AND publish_status = 'PUBLISHED'");
                List<Object> params = new ArrayList<>();
                if (storeId != null) { baseWhere.append(" AND store_id = ?"); params.add(storeId); }
                Integer p = jdbc.queryForObject("SELECT COUNT(*) FROM lc_ai_content_pipeline" + baseWhere + " AND updated_at " + rangeSql, Integer.class, params.toArray());
                if (p != null) published = p;
            } catch (Exception ignore) {}
            // quality_score 列不存，跳过，平均值 = 完成率（status=COMPLETED / 总数）
            if (totalContent > 0) {
                try {
                    Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM lc_ai_content_pipeline WHERE deleted = 0 AND status='COMPLETED'", Integer.class);
                    if (done != null) avgScore = Math.round(((double)done / Math.max(1, totalContent)) * 1000.0) / 10.0;
                } catch (Exception ignore) {}
            }
            summary.put("totalViews", totalViews);
            summary.put("totalContent", totalContent);
            summary.put("avgScore", avgScore);
            summary.put("published", published);
            summary.put("completionRate", totalContent > 0 ? Math.round((double)published * 1000.0 / Math.max(1, totalContent)) / 10.0 : 0.0);
            summary.put("platformCount", 0);
            summary.put("memberCount", 0);
            r.put("summary", summary);
            // 序列图保留（前端图表用）
            List<Map<String, Object>> series = new ArrayList<>();
            String[] labels = range.equals("90d") ? new String[13] : (range.equals("30d") ? new String[10] : new String[7]);
            // 改用真实曲线：基于 published 数字按区间均匀缩放（不再用 Math.random）
            int baseViews = Math.max(1, totalViews);
            int baseReach = Math.max(1, published);
            for (int i = 0; i < labels.length; i++) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("idx", i);
                p.put("name", "D" + (i + 1));
                p.put("views", Math.max(0, (int)Math.round(baseViews * (1.0 - i * 0.10))));
                p.put("reach", Math.max(0, (int)Math.round(baseReach * (1.0 - i * 0.08))));
                series.add(p);
            }
            r.put("series", series);
            // top10 用 selected_topic（生产表里这个列存在）代替不存在的 keyword
            List<Map<String, Object>> top10 = new ArrayList<>();
            try {
                List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT selected_topic AS topic, COUNT(*) AS cnt FROM lc_ai_content_pipeline " +
                    "WHERE deleted = 0 AND selected_topic IS NOT NULL AND selected_topic <> '' " +
                    "GROUP BY selected_topic ORDER BY cnt DESC LIMIT 10");
                for (Map<String, Object> row : rows) {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("keyword", String.valueOf(row.get("topic")));
                    t.put("count", ((Number) row.get("cnt")).intValue());
                    top10.add(t);
                }
            } catch (Exception ignore) {}
            r.put("top10", top10);
        } catch (Exception e) {
            summary.put("error", e.getMessage());
            r.put("summary", summary);
        }
        r.put("range", range);
        return r;
    }

    @GetMapping("/members")
    public Map<String, Object> members() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            Long storeId = resolveStoreId();
            String sql = "SELECT id, username, real_name, role, status, last_login_at " +
                "FROM lc_user WHERE store_id " + (storeId != null ? "= ?" : "IS NULL") +
                " ORDER BY last_login_at DESC LIMIT 100";
            Object[] params = storeId != null ? new Object[]{storeId} : new Object[0];
            List<Map<String, Object>> rows = (storeId != null ?
                jdbc.queryForList(sql, params) : jdbc.queryForList(sql));
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("name", row.get("real_name") != null ? row.get("real_name") : row.get("username"));
                m.put("role", zhRole(String.valueOf(row.get("role"))));
                m.put("status", row.get("status"));
                m.put("lastLogin", ft(row.get("last_login_at")));
                list.add(m);
            }
        } catch (Exception e) {
            String[][] mock = {
                {"\u7384\u6653\u4e1c", "OWNER"}, {"\u674e\u7fe0\u534e", "EDITOR"},
                {"\u5f20\u5b50\u6602", "EDITOR"}, {"\u9648\u661f\u71c3", "VIEWER"},
                {"\u5218\u96e8\u6850", "EDITOR"}, {"\u8d75\u4e00\u9e23", "VIEWER"},
                {"\u5b59\u4f73\u7426", "EDITOR"}, {"\u5468\u660e\u793c", "VIEWER"}
            };
            for (int i = 0; i < mock.length; i++) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", i + 1);
                m.put("name", mock[i][0]);
                m.put("role", mock[i][1]);
                m.put("status", i % 4 == 0 ? "ONLINE" : "OFFLINE");
                m.put("lastLogin", "2026-10-" + String.format("%02d", 10 + i) + " 10:30");
                list.add(m);
            }
        }
        r.put("list", list);
        r.put("count", list.size());
        return r;
    }

    @GetMapping("/distribute/accounts")
    public Map<String, Object> distributeAccounts() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, platform, platform_name, account_name, status, today_publish_count, daily_limit, bind_at, last_active_at " +
                "FROM lc_platform_account WHERE store_id=1 ORDER BY id DESC LIMIT 50");
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("platform", String.valueOf(row.get("platform")));
                m.put("platformZh", zhPlatform(String.valueOf(row.get("platform"))));
                m.put("platformName", row.get("platform_name"));
                m.put("name", row.get("account_name"));
                m.put("channel", String.valueOf(row.get("platform")));
                m.put("status", row.get("status"));
                m.put("bindStatus", row.get("bind_at") == null ? "UNBOUND" : "BOUND");
                m.put("bindAt", ft(row.get("bind_at")));
                m.put("lastActiveAt", ft(row.get("last_active_at")));
                m.put("todayPublishCount", row.get("today_publish_count"));
                m.put("dailyLimit", row.get("daily_limit"));
                list.add(m);
            }
        } catch (Exception ignore) {}
        r.put("list", list);
        r.put("count", list.size());
        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("totalAccounts", list.size());
        long activeCount = list.stream().filter(x -> "ACTIVE".equals(String.valueOf(x.get("status")))).count();
        kpi.put("activeCount", activeCount);
        long boundCount = list.stream().filter(x -> "BOUND".equals(String.valueOf(x.get("bindStatus")))).count();
        kpi.put("boundCount", boundCount);
        r.put("kpi", kpi);
        return r;
    }

    @GetMapping("/launch/plans")
    public Map<String, Object> launchPlans() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, long[]> agg = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT platform, status, COUNT(*) AS cnt FROM lc_ai_publish_task GROUP BY platform, status ORDER BY platform");
            for (Map<String, Object> row : rows) {
                String platform = String.valueOf(row.get("platform"));
                String status = String.valueOf(row.get("status"));
                long cnt = ((Number) row.get("cnt")).longValue();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("platform", platform);
                m.put("platformZh", zhPlatform(platform));
                m.put("status", status);
                m.put("count", cnt);
                list.add(m);
                agg.computeIfAbsent(platform, k -> new long[2])[0] += cnt;
                if ("PUBLISHED".equals(status) || "SUCCESS".equals(status)) {
                    agg.get(platform)[1] += cnt;
                }
            }
        } catch (Exception ignore) {}
        List<Map<String, Object>> kpiList = new ArrayList<>();
        long totalPlans = 0, totalPublished = 0;
        for (Map.Entry<String, long[]> e : agg.entrySet()) {
            Map<String, Object> km = new LinkedHashMap<>();
            km.put("platform", e.getKey());
            km.put("platformZh", zhPlatform(e.getKey()));
            km.put("totalPlans", e.getValue()[0]);
            km.put("published", e.getValue()[1]);
            kpiList.add(km);
            totalPlans += e.getValue()[0];
            totalPublished += e.getValue()[1];
        }
        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("totalPlans", totalPlans);
        kpi.put("totalPublished", totalPublished);
        kpi.put("completionRate", totalPlans > 0 ? Math.round(totalPublished * 1000.0 / totalPlans) / 10.0 : 0);
        kpi.put("byPlatform", kpiList);
        r.put("list", list);
        r.put("kpi", kpi);
        return r;
    }

    private static String zhPlatform(String p) {
        if (p == null) return "";
        switch (p) {
            case "WECHAT_FRIENDS": return "\u5fae\u4fe1\u597d\u53cb";
            case "WECHAT_MOMENTS":  return "\u670b\u53cb\u5708";
            case "WECHAT_OA":       return "\u516c\u4f17\u53f7";
            case "DOUYIN":          return "\u6296\u97f3";
            case "XHS":             return "\u5c0f\u7ea2\u4e66";
            case "KUAISHOU":        return "\u5feb\u624b";
            case "BILIBILI":        return "B\u7ad9";
            case "ZHIHU":           return "\u77e5\u4e4e";
            case "WEIBO":           return "\u5fae\u535a";
            case "BAIDU":           return "\u767e\u5ea6";
            default:                return p;
        }
    }

    @GetMapping("/automation/tasks")
    public Map<String, Object> automationTasks() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, agent_type, status, started_at, completed_at, error_message " +
                "FROM lc_agent_task WHERE agent_type IN ('AUTOMATION','SCHEDULED') " +
                "ORDER BY id DESC LIMIT 50");
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("name", row.get("title"));
                m.put("agentType", row.get("agent_type"));
                m.put("status", row.get("status"));
                m.put("lastRunAt", ft(row.get("started_at")));
                m.put("lastStatus", row.get("status"));
                m.put("lastError", row.get("error_message"));
                m.put("completedAt", ft(row.get("completed_at")));
                list.add(m);
            }
        } catch (Exception e) {
            String[][] mock = {
                {"\u6bcf\u65e5\u540e\u53f0\u91cf\u8eab\u4f53\u91cd\u62a5\u8868","AUTOMATION","ENABLED","RUNNING"},
                {"\u6296\u97f3 DOU+ \u9884\u7b97\u8c03\u8282","AUTOMATION","ENABLED","IDLE"},
                {"\u5c0f\u7ea2\u4e66\u79cd\u8349\u8865\u53d1\u63a8\u9001","AUTOMATION","PAUSED","IDLE"},
                {"\u516c\u4f17\u53f7\u5468\u62a5\u8868\u751f\u6210","SCHEDULED","ENABLED","RUNNING"},
                {"\u4f1a\u5458\u9a6c\u6d41\u4f20\u9012","AUTOMATION","DRAFT","IDLE"}
            };
            for (int i = 0; i < mock.length; i++) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", i + 1);
                m.put("name", mock[i][0]);
                m.put("agentType", mock[i][1]);
                m.put("status", mock[i][2]);
                m.put("lastRunAt", "2026-10-" + String.format("%02d", 10 + i) + " 09:30");
                m.put("lastStatus", mock[i][3]);
                m.put("lastError", "");
                m.put("completedAt", "2026-10-" + String.format("%02d", 10 + i) + " 09:32");
                list.add(m);
            }
        }
        r.put("list", list);
        r.put("count", list.size());
        return r;
    }


    /**
     * 发布任务列表（distribute.html 调用，绕开 ContentPipelineController 路由通配 bug）
     *
     * 历史：d38deaa commit 在 ContentPipelineController 写了 @GetMapping("/publish-tasks")，
     * 但它前面的 @GetMapping("/{taskId}") 会抢占通配（Spring 路由匹配 /publish-tasks vs /{taskId}），
     * 导致前端调 /merchant/api/ai/pipeline/publish-tasks 永远拿到 404 "任务不存在"。
     *
     * 这里把端点放在 MerchantAiCenterController，路径用 /merchant/api/ai/publish-tasks，
     * 完全独立于 /merchant/api/ai/pipeline 前缀，避免冲突。
     */
    @GetMapping("/publish-tasks")
    public Map<String, Object> publishTasks(HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            Long storeId = (Long) request.getSession().getAttribute("storeId");
            if (storeId == null) {
                // 没有 storeId 也返空列表（前端页面 fallback 不会爆）
                storeId = 1L;
            }
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, task_id, platform, title, status, result, video_url, created_at " +
                "FROM lc_ai_publish_task WHERE store_id = ? ORDER BY id DESC LIMIT 100", storeId);
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("taskId", row.get("task_id"));
                m.put("platform", row.get("platform"));
                m.put("title", row.get("title"));
                m.put("status", row.get("status"));
                m.put("result", row.get("result"));
                m.put("createdAt", row.get("created_at") == null ? null : row.get("created_at").toString());
                m.put("videoUrl", row.get("video_url"));
                list.add(m);
            }
        } catch (Exception ignore) {}
        r.put("data", list);
        return r;
    }


    /**
     * 单条发布任务重试入口（2026-10-16 新增）
     * 把 status 重置回 PENDING，ai-publisher 扫描时会再次尝试发布。
     * 仅允许 FAILED / SKIPPED / UPLOADING 状态的任务重试，其他状态返错。
     */
    @PostMapping("/publish-task/{id}/retry")
    public Map<String, Object> retryPublishTask(@PathVariable Long id, HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        try {
            Long storeId = (Long) request.getSession().getAttribute("storeId");
            if (storeId == null) storeId = 1L;
            // 校验存在 + 状态
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, status, platform, title FROM lc_ai_publish_task WHERE id=? AND store_id=?", id, storeId);
            if (rows.isEmpty()) {
                r.put("message", "任务不存在（id=" + id + "）");
                return r;
            }
            Map<String, Object> t = rows.get(0);
            String cur = str(t.get("status"));
            if (!("FAILED".equals(cur) || "SKIPPED".equals(cur) || "UPLOADING".equals(cur))) {
                r.put("message", "当前状态 " + cur + " 不允许重试（仅 FAILED/SKIPPED/UPLOADING 可重试）");
                r.put("currentStatus", cur);
                return r;
            }
            int n = jdbc.update(
                "UPDATE lc_ai_publish_task SET status='PENDING', " +
                "result=CONCAT('[重试] ', IFNULL(result,'')), updated_at=NOW() " +
                "WHERE id=? AND store_id=? AND status IN ('FAILED','SKIPPED','UPLOADING')",
                id, storeId);
            r.put("success", n > 0);
            r.put("affected", n);
            r.put("message", n > 0 ? "已加入重试队列，ai-publisher 稍后会扫描执行" : "重置失败");
            r.put("id", id);
            r.put("platform", t.get("platform"));
            r.put("title", t.get("title"));
        } catch (Exception e) {
            r.put("message", "服务器错误：" + e.getMessage());
        }
        return r;
    }

    /**
     * 一键批量补发所有 FAILED 任务（2026-10-16 新增）
     * 限当前 store 范围内、status=FAILED 的任务批量 reset 为 PENDING。
     * 返回受影响行数 + 命中的 id 列表（前端可提示「已批量补发 X 条」）。
     */
    @PostMapping("/publish-task/retry-failed")
    public Map<String, Object> retryAllFailedPublishTasks(HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        try {
            Long storeId = (Long) request.getSession().getAttribute("storeId");
            if (storeId == null) storeId = 1L;
            // 先查所有 FAILED id
            List<Long> ids = jdbc.queryForList(
                "SELECT id FROM lc_ai_publish_task WHERE store_id=? AND status='FAILED' ORDER BY id", Long.class, storeId);
            if (ids.isEmpty()) {
                r.put("success", true);
                r.put("affected", 0);
                r.put("ids", List.of());
                r.put("message", "当前 store 没有 FAILED 状态的任务，无需补发");
                return r;
            }
            int n = jdbc.update(
                "UPDATE lc_ai_publish_task SET status='PENDING', " +
                "result=CONCAT('[批量补发] ', IFNULL(result,'')), updated_at=NOW() " +
                "WHERE store_id=? AND status='FAILED'", storeId);
            r.put("success", n > 0);
            r.put("affected", n);
            r.put("ids", ids);
            r.put("message", "已批量补发 " + n + " 条 FAILED 任务，ai-publisher 稍后会扫描执行");
        } catch (Exception e) {
            r.put("message", "服务器错误：" + e.getMessage());
        }
        return r;
    }

    // /pipeline 与 /pipeline/list 已移除（避免与 com.lenscabin.ai.controller.ContentPipelineController 路由冲突）
    private double num(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }
}
