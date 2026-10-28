package com.lenscabin.admin.service.agentcore.tools;

import com.lenscabin.admin.service.agentcore.AgentTool;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 客群查询（只读）。
 *
 * 所有 SQL 强制带 store_id —— 工具拿到的 ctx.storeId 是唯一隔离手段，
 * 少一个条件就是跨门店数据泄露。
 */
@Component
public class MemberQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_members";
    }

    @Override
    public String description() {
        return "查询本店会员/客群：总人数、等级分布、近N天新增、沉睡会员（超过指定天数未到店）人数与名单。"
                + "做营销方案选客群时用；查库存、查订单不要用这个。";
    }

    @Override
    public String argsExample() {
        return "{\"days\":30,\"sleepDays\":90,\"sample\":10}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        int days = intArg(args, "days", 30);
        int sleepDays = intArg(args, "sleepDays", 90);
        int sample = Math.min(intArg(args, "sample", 10), 30);

        StringBuilder sb = new StringBuilder();
        sb.append("【客群概览】\n");

        Long total = ctx.jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE'",
                Long.class, ctx.storeId);
        sb.append("活跃会员总数: ").append(total == null ? 0 : total).append('\n');

        Long recent = ctx.jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND created_at >= DATE_SUB(NOW(), INTERVAL ? DAY)",
                Long.class, ctx.storeId, days);
        sb.append("近 ").append(days).append(" 天新增: ").append(recent == null ? 0 : recent).append('\n');

        List<Map<String, Object>> levels = ctx.jdbc.queryForList(
                "SELECT member_level, COUNT(*) AS c FROM lc_store_member "
                        + "WHERE store_id=? AND status='ACTIVE' GROUP BY member_level ORDER BY c DESC",
                ctx.storeId);
        sb.append("等级分布: ");
        if (levels.isEmpty()) {
            sb.append("无数据");
        } else {
            for (Map<String, Object> r : levels) {
                sb.append(r.get("member_level")).append('=').append(r.get("c")).append("  ");
            }
        }
        sb.append('\n');

        Long sleeping = ctx.jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                        + "AND (last_visit_at IS NULL OR last_visit_at < DATE_SUB(NOW(), INTERVAL ? DAY))",
                Long.class, ctx.storeId, sleepDays);
        sb.append("沉睡会员(超 ").append(sleepDays).append(" 天未到店): ")
          .append(sleeping == null ? 0 : sleeping).append('\n');

        List<Map<String, Object>> sleeps = ctx.jdbc.queryForList(
                "SELECT name, phone, member_level, last_visit_at FROM lc_store_member "
                        + "WHERE store_id=? AND status='ACTIVE' "
                        + "AND (last_visit_at IS NULL OR last_visit_at < DATE_SUB(NOW(), INTERVAL ? DAY)) "
                        + "ORDER BY last_visit_at IS NULL DESC, last_visit_at ASC LIMIT ?",
                ctx.storeId, sleepDays, sample);
        if (!sleeps.isEmpty()) {
            sb.append("沉睡会员样例(最多").append(sample).append("条):\n");
            for (Map<String, Object> r : sleeps) {
                sb.append("  - ").append(nvl(r.get("name")))
                  .append(" / 等级 ").append(nvl(r.get("member_level")))
                  .append(" / 末次到店 ").append(nvl(r.get("last_visit_at")))
                  .append(" / 电话 ").append(maskPhone(nvl(r.get("phone")))).append('\n');
            }
        }
        return sb.toString();
    }

    static String maskPhone(String p) {
        if (p == null || p.length() < 7) return "—";
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }

    static String nvl(Object o) {
        return o == null ? "—" : String.valueOf(o);
    }

    static int intArg(Map<String, Object> args, String key, int def) {
        Object v = args.get(key);
        if (v == null) return def;
        try {
            return (int) Math.round(Double.parseDouble(String.valueOf(v)));
        } catch (Exception e) {
            return def;
        }
    }
}
