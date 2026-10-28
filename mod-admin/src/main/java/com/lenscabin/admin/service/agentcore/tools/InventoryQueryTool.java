package com.lenscabin.admin.service.agentcore.tools;

import com.lenscabin.admin.service.agentcore.AgentTool;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.intArg;
import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.nvl;

/**
 * 库存查询（只读）。低于安全库存的商品清单 —— 补货和促销选品都靠它。
 */
@Component
public class InventoryQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_inventory";
    }

    @Override
    public String description() {
        return "查询本店库存：低于安全库存的缺货风险商品、滞销（有库存但长期未出库）商品、库存总览。"
                + "做补货建议、选促销品时用；查销量不要用这个。";
    }

    @Override
    public String argsExample() {
        return "{\"mode\":\"low\",\"limit\":15}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String mode = args.get("mode") == null ? "low" : String.valueOf(args.get("mode"));
        int limit = Math.min(intArg(args, "limit", 15), 40);

        StringBuilder sb = new StringBuilder();

        if ("slow".equalsIgnoreCase(mode)) {
            List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                    "SELECT product_name, product_code, available_stock, last_outbound_at "
                            + "FROM lc_store_product WHERE store_id=? AND status='ACTIVE' "
                            + "AND available_stock > 0 "
                            + "AND (last_outbound_at IS NULL OR last_outbound_at < DATE_SUB(NOW(), INTERVAL 60 DAY)) "
                            + "ORDER BY available_stock DESC LIMIT ?",
                    ctx.storeId, limit);
            sb.append("【滞销商品】60天未出库且有库存\n");
            if (rows.isEmpty()) {
                sb.append("无\n");
            }
            for (Map<String, Object> r : rows) {
                sb.append("  - ").append(nvl(r.get("product_name")))
                  .append("（编码 ").append(nvl(r.get("product_code"))).append("）")
                  .append(" 库存 ").append(nvl(r.get("available_stock")))
                  .append(" 末次出库 ").append(nvl(r.get("last_outbound_at"))).append('\n');
            }
            return sb.toString();
        }

        // 默认：低库存预警
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT product_name, product_code, available_stock, safety_stock, sale_price "
                        + "FROM lc_store_product WHERE store_id=? AND status='ACTIVE' "
                        + "AND available_stock <= safety_stock "
                        + "ORDER BY (available_stock - safety_stock) ASC LIMIT ?",
                ctx.storeId, limit);
        sb.append("【低库存预警】可用库存 ≤ 安全库存\n");
        if (rows.isEmpty()) {
            sb.append("无，当前没有低于安全库存的商品\n");
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(nvl(r.get("product_name")))
              .append("（编码 ").append(nvl(r.get("product_code"))).append("）")
              .append(" 可用 ").append(nvl(r.get("available_stock")))
              .append(" / 安全线 ").append(nvl(r.get("safety_stock")))
              .append(" 零售价 ").append(nvl(r.get("sale_price"))).append('\n');
        }

        Map<String, Object> sum = ctx.jdbc.queryForMap(
                "SELECT COUNT(*) AS c, IFNULL(SUM(available_stock),0) AS q "
                        + "FROM lc_store_product WHERE store_id=? AND status='ACTIVE'",
                ctx.storeId);
        sb.append("在售商品 ").append(nvl(sum.get("c")))
          .append(" 款，可用库存合计 ").append(nvl(sum.get("q"))).append(" 件");
        return sb.toString();
    }
}
