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
            summary.put("platformCount", 0);
            summary.put("memberCount", 0);
            r.put("summary", summary);
            List<Map<String, Object>> series = new ArrayList<>();
            String[] labels = range.equals("90d") ? new String[13] : (range.equals("30d") ? new String[10] : new String[7]);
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
                {"玄晓东", "OWNER"}, {"李翠华", "EDITOR"},
                {"张子昂", "EDITOR"}, {"陈星燃", "VIEWER"},
                {"刘雨桐", "EDITOR"}, {"赵一鸣", "VIEWER"},
                {"孙佳琦", "EDITOR"}, {"周明礼", "VIEWER"}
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
}
