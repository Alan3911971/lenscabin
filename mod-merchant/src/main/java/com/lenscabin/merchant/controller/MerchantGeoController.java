package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * GEO 生成式引擎优化模块（2026-10-13 新增）
 *
 * 定位：让品牌在豆包 / 文心 / 通义 / DeepSeek 等大模型的回答里被提及、被推荐。
 * 七步闭环：品牌体检 → 问句词库 → 信源布局 → 知识库 → 稿件 → 巡检 → 线索归因。
 *
 * 实现约定：
 *   · 全部走 JdbcTemplate，不建 JPA 实体 —— 避免 ddl-auto=update 在生产反向改动已建好的表。
 *   · 表 lc_geo_* 由 _geo/schema_geo.sql + schema_geo_token.sql 建立（已上生产）。
 *   · token 消耗复用门店池 lc_store_quota_model（与 AI 试戴同一余额），
 *     扣费统一走原子 UPDATE（见 GeoQuotaService 的说明），本控制器只读余额不做扣减。
 *   · 巡检由 Python 探针 geo_probe.py 执行（中转站 poolSize=1，必须串行），
 *     这里只负责触发并把批次状态回写到 lc_geo_inspect_run。
 *
 * ★ 口径红线：所有提及率/推荐率必须标注「API 口径采样值」，不等同于用户在 App 中真实所见。
 */
@Controller
public class MerchantGeoController {

    private static final Logger log = LoggerFactory.getLogger(MerchantGeoController.class);

    /** 探针脚本（生产路径；不存在时巡检接口直接报"未部署"，不假装成功） */
    private static final String PROBE = "/opt/lenscabin-ai-publisher/geo_probe.py";
    private static final String PY = "python3";

    private final JdbcTemplate jdbc;

    /** 巡检是分钟级任务，用单线程池串行执行（与中转站 poolSize=1 对齐，天然防 504） */
    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "geo-inspect");
        t.setDaemon(true);
        return t;
    });

    public MerchantGeoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /* ============================ 页面路由 ============================ */

    @GetMapping({"/merchant/ai/geo", "/merchant/ai/geo-overview"})
    public String pageOverview(HttpServletRequest req) {
        HttpSession s = req.getSession(false);
        if (s == null || s.getAttribute("merchantUser") == null) {
            return "redirect:/merchant/login";
        }
        // 2026-12-23：侧栏「GEO 巡检」已直达 v9 巡检工作台；旧总览路由一并重定向，
        // 避免浏览器缓存的旧侧栏或历史书签继续落到旧的 geo-overview.html。
        return "redirect:/merchant/ai/geo-inspect";
    }

    @GetMapping("/merchant/ai/geo-diagnose")
    public String pageDiagnose(HttpServletRequest req) {
        return guard(req, "ai/geo-diagnose");
    }

    @GetMapping("/merchant/ai/geo-questions")
    public String pageQuestions(HttpServletRequest req) {
        return guard(req, "ai/geo-questions");
    }

    @GetMapping("/merchant/ai/geo-sources")
    public String pageSources(HttpServletRequest req) {
        return guard(req, "ai/geo-sources");
    }

    @GetMapping("/merchant/ai/geo-knowledge")
    public String pageKnowledge(HttpServletRequest req) {
        return guard(req, "ai/geo-knowledge");
    }

    @GetMapping("/merchant/ai/geo-inspect")
    public String pageInspect(HttpServletRequest req) {
        return guard(req, "ai/geo-inspect");
    }

    @GetMapping("/merchant/ai/geo-leads")
    public String pageLeads(HttpServletRequest req) {
        return guard(req, "ai/geo-leads");
    }

    private String guard(HttpServletRequest req, String view) {
        HttpSession s = req.getSession(false);
        if (s == null || s.getAttribute("merchantUser") == null) {
            return "redirect:/merchant/login";
        }
        return view;
    }

    /* ============================ 公共 ============================ */

    private Long storeId() {
        HttpSession s = currentSession();
        if (s == null) return null;
        Object v = s.getAttribute("storeId");
        return v instanceof Long ? (Long) v : null;
    }

    private HttpSession currentSession() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        return attrs == null ? null : attrs.getRequest().getSession(false);
    }

    /** 登录校验：失败时往 r 里塞错误并返回 null */
    private Long requireLogin(Map<String, Object> r) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId == null) {
            r.put("success", false);
            r.put("error", "未登录或会话已过期");
            return null;
        }
        return factoryId;
    }

    /** 该商户可见的门店 id（登录态带 storeId 就用它，否则取该工厂下全部门店） */
    private List<Long> visibleStoreIds(Long factoryId) {
        Long sid = storeId();
        if (sid != null) return Collections.singletonList(sid);
        try {
            return jdbc.queryForList("SELECT id FROM lc_store WHERE factory_id=?", Long.class, factoryId);
        } catch (Exception e) {
            log.warn("GEO 查询门店失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /** 时间字段统一转字符串：MySQL Connector/J 8 返 LocalDateTime，直接喂 SimpleDateFormat 会抛异常 */
    private static String s(Object o) {
        if (o == null) return "";
        String v = String.valueOf(o);
        return v.length() > 19 ? v.substring(0, 19).replace('T', ' ') : v.replace('T', ' ');
    }

    private static String cut(Object o, int n) {
        String v = String.valueOf(o == null ? "" : o);
        return v.length() <= n ? v : v.substring(0, n);
    }

    private Map<String, Object> ok() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        return r;
    }

    private String inClause(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        return sb.length() == 0 ? "0" : sb.toString();
    }

    /* ============================ 总览 ============================ */

    @GetMapping("/merchant/api/geo/overview")
    @ResponseBody
    public Map<String, Object> overview(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        List<Long> stores = visibleStoreIds(factoryId);
        String in = inClause(stores);
        try {
            /* 项目：优先用传入的，否则取该商户最近一个 */
            Long pid = projectId;
            if (pid == null) {
                List<Long> ps = jdbc.queryForList(
                        "SELECT id FROM lc_geo_project WHERE deleted=0 AND store_id IN (" + in + ") "
                                + "ORDER BY id DESC LIMIT 1", Long.class);
                pid = ps.isEmpty() ? null : ps.get(0);
            }
            if (pid == null) {
                r.put("hasProject", false);
                r.put("tip", "还没有 GEO 项目，先在「品牌体检」里建一个");
                return r;
            }
            r.put("hasProject", true);
            r.put("projectId", pid);

            List<Map<String, Object>> pl = jdbc.queryForList(
                    "SELECT p.*, IFNULL(s.store_name,'') AS store_name FROM lc_geo_project p "
                            + "LEFT JOIN lc_store s ON s.id=p.store_id WHERE p.id=?", pid);
            if (pl.isEmpty()) {
                r.put("hasProject", false);
                r.put("tip", "项目不存在或不属于当前商户");
                return r;
            }
            Map<String, Object> proj = pl.get(0);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", proj.get("id"));
            p.put("code", proj.get("project_code"));
            p.put("brand", proj.get("brand_name"));
            p.put("storeName", proj.get("store_name"));
            p.put("industry", proj.get("industry"));
            p.put("serviceArea", proj.get("service_area"));
            p.put("packageType", proj.get("package_type"));
            p.put("status", proj.get("status"));
            p.put("startDate", s(proj.get("start_date")));
            p.put("endDate", s(proj.get("end_date")));
            r.put("project", p);

            /* KPI */
            Map<String, Object> kpi = new LinkedHashMap<>();
            kpi.put("questionCount", one("SELECT COUNT(*) FROM lc_geo_question WHERE deleted=0 AND project_id=?", pid));
            kpi.put("articleCount", one("SELECT COUNT(*) FROM lc_geo_article WHERE deleted=0 AND project_id=?", pid));
            kpi.put("leadCount", one("SELECT COUNT(*) FROM lc_geo_lead WHERE deleted=0 AND project_id=?", pid));
            kpi.put("sourceCount", one("SELECT COUNT(*) FROM lc_geo_source WHERE deleted=0"));
            kpi.put("competitorCount", one("SELECT COUNT(*) FROM lc_geo_competitor WHERE deleted=0 AND project_id=?", pid));
            r.put("kpi", kpi);

            /* 最近一轮巡检：提及率 / 推荐率（API 口径采样值） */
            List<Long> runs = jdbc.queryForList(
                    "SELECT id FROM lc_geo_inspect_run WHERE project_id=? AND deleted=0 "
                            + "ORDER BY id DESC LIMIT 1", Long.class, pid);
            if (!runs.isEmpty()) {
                Long rid = runs.get(0);
                Map<String, Object> run = jdbc.queryForMap("SELECT * FROM lc_geo_inspect_run WHERE id=?", rid);
                Map<String, Object> last = new LinkedHashMap<>();
                last.put("runId", rid);
                last.put("roundNo", run.get("round_no"));
                last.put("status", run.get("status"));
                last.put("modelTokens", run.get("model_tokens"));
                last.put("finishedAt", s(run.get("finished_at")));
                int total = one("SELECT COUNT(*) FROM lc_geo_inspect_result WHERE run_id=?", rid);
                int men = one("SELECT COUNT(*) FROM lc_geo_inspect_result WHERE run_id=? AND mentioned=1", rid);
                int rec = one("SELECT COUNT(*) FROM lc_geo_inspect_result WHERE run_id=? AND recommended=1", rid);
                last.put("sampleCount", total);
                last.put("mentionRate", total == 0 ? 0 : Math.round(men * 1000.0 / total) / 10.0);
                last.put("recommendRate", total == 0 ? 0 : Math.round(rec * 1000.0 / total) / 10.0);
                last.put("caliber", "API 口径采样值，不等同于用户在 App 中真实所见");
                r.put("lastRun", last);
            }

            /* 趋势：最近 10 轮 */
            List<Map<String, Object>> trend = jdbc.queryForList(
                    "SELECT r.id, r.round_no, r.status, r.model_tokens, r.finished_at, "
                            + "IFNULL(SUM(CASE WHEN d.mentioned=1 THEN 1 ELSE 0 END),0) AS men, "
                            + "COUNT(d.id) AS cnt "
                            + "FROM lc_geo_inspect_run r LEFT JOIN lc_geo_inspect_result d ON d.run_id=r.id "
                            + "WHERE r.project_id=? AND r.deleted=0 GROUP BY r.id "
                            + "ORDER BY r.id DESC LIMIT 10", pid);
            List<Map<String, Object>> tl = new ArrayList<>();
            for (int i = trend.size() - 1; i >= 0; i--) {
                Map<String, Object> t = trend.get(i);
                int cnt = ((Number) t.get("cnt")).intValue();
                int men = ((Number) t.get("men")).intValue();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("roundNo", t.get("round_no"));
                m.put("rate", cnt == 0 ? 0 : Math.round(men * 1000.0 / cnt) / 10.0);
                m.put("finishedAt", s(t.get("finished_at")));
                tl.add(m);
            }
            r.put("trend", tl);

            /* token 余额 */
            Object sid = proj.get("store_id");
            if (sid != null) {
                Map<String, Object> q = new LinkedHashMap<>();
                q.put("storeId", sid);
                try {
                    Map<String, Object> qm = jdbc.queryForMap(
                            "SELECT total_recharged, total_consumed, balance FROM lc_store_quota_model WHERE store_id=?", sid);
                    q.put("balance", qm.get("balance"));
                    q.put("totalConsumed", qm.get("total_consumed"));
                } catch (Exception e) {
                    q.put("balance", 0);
                    q.put("totalConsumed", 0);
                }
                q.put("geoConsumed", one(
                        "SELECT IFNULL(SUM(model_tokens),0) FROM lc_quota_consumption "
                                + "WHERE agent_type='GEO' AND store_id=?", sid));
                r.put("quota", q);
            }
        } catch (Exception e) {
            log.error("GEO overview 失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    private int one(String sql, Object... args) {
        try {
            Integer v = jdbc.queryForObject(sql, Integer.class, args);
            return v == null ? 0 : v;
        } catch (Exception e) {
            return 0;
        }
    }

    private static int num(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    /** 百分比，保留 1 位小数；分母为 0 时给 0，绝不臆造 */
    private static double rate(int a, int b) {
        return b == 0 ? 0.0 : Math.round(a * 1000.0 / b) / 10.0;
    }

    /**
     * 极简 JSON 字符串数组解析：["a","b"] -> [a,b]。
     * 不引第三方 JSON 依赖（项目里有没有 org.json 不确定），解析不了就返回空，调用方走空态。
     */
    private static List<String> parseJsonArray(String j) {
        List<String> out = new ArrayList<>();
        if (j == null) return out;
        String t = j.trim();
        if (t.length() < 2 || t.charAt(0) != '[') return out;
        t = t.substring(1, t.length() - 1).trim();
        if (t.isEmpty()) return out;
        for (String part : t.split(",")) {
            String v = part.trim();
            if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
            v = v.trim();
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    /* ============================ 监测页数据（/merchant/ai/monitor 用） ============================ */

    /**
     * 「GEO 效果监测」页的真实数据源。
     *
     * ★ 原 monitor.html 里的 18 个关键词 / 12.5% 提及率 / 8.3 排名 / 1286 曝光全是写死的演示数据。
     *   这里只返回库里真实算得出的指标；排名、曝光、活动三类目前**没有任何采集通道**，
     *   一律返回 null，由前端显示「— / 暂无数据源」——绝不拿占位数字冒充真实数据。
     */
    @GetMapping("/merchant/api/geo/monitor")
    @ResponseBody
    public Map<String, Object> monitor(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        List<Long> stores = visibleStoreIds(factoryId);
        String in = inClause(stores);
        try {
            Long pid = projectId;
            if (pid == null) {
                List<Long> ps = jdbc.queryForList(
                        "SELECT id FROM lc_geo_project WHERE deleted=0 AND store_id IN (" + in + ") "
                                + "ORDER BY id DESC LIMIT 1", Long.class);
                pid = ps.isEmpty() ? null : ps.get(0);
            }
            if (pid == null) {
                r.put("hasProject", false);
                r.put("tip", "还没有 GEO 项目，先到 GEO 模块「品牌体检」里建一个");
                return r;
            }
            r.put("hasProject", true);
            r.put("projectId", pid);

            List<Map<String, Object>> pl = jdbc.queryForList(
                    "SELECT p.*, IFNULL(s.store_name,'') AS store_name FROM lc_geo_project p "
                            + "LEFT JOIN lc_store s ON s.id=p.store_id WHERE p.id=?", pid);
            if (pl.isEmpty()) {
                r.put("hasProject", false);
                r.put("tip", "项目不存在或不属于当前商户");
                return r;
            }
            Map<String, Object> proj = pl.get(0);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", proj.get("id"));
            p.put("code", proj.get("project_code"));
            p.put("brand", proj.get("brand_name"));
            p.put("storeName", proj.get("store_name"));
            p.put("industry", proj.get("industry"));
            p.put("serviceArea", proj.get("service_area"));
            p.put("packageType", proj.get("package_type"));
            p.put("status", proj.get("status"));
            r.put("project", p);

            /* 整体指标：全历史采样（lc_geo_inspect_result 无 deleted 列，别加） */
            Map<String, Object> st = jdbc.queryForMap(
                    "SELECT COUNT(*) AS cnt, IFNULL(SUM(mentioned),0) AS men, "
                            + "IFNULL(SUM(recommended),0) AS rec FROM lc_geo_inspect_result WHERE project_id=?", pid);
            int cnt = num(st.get("cnt"));
            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("sampleCount", cnt);
            stats.put("mentionRate", rate(num(st.get("men")), cnt));
            stats.put("recommendRate", rate(num(st.get("rec")), cnt));
            stats.put("questionCount", one("SELECT COUNT(*) FROM lc_geo_question WHERE deleted=0 AND project_id=?", pid));
            stats.put("newQuestion7d", one("SELECT COUNT(*) FROM lc_geo_question WHERE deleted=0 AND project_id=? "
                    + "AND created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)", pid));
            stats.put("runCount", one("SELECT COUNT(*) FROM lc_geo_inspect_run WHERE deleted=0 AND project_id=?", pid));
            stats.put("modelTokens", one("SELECT IFNULL(SUM(model_tokens),0) FROM lc_geo_inspect_run "
                    + "WHERE deleted=0 AND project_id=?", pid));
            List<Map<String, Object>> lastRuns = jdbc.queryForList(
                    "SELECT finished_at FROM lc_geo_inspect_run WHERE deleted=0 AND project_id=? "
                            + "ORDER BY id DESC LIMIT 1", pid);
            stats.put("lastRunAt", lastRuns.isEmpty() ? "" : s(lastRuns.get(0).get("finished_at")));
            /* 没有采集通道的项：null 表示「暂无数据源」，前端显示 — */
            stats.put("avgRank", null);
            stats.put("exposure", null);
            r.put("stats", stats);

            /* 趋势：按轮次（>=2 轮才谈得上趋势，前端自行判断） */
            List<Map<String, Object>> trend = jdbc.queryForList(
                    "SELECT r.id, r.round_no, r.finished_at, COUNT(d.id) AS cnt, "
                            + "IFNULL(SUM(d.mentioned),0) AS men, IFNULL(SUM(d.recommended),0) AS rec "
                            + "FROM lc_geo_inspect_run r LEFT JOIN lc_geo_inspect_result d ON d.run_id=r.id "
                            + "WHERE r.project_id=? AND r.deleted=0 GROUP BY r.id ORDER BY r.id DESC LIMIT 10", pid);
            List<Map<String, Object>> tl = new ArrayList<>();
            for (int i = trend.size() - 1; i >= 0; i--) {
                Map<String, Object> t = trend.get(i);
                int c = num(t.get("cnt"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("label", "第" + t.get("round_no") + "轮");
                m.put("mentionRate", rate(num(t.get("men")), c));
                m.put("recommendRate", rate(num(t.get("rec")), c));
                m.put("at", s(t.get("finished_at")));
                tl.add(m);
            }
            r.put("trend", tl);

            /* 关键词（问句）维度：按问句文本关联，统计每个问句历次采样的提及/推荐 */
            List<Map<String, Object>> kws = jdbc.queryForList(
                    "SELECT q.id, q.question, IFNULL(q.category,'') AS category, IFNULL(q.priority,'') AS priority, "
                            + "IFNULL(q.heat_score,0) AS heat, COUNT(d.id) AS cnt, "
                            + "IFNULL(SUM(d.mentioned),0) AS men, IFNULL(SUM(d.recommended),0) AS rec, "
                            + "MAX(d.created_at) AS last_at "
                            + "FROM lc_geo_question q LEFT JOIN lc_geo_inspect_result d "
                            + "ON d.question=q.question AND d.project_id=q.project_id "
                            + "WHERE q.deleted=0 AND q.project_id=? GROUP BY q.id ORDER BY q.id", pid);
            List<Map<String, Object>> kl = new ArrayList<>();
            for (Map<String, Object> k : kws) {
                int c = num(k.get("cnt"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", k.get("id"));
                m.put("question", k.get("question"));
                m.put("category", k.get("category"));
                m.put("priority", k.get("priority"));
                m.put("heat", k.get("heat"));
                m.put("sample", c);
                m.put("mentionRate", c == 0 ? null : rate(num(k.get("men")), c));
                m.put("recommendRate", c == 0 ? null : rate(num(k.get("rec")), c));
                m.put("lastAt", s(k.get("last_at")));
                kl.add(m);
            }
            r.put("keywords", kl);

            /* 引用信源：从 cited_sources（JSON 文本）聚合 */
            List<String> cs = jdbc.queryForList(
                    "SELECT cited_sources FROM lc_geo_inspect_result WHERE project_id=? "
                            + "AND cited_sources IS NOT NULL AND cited_sources<>'' AND cited_sources<>'[]'",
                    String.class, pid);
            Map<String, Integer> src = new LinkedHashMap<>();
            for (String j : cs) {
                for (String x : parseJsonArray(j)) src.merge(x, 1, Integer::sum);
            }
            int srcTotal = 0;
            for (Integer v : src.values()) srcTotal += v;
            List<Map<String, Object>> sl = new ArrayList<>();
            for (Map.Entry<String, Integer> e : src.entrySet()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", e.getKey());
                m.put("count", e.getValue());
                m.put("rate", rate(e.getValue(), srcTotal));
                sl.add(m);
            }
            sl.sort((a, b) -> num(b.get("count")) - num(a.get("count")));
            r.put("sources", sl);

            /* 竞品命中：从 competitor_hits 聚合 */
            List<String> ch = jdbc.queryForList(
                    "SELECT competitor_hits FROM lc_geo_inspect_result WHERE project_id=? "
                            + "AND competitor_hits IS NOT NULL AND competitor_hits<>'' AND competitor_hits<>'[]'",
                    String.class, pid);
            Map<String, Integer> cmp = new LinkedHashMap<>();
            for (String j : ch) {
                for (String x : parseJsonArray(j)) cmp.merge(x, 1, Integer::sum);
            }
            List<Map<String, Object>> cl = new ArrayList<>();
            for (Map.Entry<String, Integer> e : cmp.entrySet()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", e.getKey());
                m.put("count", e.getValue());
                cl.add(m);
            }
            cl.sort((a, b) -> num(b.get("count")) - num(a.get("count")));
            r.put("competitorHits", cl);

            r.put("noData", Arrays.asList("avgRank", "exposure", "activity"));
            r.put("caliber", "API 口径采样值：由设定的问句在指定大模型上实测得出，"
                    + "不等同于用户在 App 中真实所见，也不承诺成交数量");
        } catch (Exception e) {
            log.error("GEO monitor 失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /* ============================ 门店 ============================ */

    /**
     * 可见门店全量列表（含尚未建 GEO 项目的门店）。
     * 用途：建项目 / 改绑门店时的门店下拉数据源。
     * ★ 不能用「已有项目」反向抠门店：新门店没有项目就永远不会出现在下拉里，形成死锁。
     */
    @GetMapping("/merchant/api/geo/stores")
    @ResponseBody
    public Map<String, Object> stores() {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        List<Long> stores = visibleStoreIds(factoryId);
        String in = inClause(stores);
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, store_name, IFNULL(address,'') AS address, IFNULL(phone,'') AS phone, status "
                            + "FROM lc_store WHERE id IN (" + in + ") ORDER BY id");
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> x : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.get("id"));
                m.put("storeName", x.get("store_name"));
                m.put("address", x.get("address"));
                m.put("phone", x.get("phone"));
                m.put("status", x.get("status"));
                list.add(m);
            }
            r.put("list", list);
        } catch (Exception e) {
            log.error("GEO 门店列表失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /* ============================ 项目 ============================ */

    @GetMapping("/merchant/api/geo/projects")
    @ResponseBody
    public Map<String, Object> projects() {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        String in = inClause(visibleStoreIds(factoryId));
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT p.*, IFNULL(s.store_name,'') AS store_name FROM lc_geo_project p "
                            + "LEFT JOIN lc_store s ON s.id=p.store_id "
                            + "WHERE p.deleted=0 AND p.store_id IN (" + in + ") ORDER BY p.id DESC");
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> x : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.get("id"));
                m.put("code", x.get("project_code"));
                m.put("brand", x.get("brand_name"));
                m.put("alias", x.get("brand_alias"));
                m.put("storeId", x.get("store_id"));
                m.put("storeName", x.get("store_name"));
                m.put("industry", x.get("industry"));
                m.put("serviceArea", x.get("service_area"));
                m.put("packageType", x.get("package_type"));
                m.put("targetModels", x.get("target_models"));
                m.put("status", x.get("status"));
                m.put("startDate", s(x.get("start_date")));
                m.put("endDate", s(x.get("end_date")));
                list.add(m);
            }
            r.put("list", list);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @PostMapping("/merchant/api/geo/projects")
    @ResponseBody
    public Map<String, Object> createProject(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        try {
            Long storeId = body.get("storeId") == null ? null : Long.valueOf(String.valueOf(body.get("storeId")));
            List<Long> stores = visibleStoreIds(factoryId);
            if (storeId == null) storeId = stores.isEmpty() ? null : stores.get(0);
            if (storeId == null || !stores.contains(storeId)) {
                r.put("success", false);
                r.put("error", "门店不可见或未选择门店");
                return r;
            }
            String brand = cut(body.get("brandName"), 128);
            if (brand.isEmpty()) {
                r.put("success", false);
                r.put("error", "品牌名不能为空");
                return r;
            }
            String code = "GEO" + new java.text.SimpleDateFormat("yyyyMM").format(new Date())
                    + String.format("%04d", (int) (Math.random() * 10000));
            jdbc.update("INSERT INTO lc_geo_project (project_code, store_id, brand_name, brand_alias, "
                            + "industry, service_area, package_type, target_models, start_date, end_date, status) "
                            + "VALUES (?,?,?,?,?,?,?,?,CURDATE(),DATE_ADD(CURDATE(), INTERVAL 3 MONTH),'RUNNING')",
                    code, storeId, brand,
                    cut(body.get("alias") == null ? "" : toJson(body.get("alias")), 255),
                    cut(body.get("industry"), 64), cut(body.get("serviceArea"), 128),
                    cut(body.getOrDefault("packageType", "B"), 8),
                    cut(body.get("targetModels") == null ? "[\"zhiyun\"]" : toJson(body.get("targetModels")), 255));
            Long id = jdbc.queryForObject("SELECT id FROM lc_geo_project WHERE project_code=?", Long.class, code);
            r.put("id", id);
            r.put("code", code);
            r.put("tip", "已建项目。套餐档位只是服务标记，不含 token；跑巡检按实际 token 消耗计费");
        } catch (Exception e) {
            log.error("GEO 建项目失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /**
     * 编辑项目（含改绑门店）。
     * · 校验：项目必须属于当前商户可见门店；目标门店必须可见；品牌名非空。
     * · 改绑语义：项目下的问句/知识/巡检历史按 project_id 归属，不受 store_id 影响；
     *   但「后续巡检的 token 扣费」会切换到新门店的余额池（GEO 与 AI 试戴共用门店池），
     *   因此返回值带 changed 标志 + 提示，前端据此提醒用户。
     */
    @PostMapping("/merchant/api/geo/projects/{id}")
    @ResponseBody
    public Map<String, Object> updateProject(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        try {
            List<Long> stores = visibleStoreIds(factoryId);
            Integer own = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_geo_project WHERE id=? AND store_id IN (" + inClause(stores) + ") AND deleted=0",
                    Integer.class, id);
            if (own == null || own == 0) {
                r.put("success", false);
                r.put("error", "项目不存在或不属于当前商户");
                return r;
            }
            Long newStoreId = body.get("storeId") == null ? null : Long.valueOf(String.valueOf(body.get("storeId")));
            if (newStoreId != null && !stores.contains(newStoreId)) {
                r.put("success", false);
                r.put("error", "目标门店不可见");
                return r;
            }
            String brand = cut(body.get("brandName"), 128);
            if (brand.isEmpty()) {
                r.put("success", false);
                r.put("error", "品牌名不能为空");
                return r;
            }
            Long oldStoreId = jdbc.queryForObject("SELECT store_id FROM lc_geo_project WHERE id=?", Long.class, id);
            Long finalStoreId = newStoreId == null ? oldStoreId : newStoreId;
            jdbc.update("UPDATE lc_geo_project SET store_id=?, brand_name=?, brand_alias=?, industry=?, "
                            + "service_area=?, package_type=?, updated_at=NOW() WHERE id=?",
                    finalStoreId, brand,
                    cut(body.get("alias") == null ? "" : toJson(body.get("alias")), 255),
                    cut(body.get("industry"), 64),
                    cut(body.get("serviceArea"), 128),
                    cut(body.getOrDefault("packageType", "B"), 8),
                    id);
            boolean changed = !String.valueOf(finalStoreId).equals(String.valueOf(oldStoreId));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("storeId", finalStoreId);
            m.put("changed", changed);
            m.put("tip", changed
                    ? "已保存并改绑门店。后续巡检将扣新门店的 token 池（GEO 与 AI 试戴共用门店余额），请确认新门店余额充足"
                    : "已保存。门店未变化，巡检扣费继续走原门店 token 池");
            r.put("project", m);
        } catch (Exception e) {
            log.error("GEO 编辑项目失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /** 手写 JSON 数组，不引入 org.json（项目未确认有该依赖） */
    private static String toJson(Object o) {
        if (o instanceof Collection) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object x : (Collection<?>) o) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(String.valueOf(x).replace("\"", "")).append('"');
            }
            return sb.append(']').toString();
        }
        return String.valueOf(o);
    }

    /* ============================ 问句词库 ============================ */

    @GetMapping("/merchant/api/geo/questions")
    @ResponseBody
    public Map<String, Object> questions(@RequestParam(required = false) Long projectId,
                                         @RequestParam(required = false) String category,
                                         @RequestParam(required = false) String keyword) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        try {
            StringBuilder sql = new StringBuilder(
                    "SELECT * FROM lc_geo_question WHERE deleted=0 AND project_id=?");
            List<Object> args = new ArrayList<>();
            args.add(projectId);
            if (category != null && !category.isEmpty()) {
                sql.append(" AND category=?");
                args.add(category);
            }
            if (keyword != null && !keyword.isEmpty()) {
                sql.append(" AND question LIKE ?");
                args.add("%" + keyword + "%");
            }
            sql.append(" ORDER BY heat_score DESC, id DESC LIMIT 500");
            List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> x : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.get("id"));
                m.put("question", x.get("question"));
                m.put("category", x.get("category"));
                m.put("heatScore", x.get("heat_score"));
                m.put("priority", x.get("priority"));
                m.put("sourceChannel", x.get("source_channel"));
                m.put("boundArticleId", x.get("bound_article_id"));
                list.add(m);
            }
            r.put("list", list);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @PostMapping("/merchant/api/geo/questions")
    @ResponseBody
    public Map<String, Object> addQuestions(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        try {
            Long pid = Long.valueOf(String.valueOf(body.get("projectId")));
            String category = cut(body.getOrDefault("category", "SELECTION"), 16);
            int heat = body.get("heatScore") == null ? 50 : Integer.parseInt(String.valueOf(body.get("heatScore")));
            Object qs = body.get("questions");
            List<String> arr = new ArrayList<>();
            if (qs instanceof Collection) {
                for (Object o : (Collection<?>) qs) arr.add(String.valueOf(o));
            } else if (qs != null) {
                arr.add(String.valueOf(qs));
            }
            int n = 0;
            for (String q : arr) {
                String t = q.trim();
                if (t.isEmpty()) continue;
                jdbc.update("INSERT INTO lc_geo_question (project_id, question, category, heat_score, "
                                + "priority, source_channel) VALUES (?,?,?,?,?,?)",
                        pid, cut(t, 512), category, heat,
                        heat >= 80 ? "P0" : (heat >= 50 ? "P1" : "P2"),
                        cut(body.getOrDefault("sourceChannel", "手动录入"), 32));
                n++;
            }
            r.put("added", n);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @PostMapping("/merchant/api/geo/questions/{id}/delete")
    @ResponseBody
    public Map<String, Object> deleteQuestion(@PathVariable Long id) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        jdbc.update("UPDATE lc_geo_question SET deleted=1 WHERE id=?", id);
        return r;
    }

    /* ============================ 竞品 ============================ */

    @PostMapping("/merchant/api/geo/competitors")
    @ResponseBody
    public Map<String, Object> addCompetitors(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        try {
            Long pid = Long.valueOf(String.valueOf(body.get("projectId")));
            Object cs = body.get("names");
            int n = 0;
            if (cs instanceof Collection) {
                for (Object o : (Collection<?>) cs) {
                    String name = String.valueOf(o).trim();
                    if (name.isEmpty()) continue;
                    jdbc.update("INSERT INTO lc_geo_competitor (project_id, competitor_name) VALUES (?,?)",
                            pid, cut(name, 128));
                    n++;
                }
            }
            r.put("added", n);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @GetMapping("/merchant/api/geo/competitors")
    @ResponseBody
    public Map<String, Object> competitors(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        r.put("list", jdbc.queryForList(
                "SELECT id, competitor_name AS name, note FROM lc_geo_competitor "
                        + "WHERE deleted=0 AND project_id=? ORDER BY id", projectId));
        return r;
    }

    /* ============================ 信源库 ============================ */

    @GetMapping("/merchant/api/geo/sources")
    @ResponseBody
    public Map<String, Object> sources(@RequestParam(required = false) String type) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        try {
            String sql = "SELECT * FROM lc_geo_source WHERE deleted=0";
            List<Object> args = new ArrayList<>();
            if (type != null && !type.isEmpty()) {
                sql += " AND source_type=?";
                args.add(type);
            }
            sql += " ORDER BY weight DESC, id";
            r.put("list", jdbc.queryForList(sql, args.toArray()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @PostMapping("/merchant/api/geo/sources")
    @ResponseBody
    public Map<String, Object> addSource(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        try {
            jdbc.update("INSERT INTO lc_geo_source (platform_name, source_type, weight, "
                            + "fit_content_type, target_models, publish_mode, account_bound) "
                            + "VALUES (?,?,?,?,?,?,?)",
                    cut(body.get("platformName"), 64), cut(body.getOrDefault("sourceType", "MEDIA"), 16),
                    body.get("weight") == null ? 50 : Integer.parseInt(String.valueOf(body.get("weight"))),
                    cut(body.get("fitContentType"), 128),
                    cut(body.get("targetModels") == null ? "" : toJson(body.get("targetModels")), 255),
                    cut(body.getOrDefault("publishMode", "MANUAL"), 16),
                    cut(body.get("accountBound"), 128));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /* ============================ 知识库 ============================ */

    @GetMapping("/merchant/api/geo/knowledge")
    @ResponseBody
    public Map<String, Object> knowledge(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, module_code, title, LEFT(IFNULL(content,''),200) AS content, version, "
                            + "status, confirmed_by, confirmed_at FROM lc_geo_knowledge "
                            + "WHERE deleted=0 AND project_id=? ORDER BY module_code, id", projectId);
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> x : rows) {
                Map<String, Object> m = new LinkedHashMap<>(x);
                m.put("confirmedAt", s(x.get("confirmed_at")));
                list.add(m);
            }
            r.put("list", list);
            r.put("tip", "状态为「草稿」的条目不会被稿件引用，需客户确认后才生效");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @PostMapping("/merchant/api/geo/knowledge")
    @ResponseBody
    public Map<String, Object> addKnowledge(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        try {
            jdbc.update("INSERT INTO lc_geo_knowledge (project_id, module_code, title, content, status) "
                            + "VALUES (?,?,?,?,'DRAFT')",
                    Long.valueOf(String.valueOf(body.get("projectId"))),
                    cut(body.getOrDefault("moduleCode", "BASE"), 16),
                    cut(body.get("title"), 255), String.valueOf(body.getOrDefault("content", "")));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /* ============================ 巡检 ============================ */

    @GetMapping("/merchant/api/geo/inspect/runs")
    @ResponseBody
    public Map<String, Object> runs(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT r.*, IFNULL(c.model_tokens,0) AS charged_tokens FROM lc_geo_inspect_run r "
                            + "LEFT JOIN lc_quota_consumption c ON c.id=r.quota_consumption_id "
                            + "WHERE r.deleted=0 AND r.project_id=? ORDER BY r.id DESC LIMIT 50", projectId);
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> x : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.get("id"));
                m.put("roundNo", x.get("round_no"));
                m.put("modelList", x.get("model_list"));
                m.put("questionCount", x.get("question_count"));
                m.put("modelTokens", x.get("model_tokens"));
                m.put("status", x.get("status"));
                m.put("startedAt", s(x.get("started_at")));
                m.put("finishedAt", s(x.get("finished_at")));
                m.put("quotaConsumptionId", x.get("quota_consumption_id"));
                list.add(m);
            }
            r.put("list", list);
            r.put("probeReady", new File(PROBE).exists());
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @GetMapping("/merchant/api/geo/inspect/results")
    @ResponseBody
    public Map<String, Object> results(@RequestParam(required = false) Long runId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (runId == null) { r.put("success", false); r.put("error", "缺少参数 runId"); return r; }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, model, question, mentioned, recommended, rank_position, "
                            + "competitor_hits, LEFT(IFNULL(raw_answer,''),300) AS answer "
                            + "FROM lc_geo_inspect_result WHERE run_id=? ORDER BY id", runId);
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> x : rows) {
                Map<String, Object> m = new LinkedHashMap<>(x);
                m.put("answer", cut(x.get("answer"), 300));
                list.add(m);
            }
            r.put("list", list);
            r.put("caliber", "API 口径采样值，不等同于用户在 App 中真实所见");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /** 触发一轮巡检：串行跑 Python 探针（中转站 poolSize=1，绝不并发） */
    @PostMapping("/merchant/api/geo/inspect/run")
    @ResponseBody
    public Map<String, Object> startRun(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = ok();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        File f = new File(PROBE);
        if (!f.exists()) {
            r.put("success", false);
            r.put("error", "探针脚本未部署：" + PROBE);
            return r;
        }
        try {
            Long pid = Long.valueOf(String.valueOf(body.get("projectId")));
            /* 归属校验：项目必须属于本商户可见门店 */
            List<Long> stores = visibleStoreIds(factoryId);
            Integer cnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_geo_project WHERE id=? AND store_id IN (" + inClause(stores) + ")",
                    Integer.class, pid);
            if (cnt == null || cnt == 0) {
                r.put("success", false);
                r.put("error", "项目不可见");
                return r;
            }
            /* 问句闸门：没有问句时探针跑完一条都不会有，直接拒绝并给可操作提示 */
            int qc = 0;
            try {
                Integer q = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_geo_question WHERE project_id=? AND deleted=0", Integer.class, pid);
                qc = (q == null ? 0 : q);
            } catch (Exception ignore) { }
            if (qc == 0) {
                r.put("success", false);
                r.put("error", "该项目还没有任何问句，巡检不会产生结果。请先到「问句词库」添加要监测的提问");
                r.put("needQuestion", true);
                return r;
            }
            /* 并发闸门：中转站 poolSize=1，同时跑两批必然 504，不允许重复排队 */
            try {
                Integer running = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_geo_inspect_run WHERE project_id=? AND status='RUNNING' AND deleted=0",
                        Integer.class, pid);
                if (running != null && running > 0) {
                    r.put("success", false);
                    r.put("error", "上一轮巡检正在执行中，请等它跑完再触发（模型通道并发池为 1，重复排队会全部超时）");
                    return r;
                }
            } catch (Exception ignore) { }
            /* token 闸门：余额为 0 直接拒绝，不进队列 */
            Long sid = jdbc.queryForObject("SELECT store_id FROM lc_geo_project WHERE id=?", Long.class, pid);
            if (sid != null) {
                Integer bal = null;
                try {
                    bal = jdbc.queryForObject("SELECT balance FROM lc_store_quota_model WHERE store_id=?",
                            Integer.class, sid);
                } catch (Exception ignore) { }
                if (bal == null || bal <= 0) {
                    r.put("success", false);
                    r.put("error", "token 余额为 0，请先在 SaaS 后台为门店充值后再执行巡检");
                    r.put("needRecharge", true);
                    return r;
                }
            }
            /* 默认通道 = 智云豆包（2026-11-10 起：火山欠费停用、原 minimax 中转 key 401） */
            String models = "zhiyun";
            Object mo = body.get("models");
            if (mo instanceof Collection && !((Collection<?>) mo).isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (Object x : (Collection<?>) mo) {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(String.valueOf(x));
                }
                models = cut(sb.toString(), 100);
            } else if (mo != null && !(mo instanceof Collection)) {
                models = cut(mo, 100);
            }
            int limit = body.get("limit") == null ? 10 : Integer.parseInt(String.valueOf(body.get("limit")));
            final Long fpid = pid;
            final String fmodels = models;
            final int flimit = limit;
            pool.submit(() -> {
                try {
                    ProcessBuilder pb = new ProcessBuilder(PY, PROBE,
                            "--project-id", String.valueOf(fpid),
                            "--models", fmodels,
                            "--limit", String.valueOf(flimit),
                            "--interval", "3");
                    pb.redirectErrorStream(true);
                    pb.directory(new File("/opt/lenscabin-ai-publisher"));
                    Process p = pb.start();
                    int code = p.waitFor();
                    log.info("GEO 巡检结束 project={} exit={}", fpid, code);
                } catch (Exception e) {
                    log.error("GEO 巡检异常 project=" + fpid, e);
                }
            });
            r.put("started", true);
            r.put("tip", "巡检已排队，串行执行（中转站并发池为 1）。结果约几分钟后在下方列表出现");
        } catch (Exception e) {
            log.error("GEO 触发巡检失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    /* ============================ 体检诊断 ============================ */

    /**
     * 体检结论：全部由最近一轮巡检的真实结果推导，不调用模型、不消耗 token。
     * 口径：每一条结论都必须能落到「哪个问句 / 哪个竞品 / 哪张表是空的」，
     * 给不出证据的问题一律不生成，避免变成一堆正确的废话。
     */
    @GetMapping("/merchant/api/geo/diagnose")
    @ResponseBody
    public Map<String, Object> diagnose(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        try {
            /* 归属校验 */
            Long factoryId = (Long) currentSession().getAttribute("factoryId");
            List<Long> stores = visibleStoreIds(factoryId);
            Integer own = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_geo_project WHERE id=? AND store_id IN (" + inClause(stores) + ")",
                    Integer.class, projectId);
            if (own == null || own == 0) {
                r.put("success", false);
                r.put("error", "项目不存在或不属于当前商户");
                return r;
            }
            Map<String, Object> proj = jdbc.queryForMap(
                    "SELECT id, brand_name, industry, service_area, package_type, status FROM lc_geo_project WHERE id=?",
                    projectId);
            r.put("brandName", s(proj.get("brand_name")));
            r.put("industry", s(proj.get("industry")));
            r.put("serviceArea", s(proj.get("service_area")));

            int qc = one("SELECT COUNT(*) FROM lc_geo_question WHERE project_id=? AND deleted=0", projectId);
            int kc = one("SELECT COUNT(*) FROM lc_geo_knowledge WHERE project_id=? AND deleted=0", projectId);
            int cc = one("SELECT COUNT(*) FROM lc_geo_competitor WHERE project_id=? AND deleted=0", projectId);
            r.put("questionCount", qc);
            r.put("knowledgeCount", kc);
            r.put("competitorCount", cc);

            /* 最近一轮已完成的巡检 */
            List<Long> done = jdbc.queryForList(
                    "SELECT id FROM lc_geo_inspect_run WHERE project_id=? AND status='DONE' AND deleted=0 "
                            + "ORDER BY id DESC LIMIT 1", Long.class, projectId);
            Long runId = done.isEmpty() ? null : done.get(0);
            r.put("runId", runId);

            List<Map<String, Object>> issues = new ArrayList<>();

            /* —— 数据准备类问题（没有巡检也能说） —— */
            if (qc == 0) {
                issues.add(issue("HIGH", "还没有任何监测问句",
                        "问句是巡检的输入，没有问句时巡检跑完一条结果都不会有。",
                        "到「问句词库」按顾客真实问法添加提问，建议一次不少于 20 条。", "questions", null));
            } else if (qc < 20) {
                issues.add(issue("MID", "问句覆盖不足",
                        "当前 " + qc + " 条，覆盖不到顾客决策的主要问法，采样结论代表性有限。",
                        "补充到 20 条以上，覆盖「品牌/品类/价格/位置/对比/售后」六类问法。", "questions", null));
            }
            if (kc == 0) {
                issues.add(issue("HIGH", "知识库是空的",
                        "模型回答时没有任何可检索的品牌事实，被提及缺乏内容基础。",
                        "到「知识库」录入品牌介绍、门店信息、主营产品、服务承诺等事实条目。", "knowledge", null));
            }
            if (cc == 0) {
                issues.add(issue("MID", "没有录入竞品",
                        "不录入竞品，巡检算不出「竞品被提到而你没有」的差距。",
                        "到「体检」页录入同城主要竞品名称，逗号分隔可批量加。", "diagnose", null));
            }
            if (runId == null) {
                issues.add(issue("MID", "还没有成功的巡检记录",
                        "所有结论都要以真实巡检为依据，目前没有可用于诊断的采样数据。",
                        "到「巡检」页跑一轮，跑完这里会自动给出结论。", "inspect", null));
            }

            /* —— 结果推导类问题（必须有巡检结果才说） —— */
            if (runId != null) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT question, model, mentioned, recommended, competitor_hits, cited_sources "
                                + "FROM lc_geo_inspect_result WHERE run_id=?", runId);
                int total = rows.size();
                int men = 0, withComp = 0, withSrc = 0;
                List<String> missQ = new ArrayList<>();
                List<String> loseQ = new ArrayList<>();
                for (Map<String, Object> x : rows) {
                    int m = num(x.get("mentioned"));
                    if (m == 1) men++;
                    List<String> hits = parseJsonArray(cut(x.get("competitor_hits"), 2000));
                    List<String> srcs = parseJsonArray(cut(x.get("cited_sources"), 2000));
                    if (!srcs.isEmpty()) withSrc++;
                    if (m == 0) {
                        missQ.add(s(x.get("question")));
                        if (!hits.isEmpty()) {
                            withComp++;
                            loseQ.add(s(x.get("question")) + "（模型提到了：" + String.join("、", hits) + "）");
                        }
                    }
                }
                r.put("sampleCount", total);
                r.put("mentionedCount", men);
                r.put("mentionRate", rate(men, total));

                if (total > 0 && men == 0) {
                    issues.add(issue("HIGH", "全部采样问句都未被提及",
                            "本轮 " + total + " 条采样中，模型回答里一次都没出现该品牌。这是当前最核心的缺口。",
                            "先补知识库事实，再针对下面列出的问句逐条投放信源内容，然后复测。", "knowledge", total));
                } else if (total > 0 && men < total) {
                    issues.add(issue("MID", (total - men) + " 条采样问句未被提及",
                            "本轮 " + total + " 条采样中只有 " + men + " 条提到了该品牌。",
                            "针对未提及的问句补内容与信源，逐条击破。", "questions", total - men));
                }
                if (!loseQ.isEmpty()) {
                    issues.add(issue("HIGH", "有 " + loseQ.size() + " 条问句被竞品抢走",
                            String.join("；", loseQ.subList(0, Math.min(3, loseQ.size()))),
                            "对比竞品在这些问句上的说法，补齐你缺失的卖点与内容。", "sources", loseQ.size()));
                }
                if (total > 0 && withSrc == 0) {
                    issues.add(issue("MID", "模型回答未引用任何信源",
                            "本轮采样里模型没有引用任何外部内容，说明在这些问句下缺少可引用的公开资料。",
                            "到「信源」页挑与本行业相关的平台投放内容，让模型有料可引。", "sources", total));
                }
            }
            /* 没有可判定的问题，明确说「未发现」，不要给假结论 */
            if (issues.isEmpty()) {
                r.put("clean", true);
                r.put("tip", "依据最近一轮巡检结果，未发现可判定的问题。");
            }
            r.put("list", issues);
        } catch (Exception e) {
            log.error("GEO 体检诊断失败", e);
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    private static Map<String, Object> issue(String level, String title, String detail, String action,
                                             String page, Integer hit) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("level", level);
        m.put("title", title);
        m.put("detail", detail);
        m.put("action", action);
        m.put("page", page);
        m.put("hit", hit);
        return m;
    }

    /* ============================ 工单 / 线索 ============================ */

    @GetMapping("/merchant/api/geo/issues")
    @ResponseBody
    public Map<String, Object> issues(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        try {
            r.put("list", jdbc.queryForList(
                    "SELECT id, article_id, reason, LEFT(IFNULL(action,''),200) AS action, status, "
                            + "retest_result FROM lc_geo_issue WHERE deleted=0 AND project_id=? "
                            + "ORDER BY id DESC LIMIT 100", projectId));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }

    @GetMapping("/merchant/api/geo/leads")
    @ResponseBody
    public Map<String, Object> leads(@RequestParam(required = false) Long projectId) {
        Map<String, Object> r = ok();
        if (requireLogin(r) == null) return r;
        if (projectId == null) { r.put("success", false); r.put("error", "缺少参数 projectId"); return r; }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, source_model, source_question, utm_source, utm_campaign, landing_url, "
                            + "name, phone, wechat, intent_level, status, assigned_to "
                            + "FROM lc_geo_lead WHERE deleted=0 AND project_id=? ORDER BY id DESC LIMIT 200",
                    projectId);
            r.put("list", rows);
            /* 归因：哪个模型带来几条线索 */
            r.put("byModel", jdbc.queryForList(
                    "SELECT IFNULL(source_model,'未知') AS model, COUNT(*) AS cnt FROM lc_geo_lead "
                            + "WHERE deleted=0 AND project_id=? GROUP BY source_model ORDER BY cnt DESC",
                    projectId));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", cut(e.getMessage(), 200));
        }
        return r;
    }
}
