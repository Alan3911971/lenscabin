package com.lenscabin.admin.service.agentcore.tools;

import com.lenscabin.admin.service.agentcore.AgentTool;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.intArg;
import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.nvl;

/**
 * 门店销售查询（只读）。
 *
 * 数据源 lc_spectacle_order —— 门店的配镜订单，带 store_id。
 * lc_order 是线上商城订单（site_id 维度），门店场景不要用错表。
 */
@Component
public class SalesQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_sales";
    }

    @Override
    public String description() {
        return "查询本店配镜销售：近N天订单数、成交额、客单价、热销镜架/镜片TOP5、按天趋势。"
                + "判断经营状况、找主推品时用；查会员人数不要用这个。";
    }

    @Override
    public String argsExample() {
        return "{\"days\":30}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        int days = intArg(args, "days", 30);

        StringBuilder sb = new StringBuilder();
        sb.append("【销售概览】近 ").append(days).append(" 天\n");

        Map<String, Object> agg = ctx.jdbc.queryForMap(
                "SELECT COUNT(*) AS cnt, IFNULL(SUM(total_amount),0) AS amt "
                        + "FROM lc_spectacle_order WHERE store_id=? "
                        + "AND created_at >= DATE_SUB(NOW(), INTERVAL ? DAY) "
                        + "AND status NOT IN ('CANCELLED','REFUNDED')",
                ctx.storeId, days);
        Object cnt = agg.get("cnt");
        Object amt = agg.get("amt");
        long c = cnt == null ? 0 : ((Number) cnt).longValue();
        double a = amt == null ? 0 : ((Number) amt).doubleValue();
        sb.append("订单数: ").append(c)
          .append(" | 成交额: ¥").append(String.format("%.2f", a))
          .append(" | 客单价: ¥").append(c == 0 ? "0.00" : String.format("%.2f", a / c)).append('\n');

        List<Map<String, Object>> frames = ctx.jdbc.queryForList(
                "SELECT frame_name, COUNT(*) AS c, IFNULL(SUM(total_amount),0) AS amt "
                        + "FROM lc_spectacle_order WHERE store_id=? "
                        + "AND created_at >= DATE_SUB(NOW(), INTERVAL ? DAY) "
                        + "AND status NOT IN ('CANCELLED','REFUNDED') "
                        + "AND frame_name IS NOT NULL AND frame_name<>'' "
                        + "GROUP BY frame_name ORDER BY c DESC LIMIT 5",
                ctx.storeId, days);
        if (!frames.isEmpty()) {
            sb.append("热销镜架TOP5:\n");
            for (Map<String, Object> r : frames) {
                sb.append("  - ").append(nvl(r.get("frame_name")))
                  .append(" ×").append(r.get("c"))
                  .append(" ¥").append(String.format("%.2f", ((Number) r.get("amt")).doubleValue()))
                  .append('\n');
            }
        }

        List<Map<String, Object>> trend = ctx.jdbc.queryForList(
                "SELECT DATE(created_at) AS d, COUNT(*) AS c "
                        + "FROM lc_spectacle_order WHERE store_id=? "
                        + "AND created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY) "
                        + "AND status NOT IN ('CANCELLED','REFUNDED') "
                        + "GROUP BY DATE(created_at) ORDER BY d",
                ctx.storeId);
        if (!trend.isEmpty()) {
            sb.append("近7天订单趋势: ");
            for (Map<String, Object> r : trend) {
                sb.append(nvl(r.get("d"))).append('(').append(r.get("c")).append(") ");
            }
            sb.append('\n');
        }

        if (c == 0) {
            sb.append("（该区间内没有成交订单，不要据此编造经营结论）");
        }
        return sb.toString();
    }
}
