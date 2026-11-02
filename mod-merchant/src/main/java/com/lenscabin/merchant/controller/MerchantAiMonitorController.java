package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * AI 数字员工中心 — 监测与分发接口（2026-10-21 从 MerchantAiCenterController 拆分）。
 *
 * <p>原 /merchant/api/ai/monitor、/members、/distribute/accounts、/launch/plans 系统数据接口。
 * 继承 AiCenterBaseController 复用 jdbc 与工具方法。
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class MerchantAiMonitorController extends AiCenterBaseController {

    public MerchantAiMonitorController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                       ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        super(jdbc, runner, schedulerProvider);
    }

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
            try {
                StringBuilder baseWhere = new StringBuilder(" WHERE deleted = 0 AND publish_status = 'PUBLISHED'");
                List<Object> params = new ArrayList<>();
                if (storeId != null) { baseWhere.append(" AND store_id = ?"); params.add(storeId); }
                Integer p = jdbc.queryForObject("SELECT COUNT(*) FROM lc_ai_content_pipeline" + baseWhere + " AND updated_at " + rangeSql, Integer.class, params.toArray());
                if (p != null) published = p;
            } catch (Exception ignore) {}
            if (totalContent > 0) {
                try {
                    // 与分母 totalContent 保持同一口径：必须带 store_id，否则分子是全平台、分母是本店，完成率会被别家数据污染
                    StringBuilder doneWhere = new StringBuilder(" WHERE deleted = 0 AND status='COMPLETED'");
                    List<Object> doneParams = new ArrayList<>();
                    if (storeId != null) { doneWhere.append(" AND store_id = ?"); doneParams.add(storeId); }
                    Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM lc_ai_content_pipeline" + doneWhere, Integer.class, doneParams.toArray());
                    if (done != null) avgScore = Math.round(((double)done / Math.max(1, totalContent)) * 1000.0) / 10.0;
                } catch (Exception ignore) {}
            }
            summary.put("totalViews", totalViews);
            summary.put("totalContent", totalContent);
            summary.put("avgScore", avgScore);
            summary.put("published", published);
            summary.put("completionRate", totalContent > 0 ? Math.round((double)published * 1000.0 / Math.max(1, totalContent)) / 10.0 : 0.0);
            /* 2026-11-02：这两个数以前写死 0（页面永远显示 0 个平台/0 个成员），改为真查 */
            int platformCount = 0, memberCount = 0;
            try {
                Long sid = resolveStoreId();
                if (sid != null) {
                    Integer pc = jdbc.queryForObject("SELECT COUNT(DISTINCT platform) FROM lc_platform_account WHERE store_id = ? AND status = 'ACTIVE'", Integer.class, sid);
                    Integer mc = jdbc.queryForObject("SELECT COUNT(*) FROM lc_user WHERE store_id = ?", Integer.class, sid);
                    platformCount = pc == null ? 0 : pc;
                    memberCount = mc == null ? 0 : mc;
                }
            } catch (Exception ignore) {}
            summary.put("platformCount", platformCount);
            summary.put("memberCount", memberCount);
            r.put("summary", summary);
            List<Map<String, Object>> series = new ArrayList<>();
            /* 2026-11-02 修正：原来这里按 baseViews*(1-i*0.10) 造一条递减曲线，
               图上「趋势」跟真实数据无关，属于把假数据画成结论。改为按天真实聚合，
               没有数据的那天就是 0，不做平滑、不做补涨。 */
            try {
                int days = "90d".equals(range) ? 90 : ("30d".equals(range) ? 30 : 7);
                java.time.LocalDate today = java.time.LocalDate.now();
                java.time.LocalDate fromDay = today.minusDays(days - 1L);
                Long sid = resolveStoreId();
                String storeCond = sid != null ? " AND store_id = ? " : " ";
                Object[] ps = sid != null
                        ? new Object[]{java.sql.Date.valueOf(fromDay), sid}
                        : new Object[]{java.sql.Date.valueOf(fromDay)};
                Map<String, Integer> newByDay = new HashMap<>();
                Map<String, Integer> pubByDay = new HashMap<>();
                List<Map<String, Object>> newRows = jdbc.queryForList(
                        "SELECT DATE(created_at) AS d, COUNT(*) AS c FROM lc_ai_content_pipeline " +
                        "WHERE deleted = 0 AND created_at >= ?" + storeCond + "GROUP BY DATE(created_at)", ps);
                for (Map<String, Object> row : newRows) {
                    newByDay.put(String.valueOf(row.get("d")), ((Number) row.get("c")).intValue());
                }
                List<Map<String, Object>> pubRows = jdbc.queryForList(
                        "SELECT DATE(updated_at) AS d, COUNT(*) AS c FROM lc_ai_content_pipeline " +
                        "WHERE deleted = 0 AND publish_status = 'PUBLISHED' AND updated_at >= ?" + storeCond +
                        "GROUP BY DATE(updated_at)", ps);
                for (Map<String, Object> row : pubRows) {
                    pubByDay.put(String.valueOf(row.get("d")), ((Number) row.get("c")).intValue());
                }
                for (int i = 0; i < days; i++) {
                    java.time.LocalDate d = fromDay.plusDays(i);
                    String key = d.toString();
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("idx", i);
                    p.put("name", String.format("%02d-%02d", d.getMonthValue(), d.getDayOfMonth()));
                    p.put("date", key);
                    p.put("views", newByDay.getOrDefault(key, 0));
                    p.put("reach", pubByDay.getOrDefault(key, 0));
                    series.add(p);
                }
            } catch (Exception e) {
                r.put("seriesError", e.getMessage());
            }
            r.put("series", series);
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
            /* 2026-11-02：原来这里失败会吐 8 个编出来的人名（玄晓东/李翠华…）当成员，
               等于把假数据交给页面。现在只如实报错，列表为空。 */
            r.put("ok", false);
            r.put("error", e.getMessage());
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
            /* 2026-11-02：以前写死 store_id=1，别的门店看到的都是 1 号店的账号 */
            Long sid = resolveStoreId();
            List<Map<String, Object>> rows = sid != null
                ? jdbc.queryForList(
                    "SELECT id, platform, platform_name, account_name, status, today_publish_count, daily_limit, bind_at, last_active_at " +
                    "FROM lc_platform_account WHERE store_id=? ORDER BY id DESC LIMIT 50", sid)
                : jdbc.queryForList(
                    "SELECT id, platform, platform_name, account_name, status, today_publish_count, daily_limit, bind_at, last_active_at " +
                    "FROM lc_platform_account ORDER BY id DESC LIMIT 50");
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
}
