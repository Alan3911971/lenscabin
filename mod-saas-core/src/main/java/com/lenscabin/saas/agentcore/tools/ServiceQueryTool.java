package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.intArg;
import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 售后/客服查询（只读）：哪些单子还没处理完、客户说了什么。
 *
 * ── 为什么会话要按手机号关联本店会员 ─────────────────────────────────
 * `lc_customer_service_session` **没有 store_id 列**，直接查会看到别家门店的会话。
 * 所以这里用手机号 INNER JOIN `lc_store_member` 把它收口到本店：
 * 只有本店在册会员发起的会话才会被看到。
 * 这是数据隔离的兜底，不是优化 —— 少部分（不在册的新客会话）会因此看不到，
 * 但比起把别家客户的对话念给本店听，前者可接受。
 */
@Component
public class ServiceQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_service";
    }

    @Override
    public String description() {
        return "售后客服查询：①待处理退款/退货/换货单（含原因、金额、类型）；②本店会员的客服会话与最近对话。"
                + "要处理投诉、要判断该退款还是返工、要给出补偿方案时用；"
                + "查销量和经营分析不要用这个。";
    }

    @Override
    public String argsExample() {
        return "{\"mode\":\"pending\",\"limit\":10}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String mode = args.get("mode") == null ? "pending" : String.valueOf(args.get("mode"));
        int limit = Math.min(intArg(args, "limit", 10), 30);

        if ("session".equalsIgnoreCase(mode)) {
            return sessions(ctx, limit);
        }
        if ("all".equalsIgnoreCase(mode)) {
            return refunds(ctx, null, limit);
        }
        return refunds(ctx, "pending", limit);
    }

    /** 待处理的售后单。客服 Agent 上来的第一件事就是看这个 */
    private String refunds(AgentToolContext ctx, String only, int limit) {
        boolean pendingOnly = "pending".equalsIgnoreCase(only);
        StringBuilder sql = new StringBuilder(
                "SELECT r.id, r.order_id, r.customer_name, r.customer_phone,"
                        + " r.refund_type, r.after_sale_type, r.refund_amount, r.status, r.reason,"
                        + " r.remake_count, r.warranty_status, r.old_prescription, r.new_prescription,"
                        + " DATE_FORMAT(r.created_at,'%Y-%m-%d %H:%i') d,"
                        + " TIMESTAMPDIFF(DAY, r.created_at, NOW()) days "
                        + "FROM lc_store_refund r WHERE r.store_id=?");
        List<Object> params = new ArrayList<>();
        params.add(ctx.storeId);
        if (pendingOnly) {
            sql.append(" AND r.status IN ('SUBMITTED','RETURN_SHIPPED')");
        }
        sql.append(" ORDER BY r.created_at DESC LIMIT ?");
        params.add(limit);

        List<Map<String, Object>> rows = ctx.jdbc.queryForList(sql.toString(), params.toArray());
        StringBuilder sb = new StringBuilder(pendingOnly ? "【本店待处理售后单】\n" : "【本店售后单】\n");
        if (rows.isEmpty()) {
            sb.append(pendingOnly ? "无。当前没有待处理的退款/退货/换货\n" : "本店暂无售后记录\n");
            return sb.toString();
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - #").append(nvl(r.get("id")))
              .append(" ").append(nvl(r.get("d"))).append("（").append(nvl(r.get("days"))).append(" 天前）")
              .append(" ").append(emptyAs(r, "customer_name", "未留名"))
              .append(" ").append(emptyAs(r, "customer_phone", "未留电话"))
              .append(" 类型 ").append(typeName(r.get("refund_type")))
              .append(" 金额 ").append(nvl(r.get("refund_amount")))
              .append(" 状态 ").append(nvl(r.get("status"))).append('\n');
            sb.append("      原因：").append(emptyAs(r, "reason", "未填写")).append('\n');
            if (r.get("remake_count") != null && ((Number) r.get("remake_count")).intValue() > 0) {
                sb.append("      已返工 ").append(nvl(r.get("remake_count"))).append(" 次");
                sb.append("，保修 ").append(emptyAs(r, "warranty_status", "未标注")).append('\n');
            }
            String oldRx = nvl(r.get("old_prescription"));
            String newRx = nvl(r.get("new_prescription"));
            if (!oldRx.isEmpty() || !newRx.isEmpty()) {
                sb.append("      度数：原 ").append(oldRx.isEmpty() ? "未记录" : oldRx)
                  .append(" → 新 ").append(newRx.isEmpty() ? "未记录" : newRx).append('\n');
            }
        }
        sb.append("共 ").append(rows.size()).append(" 单。");
        if (pendingOnly) sb.append("超过 3 天未处理的要先处理，客户等越久越容易升级成投诉。");
        return sb.toString();
    }

    /** 客服会话。按手机号关联本店会员做隔离（见类注释） */
    private String sessions(AgentToolContext ctx, int limit) {
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT s.id, s.user_name, s.phone, s.status, s.last_message,"
                        + " DATE_FORMAT(s.updated_at,'%Y-%m-%d %H:%i') d,"
                        + " TIMESTAMPDIFF(HOUR, s.updated_at, NOW()) hrs "
                        + "FROM lc_customer_service_session s "
                        + "INNER JOIN lc_store_member m ON m.phone = s.phone AND m.store_id = ? "
                        + "ORDER BY s.updated_at DESC LIMIT ?", ctx.storeId, limit);
        StringBuilder sb = new StringBuilder("【本店会员的客服会话】\n");
        if (rows.isEmpty()) {
            sb.append("无。本店在册会员当前没有客服会话\n");
            return sb.toString();
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(emptyAs(r, "user_name", "未留名"))
              .append(" ").append(nvl(r.get("phone")))
              .append(" 状态 ").append(nvl(r.get("status")))
              .append(" 最后活动 ").append(nvl(r.get("d")))
              .append("（").append(nvl(r.get("hrs"))).append(" 小时前）").append('\n');
            sb.append("      最后一句：").append(emptyAs(r, "last_message", "无")).append('\n');

            List<Map<String, Object>> msgs = ctx.jdbc.queryForList(
                    "SELECT sender, content, DATE_FORMAT(created_at,'%H:%i') t "
                            + "FROM lc_customer_service_message WHERE session_id=? "
                            + "ORDER BY created_at DESC LIMIT 5", r.get("id"));
            if (!msgs.isEmpty()) {
                sb.append("      最近对话：\n");
                for (int i = msgs.size() - 1; i >= 0; i--) {
                    Map<String, Object> m = msgs.get(i);
                    sb.append("        ").append(nvl(m.get("t"))).append(" ")
                      .append(nvl(m.get("sender"))).append("：").append(nvl(m.get("content"))).append('\n');
                }
            }
        }
        return sb.toString();
    }

    private static String typeName(Object v) {
        String s = nvl(v);
        if ("REFUND".equalsIgnoreCase(s)) return "仅退款";
        if ("RETURN".equalsIgnoreCase(s)) return "退货退款";
        if ("EXCHANGE".equalsIgnoreCase(s)) return "换货";
        return s.isEmpty() ? "未分类" : s;
    }

    private static String emptyAs(Map<String, Object> m, String key, String placeholder) {
        String v = nvl(m.get(key));
        return v.isEmpty() ? placeholder : v;
    }
}
