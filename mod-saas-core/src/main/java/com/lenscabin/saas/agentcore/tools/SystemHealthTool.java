package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 系统体检（只读）：把「看不见但会咬人」的东西数出来。
 *
 * ── 这个岗位为什么是「体检」而不是「开发」 ─────────────────────────────
 * 数字员工不该假装会写代码。它的技术岗只能干一件真有价值的事：
 * 把系统里已经坏掉但没人报的地方数出来 —— 卡住的流水线、压着没人审的草稿、
 * 缺了关键字段的单据。这些不是猜的，每条都能用一个 COUNT 证伪。
 *
 * ── 为什么每条都要给「影响」 ─────────────────────────────────────────
 * 只报数字等于制造噪音（「有 86 条单子没度数」然后呢？）。
 * 每一类异常都要说清它会导致什么后果，否则店长不知道该先修哪个。
 */
@Component
public class SystemHealthTool implements AgentTool {

    @Override
    public String name() {
        return "system_health_check";
    }

    @Override
    public String description() {
        return "系统体检：卡住的流水线、压着未审核的草稿、缺关键字段的单据、24 小时内的新增量。"
                + "每天开工前或怀疑哪里不对时用；它只做只读统计，不会修任何东西。"
                + "它给出的每一条都是可复查的计数，不要把它当实时监控。";
    }

    @Override
    public String argsExample() {
        return "{\"mode\":\"all\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        String mode = args.get("mode") == null ? "all" : String.valueOf(args.get("mode"));
        if ("stuck".equalsIgnoreCase(mode)) return stuck(ctx);
        if ("draft".equalsIgnoreCase(mode)) return drafts(ctx);
        if ("data".equalsIgnoreCase(mode)) return dataQuality(ctx);
        return all(ctx);
    }

    private String all(AgentToolContext ctx) {
        StringBuilder sb = new StringBuilder("【系统体检报告】\n");
        sb.append(stuck(ctx)).append('\n');
        sb.append(drafts(ctx)).append('\n');
        sb.append(dataQuality(ctx)).append('\n');
        sb.append(freshness(ctx));
        return sb.toString();
    }

    /** 卡住的流水线：页面关掉就没人推进，会一直占着队列 */
    private String stuck(AgentToolContext ctx) {
        int n = cnt(ctx, "SELECT COUNT(*) FROM lc_ai_content_pipeline WHERE deleted=0 AND store_id=?"
                + " AND status IN ('VIDEO_GENERATING','GENERATING')"
                + " AND updated_at < DATE_SUB(NOW(), INTERVAL 2 HOUR)");
        StringBuilder sb = new StringBuilder("① 卡住的流水线：").append(n).append(" 条\n");
        if (n == 0) {
            sb.append("   无\n");
            return sb.toString();
        }
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT id, LEFT(IFNULL(title,''),20) t, TIMESTAMPDIFF(HOUR, updated_at, NOW()) hrs "
                        + "FROM lc_ai_content_pipeline WHERE deleted=0 AND store_id=?"
                        + " AND status IN ('VIDEO_GENERATING','GENERATING')"
                        + " AND updated_at < DATE_SUB(NOW(), INTERVAL 2 HOUR)"
                        + " ORDER BY updated_at ASC LIMIT 5", ctx.storeId);
        for (Map<String, Object> r : rows) {
            sb.append("   · #").append(nvl(r.get("id"))).append(" ").append(nvl(r.get("t")))
              .append(" 已卡 ").append(nvl(r.get("hrs"))).append(" 小时\n");
        }
        sb.append("   影响：这些单子永远等不到结果，也不会自动失败。超过 2 小时的会由后台回收，"
                + "回收后文字内容保留、可按图文放行\n");
        return sb.toString();
    }

    /** 压着没人审的草稿：链路上所有「只起草不执行」的产出都堆在这 */
    private String drafts(AgentToolContext ctx) {
        Map<String, String> tables = new LinkedHashMap<>();
        tables.put("ai_sales_agent_order_draft", "预开单");
        tables.put("ai_batch_goods_draft", "批量建档");
        tables.put("ai_refund_compensate_draft", "售后方案");
        StringBuilder sb = new StringBuilder("② 待审核草稿：\n");
        int total = 0;
        int oldest = 0;
        for (Map.Entry<String, String> e : tables.entrySet()) {
            try {
                int n = cnt(ctx, "SELECT COUNT(*) FROM " + e.getKey()
                        + " WHERE store_id=? AND draft_status='PENDING'");
                total += n;
                sb.append("   · ").append(e.getValue()).append(" ").append(n).append(" 条");
                if (n > 0) {
                    Integer days = ctx.jdbc.queryForObject(
                            "SELECT TIMESTAMPDIFF(DAY, MIN(created_at), NOW()) FROM " + e.getKey()
                                    + " WHERE store_id=? AND draft_status='PENDING'",
                            Integer.class, ctx.storeId);
                    int d = days == null ? 0 : days;
                    oldest = Math.max(oldest, d);
                    sb.append("（最旧 ").append(d).append(" 天）");
                }
                sb.append('\n');
            } catch (Exception ex) {
                // 表不存在时不要拖垮整个体检 —— 少一条统计好过整份报告没了
                sb.append("   · ").append(e.getValue()).append(" 无法统计：").append(ex.getMessage()).append('\n');
            }
        }
        if (total == 0) {
            return "② 待审核草稿：无\n";
        }
        sb.append("   影响：草稿不审就永远不会生效。");
        if (oldest >= 3) {
            sb.append("最旧的已压 ").append(oldest).append(" 天，客户可能已经在等了");
        } else {
            sb.append("建议当天清完");
        }
        sb.append('\n');
        return sb.toString();
    }

    /** 数据质量：缺字段的单据会在后续环节变成人肉补数 */
    private String dataQuality(AgentToolContext ctx) {
        StringBuilder sb = new StringBuilder("③ 数据完整度：\n");
        int noRx = cnt(ctx, "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id=?"
                + " AND (left_sph IS NULL OR left_sph='')");
        int noFrame = cnt(ctx, "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id=?"
                + " AND (frame_name IS NULL OR frame_name='')");
        int noLens = cnt(ctx, "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id=?"
                + " AND (lens_name IS NULL OR lens_name='')");
        int noMember = cnt(ctx, "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id=? AND member_id IS NULL");
        int totalOrders = cnt(ctx, "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id=?");

        sb.append("   · 配镜单 ").append(totalOrders).append(" 单，其中：\n");
        sb.append("     - 缺验光度数 ").append(noRx).append(" 单");
        if (noRx > 0) {
            sb.append("：这类单子没法做「度数变化提醒」，客户来第二次时也不知道上次配了多少");
        }
        sb.append('\n');
        sb.append("     - 缺镜架 ").append(noFrame).append(" 单");
        if (noFrame > 0) {
            sb.append("：售后时无法确认用的是哪副架");
        }
        sb.append('\n');
        sb.append("     - 缺镜片 ").append(noLens).append(" 单");
        if (noLens > 0) {
            sb.append("：返工时不知道原镜片型号");
        }
        sb.append('\n');
        sb.append("     - 未关联会员 ").append(noMember).append(" 单");
        if (noMember > 0) {
            sb.append("：这些客户进不了会员运营，等于白卖了");
        }
        sb.append('\n');
        return sb.toString();
    }

    /** 新鲜度：系统到底还有没有在动 */
    private String freshness(AgentToolContext ctx) {
        StringBuilder sb = new StringBuilder("④ 近 24 小时新增：\n");
        Map<String, String> items = new LinkedHashMap<>();
        items.put("lc_spectacle_order", "配镜单");
        items.put("lc_store_refund", "售后单");
        items.put("lc_ai_content_pipeline", "内容流水线");
        for (Map.Entry<String, String> e : items.entrySet()) {
            try {
                int n = cnt(ctx, "SELECT COUNT(*) FROM " + e.getKey()
                        + " WHERE store_id=? AND created_at >= DATE_SUB(NOW(), INTERVAL 24 HOUR)");
                sb.append("   · ").append(e.getValue()).append(" ").append(n).append(" 条\n");
            } catch (Exception ex) {
                sb.append("   · ").append(e.getValue()).append(" 无法统计：").append(ex.getMessage()).append('\n');
            }
        }
        return sb.toString();
    }

    private int cnt(AgentToolContext ctx, String sql) {
        Integer n = ctx.jdbc.queryForObject(sql, Integer.class, ctx.storeId);
        return n == null ? 0 : n;
    }
}
