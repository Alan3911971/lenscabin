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
 * 进销存查询（只读）：货从哪来、还剩多少、哪些该补了。
 *
 * 真源说明：`lc_store_product`（门店库存）在本库里是空的，
 * 所以档位与库存一律读 `lc_merchant_product`（总部商品档案库，含 stock / safety_stock），
 * 到货读 `lc_inbound_order`（有 store_id，按门店隔离）。
 * 区别在于：档案库的库存是「总部口径」，不是门店货架口径 —— 输出里必须说清这一点，
 * 免得店长按总部库存直接答应客户。
 */
@Component
public class GoodsQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_goods";
    }

    @Override
    public String description() {
        return "进销存查询：①商品档案（镜架/镜片/成品，库存与进货价）；②低库存预警（库存≤安全库存）；"
                + "③本店近期入库单（供应商、数量、金额）。"
                + "要补货、要建档、要判断某款还能不能卖时用；查销量不要用这个（用 query_sales）。";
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

        if ("catalog".equalsIgnoreCase(mode)) {
            return catalog(ctx, val(args, "type"), val(args, "keyword"), limit);
        }
        if ("inbound".equalsIgnoreCase(mode)) {
            return inbound(ctx, limit);
        }
        return low(ctx, limit);
    }

    private String catalog(AgentToolContext ctx, String type, String keyword, int limit) {
        StringBuilder sql = new StringBuilder(
                "SELECT name, product_code, type, retail_price, supply_price, stock, safety_stock,"
                        + " brand, supplier, need_processing FROM lc_merchant_product WHERE status='ACTIVE'");
        List<Object> params = new ArrayList<>();
        if (!type.isEmpty()) {
            sql.append(" AND type=?");
            params.add(type);
        }
        if (!keyword.isEmpty()) {
            sql.append(" AND (name LIKE ? OR product_code LIKE ? OR brand LIKE ?)");
            params.add("%" + keyword + "%");
            params.add("%" + keyword + "%");
            params.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY stock DESC LIMIT ?");
        params.add(limit);

        List<Map<String, Object>> rows = ctx.jdbc.queryForList(sql.toString(), params.toArray());
        StringBuilder sb = new StringBuilder("【商品档案（总部口径）】");
        if (!type.isEmpty()) sb.append(" 类型 ").append(type);
        if (!keyword.isEmpty()) sb.append(" 关键词 ").append(keyword);
        sb.append('\n');
        if (rows.isEmpty()) {
            sb.append("无匹配商品。建档前先确认这款是不是真的要进，不要为凑数建档。\n");
            return sb.toString();
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(nvl(r.get("name")))
              .append("（").append(nvl(r.get("product_code"))).append("）")
              .append(" 类型 ").append(nvl(r.get("type")))
              .append(" 品牌 ").append(emptyAs(r, "brand", "-"))
              .append(" 库存 ").append(nvl(r.get("stock")))
              .append("/安全 ").append(nvl(r.get("safety_stock")))
              .append(" 进货 ").append(nvl(r.get("supply_price")))
              .append(" 零售 ").append(nvl(r.get("retail_price")))
              .append('\n');
        }
        sb.append("共 ").append(rows.size()).append(" 款。注意这是总部档案库存，不等于本店货架现存。");
        return sb.toString();
    }

    private String low(AgentToolContext ctx, int limit) {
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT name, product_code, type, stock, safety_stock, supply_price, retail_price "
                        + "FROM lc_merchant_product WHERE status='ACTIVE' AND stock <= safety_stock "
                        + "ORDER BY (stock - safety_stock) ASC LIMIT ?", limit);
        StringBuilder sb = new StringBuilder("【低库存预警】库存 ≤ 安全库存（总部口径）\n");
        if (rows.isEmpty()) {
            sb.append("无。当前没有低于安全线的商品\n");
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(nvl(r.get("name")))
              .append("（").append(nvl(r.get("product_code"))).append("）")
              .append(" 现存 ").append(nvl(r.get("stock")))
              .append(" / 安全线 ").append(nvl(r.get("safety_stock")))
              .append(" 类型 ").append(nvl(r.get("type")))
              .append(" 进货价 ").append(nvl(r.get("supply_price"))).append('\n');
        }
        Map<String, Object> sum = ctx.jdbc.queryForMap(
                "SELECT COUNT(*) c, IFNULL(SUM(stock),0) q FROM lc_merchant_product WHERE status='ACTIVE'");
        sb.append("在售 ").append(nvl(sum.get("c"))).append(" 款，库存合计 ").append(nvl(sum.get("q"))).append(" 件");
        return sb.toString();
    }

    private String inbound(AgentToolContext ctx, int limit) {
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT order_no, supplier_name, total_qty, total_amount, status, inbound_type,"
                        + " DATE_FORMAT(created_at,'%Y-%m-%d') d "
                        + "FROM lc_inbound_order WHERE store_id=? ORDER BY created_at DESC LIMIT ?",
                ctx.storeId, limit);
        StringBuilder sb = new StringBuilder("【本店入库单】\n");
        if (rows.isEmpty()) {
            sb.append("本店暂无入库记录\n");
            return sb.toString();
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(nvl(r.get("d"))).append(" ").append(nvl(r.get("order_no")))
              .append(" 供应商 ").append(emptyAs(r, "supplier_name", "未填"))
              .append(" 类型 ").append(emptyAs(r, "inbound_type", "-"))
              .append(" 数量 ").append(nvl(r.get("total_qty")))
              .append(" 金额 ").append(nvl(r.get("total_amount")))
              .append(" 状态 ").append(nvl(r.get("status"))).append('\n');
        }
        return sb.toString();
    }

    private static String emptyAs(Map<String, Object> m, String key, String placeholder) {
        String v = nvl(m.get(key));
        return v.isEmpty() ? placeholder : v;
    }

    /** 取参：null、空白、占位「—」都视为缺失（nvl 会把 null 变成「—」，不能拿它判空） */
    private static String val(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "—".equals(s) || "-".equals(s) ? "" : s;
    }
}
