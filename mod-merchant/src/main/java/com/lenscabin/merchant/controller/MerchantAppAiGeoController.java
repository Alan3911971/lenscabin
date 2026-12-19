package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.support.AppErrorText;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — GEO 巡检总览（只读，2026-11-13 新建）。
 *
 * <p><b>取数口径（与 PC 端 {@code MerchantGeoController} 保持一致，不重新发明）</b>：
 * <ul>
 *   <li>采样数 = {@code COUNT(*) FROM lc_geo_inspect_result}（全历史明细），
 *       参照 {@code MerchantGeoController#monitor} L387-389「整体指标：全历史采样」；</li>
 *   <li>提及率 = mentioned=1 条数 / 采样数；推荐率 = recommended=1 条数 / 采样数。
 *       公式照抄 {@code MerchantGeoController#rate}（L309-311）：
 *       {@code Math.round(a * 1000.0 / b) / 10.0}，一位小数。
 *       PC 端分母为 0 时给 0；App 契约要求分母为 0 时返回 null（前端显示「—」），
 *       这是唯一的口径差异，分子分母算法本身完全一致；</li>
 *   <li>巡检批次只统计 {@code lc_geo_inspect_run.deleted=0}；<b>明细表
 *       {@code lc_geo_inspect_result} 没有 deleted 列</b>（schema_geo.sql L123-139），
 *       任何 SQL 都不能给它加 deleted 过滤——加了就是 500。</li>
 * </ul>
 *
 * <p><b>门店隔离</b>：{@code lc_geo_project.store_id} 是 BIGINT DEFAULT NULL，
 * 存在平台级（store_id 为 NULL）的全局项目，那是跨租户数据。App 是单店视角，
 * 只允许 {@code p.store_id = ?}，绝不把平台级全局项目算进来。
 * storeId 只从 {@link MerchantAppContext} 取（不接受前端传参），取不到直接失败，
 * <b>绝不回落默认门店、绝不查全表</b>。所有 SQL 用 ? 参数绑定，跨表过滤通过
 * JOIN lc_geo_project p ON p.store_id = ? 实现（不拼 IN 字符串）。
 *
 * <p><b>只读</b>：不提供触发巡检（PC 的 POST /geo/inspect/run 会调模型、扣 token、
 * 且中转站并发池=1，App 端不做，只看结果）。
 *
 * <p><b>为什么 JdbcTemplate 不建 JPA 实体</b>：避免 ddl-auto 反向改已建好的
 * lc_geo_* 表；App 侧已有同类先例（MerchantAppAiMonitorController）。
 *
 * <p><b>鉴权</b>：整类限 MANAGER（与 AI 监控 App 同级）。GEO 涉及品牌在
 * 大模型回答里的提及/推荐数据，普通店员不放开。路径 {@code /merchant/api/app/**}
 * 由 MerchantAppAuthInterceptor 统一做 token 解析与 @RequireAppRole 校验。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppAiGeoController {

    private final JdbcTemplate jdbc;

    public MerchantAppAiGeoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 模型 code → 展示名（来源 schema_geo.sql L19 注释 doubao/wenxin/qwen/deepseek；zhiyun 为巡检默认通道）；未知 code 原样展示 */
    private static final Map<String, String> MODEL_ZH = new LinkedHashMap<>() {{
        put("doubao", "豆包");
        put("deepseek", "DeepSeek");
        put("wenxin", "文心");
        put("qwen", "通义");
        put("zhiyun", "智云豆包");
    }};

    /** 巡检批次 status 中文（语义来源 schema_geo.sql L113 注释 RUNNING/DONE/FAILED） */
    private static final Map<String, String> RUN_STATUS_ZH = new LinkedHashMap<>() {{
        put("RUNNING", "巡检中");
        put("DONE", "已完成");
        put("FAILED", "失败");
    }};

    /**
     * GEO 巡检总览（只读）
     * GET /merchant/api/app/ai/geo
     *
     * <p>返回 {@code {success, kpi, projects, recent, caliber, appStoreId}}，
     * 全部只统计当前门店（store_id = 当前店）的项目与巡检。
     * 比率字段分母为 0 时返回 null（前端显示「—」），不用 0 冒充。
     */
    @GetMapping("/geo")
    public Map<String, Object> geo() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }

            /* ① projects：本店全部项目 + 全历史采样聚合（store_id 参数绑定，JOIN 收敛门店） */
            List<Map<String, Object>> projRows = jdbc.queryForList(
                    "SELECT p.id, p.brand_name, p.target_models"
                            + ", COUNT(d.id) AS cnt"
                            + ", IFNULL(SUM(d.mentioned),0) AS men"
                            + ", IFNULL(SUM(d.recommended),0) AS rec"
                            + " FROM lc_geo_project p"
                            + " LEFT JOIN lc_geo_inspect_result d ON d.project_id = p.id"
                            + " WHERE p.deleted = 0 AND p.store_id = ?"
                            + " GROUP BY p.id ORDER BY p.id",
                    storeId);

            List<Map<String, Object>> projects = new ArrayList<>();
            int sampleTotal = 0;
            int mentionTotal = 0;
            int recommendTotal = 0;
            for (Map<String, Object> row : projRows) {
                int cnt = num(row.get("cnt"));
                int men = num(row.get("men"));
                int rec = num(row.get("rec"));
                sampleTotal += cnt;
                mentionTotal += men;
                recommendTotal += rec;

                Object pid = row.get("id");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", pid);
                m.put("name", row.get("brand_name"));
                m.put("platforms", platformsZh(row.get("target_models")));
                m.put("sampleTotal", cnt);
                m.put("mentionRate", rate(men, cnt));
                m.put("recommendRate", rate(rec, cnt));
                m.put("lastRunAt", projectLastRunAt(pid));
                projects.add(m);
            }

            /* ② KPI：最近一轮（跨本店项目，按 run id 倒序取一条；store_id 参数绑定） */
            List<Map<String, Object>> lastRuns = jdbc.queryForList(
                    "SELECT r.status, r.started_at, r.finished_at"
                            + " FROM lc_geo_inspect_run r"
                            + " JOIN lc_geo_project p ON p.id = r.project_id"
                            + " WHERE r.deleted = 0 AND p.deleted = 0 AND p.store_id = ?"
                            + " ORDER BY r.id DESC LIMIT 1",
                    storeId);
            String lastRunAt = "";
            boolean running = false;
            if (!lastRuns.isEmpty()) {
                Map<String, Object> last = lastRuns.get(0);
                lastRunAt = ft(last.get("finished_at"));
                if (lastRunAt.isEmpty()) {
                    // 未完成/失败的轮次 finished_at 可能为 NULL，退到 started_at 仍能给出时间锚点
                    lastRunAt = ft(last.get("started_at"));
                }
                running = "RUNNING".equals(String.valueOf(last.get("status")));
            }

            Map<String, Object> kpi = new LinkedHashMap<>();
            kpi.put("projectCount", projects.size());
            kpi.put("sampleTotal", sampleTotal);
            kpi.put("mentionRate", rate(mentionTotal, sampleTotal));
            kpi.put("recommendRate", rate(recommendTotal, sampleTotal));
            kpi.put("lastRunAt", lastRunAt);
            kpi.put("running", running);

            /* ③ recent：最近 10 轮（跨本店项目，run id 倒序；store_id 参数绑定）。
             *    明细聚合走 LEFT JOIN（run 可能 0 条结果），GROUP BY r.id 与 PC 端
             *    MerchantGeoController#monitor L411-415 的写法一致（MySQL 5.7 按
             *    主键分组，其余列为函数依赖列）。 */
            List<Map<String, Object>> recent = new ArrayList<>();
            for (Map<String, Object> t : jdbc.queryForList(
                    "SELECT r.id, r.status, r.started_at, r.finished_at, p.brand_name"
                            + ", COUNT(d.id) AS cnt"
                            + ", IFNULL(SUM(d.mentioned),0) AS men"
                            + " FROM lc_geo_inspect_run r"
                            + " JOIN lc_geo_project p ON p.id = r.project_id"
                            + " LEFT JOIN lc_geo_inspect_result d ON d.run_id = r.id"
                            + " WHERE r.deleted = 0 AND p.deleted = 0 AND p.store_id = ?"
                            + " GROUP BY r.id ORDER BY r.id DESC LIMIT 10",
                    storeId)) {
                String at = ft(t.get("finished_at"));
                if (at.isEmpty()) {
                    at = ft(t.get("started_at"));
                }
                String status = String.valueOf(t.get("status"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("at", at);
                m.put("projectName", t.get("brand_name"));
                m.put("sampled", num(t.get("cnt")));
                m.put("mentioned", num(t.get("men")));
                m.put("statusZh", RUN_STATUS_ZH.getOrDefault(status, status));
                recent.add(m);
            }

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("kpi", kpi);
            r.put("projects", projects);
            r.put("recent", recent);
            r.put("caliber", "GEO 口径：API 口径采样值（模型回答里提到/推荐本店的比例），"
                    + "不是搜索排名，不承诺必被推荐");
            r.put("appStoreId", storeId);
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "GEO 巡检", "GEO 巡检数据读取失败，请稍后重试"));
        }
    }

    /** 某项目最近一轮巡检时间（finished_at 为空退 started_at；无轮次返回 ""）。项目已在上游按本店过滤，这里只按 project_id 绑定 */
    private String projectLastRunAt(Object projectId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT started_at, finished_at FROM lc_geo_inspect_run"
                        + " WHERE deleted = 0 AND project_id = ?"
                        + " ORDER BY id DESC LIMIT 1",
                projectId);
        if (rows.isEmpty()) return "";
        String at = ft(rows.get(0).get("finished_at"));
        return at.isEmpty() ? ft(rows.get(0).get("started_at")) : at;
    }

    /** target_models JSON 数组 → 展示名斜杠拼接；解析不了返回 ""（不引入第三方 JSON 依赖，写法照抄 MerchantGeoController#parseJsonArray） */
    private static String platformsZh(Object o) {
        List<String> out = parseJsonArray(o == null ? null : String.valueOf(o));
        if (out.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String code : out) {
            if (sb.length() > 0) sb.append('/');
            sb.append(MODEL_ZH.getOrDefault(code, code));
        }
        return sb.toString();
    }

    /** 极简 JSON 字符串数组解析：["a","b"] -> [a,b]。解析不了返回空（照抄 MerchantGeoController#parseJsonArray L317-331） */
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

    /** 聚合值兜底：无行时 SUM 为 NULL，按 0 报 */
    private static int num(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    /**
     * 百分比，保留 1 位小数（公式照抄 MerchantGeoController#rate L309-311：
     * {@code Math.round(a * 1000.0 / b) / 10.0}）。
     * App 契约差异：分母为 0 返回 null（前端显示「—」），不用 0 冒充。
     */
    private static Double rate(int a, int b) {
        return b == 0 ? null : Math.round(a * 1000.0 / b) / 10.0;
    }

    /** 时间格式化 yyyy-MM-dd HH:mm —— 照抄 MerchantAppAiMonitorController#ft 的写法 */
    private static String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** 统一失败体：App 端只认 success/message，不外抛异常（外抛会被拦截器包成 500） */
    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        /* 异常可能没有 message（如 NPE）：null 会原样发到前端变成「没拉到」而看不到原因 */
        r.put("message", message == null || message.isEmpty() ? "读取失败（后端未返回具体原因）" : message);
        return r;
    }
}
