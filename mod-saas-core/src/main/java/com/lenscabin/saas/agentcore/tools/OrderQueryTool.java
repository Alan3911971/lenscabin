package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.intArg;
import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 开单查询（只读）：开单前必须查的三件事 —— 这个人是谁、上次配了什么、本店有货可配。
 *
 * 真源说明：门店配镜单在 `lc_spectacle_order`（按 store_id 隔离，含验光度数与镜架镜片明细）。
 * 注意 `lc_order` 是商城订单表，本店只有个位数，且大部分 store_id 为空 ——
 * 查门店开单历史不要用 lc_order。
 */
@Component
public class OrderQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_order_info";
    }

    @Override
    public String description() {
        return "开单查询：①按姓名/手机号查会员与其历史配镜记录（度数、配过的镜架镜片、实付、距上次配镜天数）；"
                + "②查本店在售镜架/镜片（名称、库存、价格）；③查本店近期成交单。"
                + "开单前查历史用 mode=member，查在售清单用 mode=catalog（一次拿回镜架+镜片，比分两次省一轮）。"
                + "要开单、要给老客配第二副、要判断该不该提醒换镜时用；"
                + "查销量和经营分析不要用这个（用 query_sales）。";
    }

    @Override
    public String argsExample() {
        // 示例一律用描述性占位符：写具体姓名会被模型当成真实客户照抄（2026-11-01 实测）
        return "{\"mode\":\"member\",\"keyword\":\"会员姓名或手机号\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String mode = args.get("mode") == null ? "member" : String.valueOf(args.get("mode"));
        // 用 val() 而不是 nvl()：模型漏传时 nvl 会返回「—」，
        // 拿它当关键词会真的去库里 LIKE '%—%'，白跑一趟还查不出东西
        String keyword = val(args, "keyword");
        int limit = Math.min(intArg(args, "limit", 10), 30);

        // 一次拿回客户 + 清单。
        // 拆成两步时实测出问题了（2026-11-01）：模型在第 3、4 轮把两个查询各重复一遍，
        // 4 轮预算全烧在查同上，永远走不到 draft_order。
        // 客户与清单互不依赖，本来就该一次给全。
        if ("all".equalsIgnoreCase(mode)) {
            // 空关键词会变成 LIKE '%%'，把全店会员都捞出来（且查得没意义）
            if (keyword.isEmpty()) {
                return "✗ keyword 为空。用 all 模式时必须给客户姓名或手机号，"
                        + "例如 {\"mode\":\"all\",\"keyword\":\"会员姓名或手机号\"}";
            }
            return "=== 客户与历史 ===\n" + member(ctx, keyword, limit)
                    + "\n=== 本店在售清单 ===\n"
                    + catalog(ctx, "FRAME", limit) + "\n" + catalog(ctx, "LENS", limit);
        }
        // catalog 一次拿回镜架 + 镜片：分两次查要多烧一轮，
        // 而 4 轮预算里每一轮都很贵（2026-11-01 实测跳过程序清单后手上没货可推）
        if ("catalog".equalsIgnoreCase(mode)) {
            return catalog(ctx, "FRAME", limit) + "\n" + catalog(ctx, "LENS", limit);
        }
        if ("frames".equalsIgnoreCase(mode)) {
            return catalog(ctx, "FRAME", limit);
        }
        if ("lens".equalsIgnoreCase(mode)) {
            return catalog(ctx, "LENS", limit);
        }
        if ("recent".equalsIgnoreCase(mode)) {
            return recent(ctx, limit);
        }
        if (keyword.isEmpty()) {
            return "✗ keyword 为空。要查会员就给姓名或手机号，例如 {\"mode\":\"member\",\"keyword\":\"13800138000\"}";
        }
        return member(ctx, keyword, limit);
    }

    /** 会员 + 他的历史配镜记录。开单前必查：度数变化、上次配了什么、多久没换 */
    private String member(AgentToolContext ctx, String keyword, int limit) {
        List<Map<String, Object>> members = ctx.jdbc.queryForList(
                "SELECT id, name, phone, member_level, points, last_visit_at, tags "
                        + "FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                        + "AND (name LIKE ? OR phone LIKE ?) LIMIT 5",
                ctx.storeId, "%" + keyword + "%", "%" + keyword + "%");

        StringBuilder sb = new StringBuilder();
        if (members.isEmpty()) {
            sb.append("本店没有匹配「").append(keyword).append("」的在册会员。\n");
            sb.append("若是新客，仍可开单：直接用他报的姓名/手机号，并在草稿里注明「新客，无历史记录」。\n");
            return sb.toString();
        }

        for (Map<String, Object> m : members) {
            sb.append("【会员】").append(nvl(m.get("name")))
              .append(" 手机 ").append(nvl(m.get("phone")))
              .append(" 等级 ").append(nvl(m.get("member_level")))
              .append(" 积分 ").append(nvl(m.get("points")));
            if (m.get("last_visit_at") != null) {
                sb.append(" 上次到店 ").append(nvl(m.get("last_visit_at")));
            }
            sb.append('\n');
            if (m.get("tags") != null && !nvl(m.get("tags")).isEmpty()) {
                sb.append("  标签：").append(nvl(m.get("tags"))).append('\n');
            }

            // 历史只取最近 5 单：10 单会把上下文撑大到第三轮生成超时（2026-11-01 实测 70s 熔断）
            int historyLimit = Math.min(limit, 5);
            List<Map<String, Object>> orders = ctx.jdbc.queryForList(
                    "SELECT order_no, status, total_amount, actual_pay_amount, frame_name, lens_name,"
                            + " left_sph, left_cyl, left_axis, left_pd, right_sph, right_cyl, right_axis,"
                            + " DATE_FORMAT(created_at,'%Y-%m-%d') d,"
                            + " TIMESTAMPDIFF(DAY, created_at, NOW()) days "
                            + "FROM lc_spectacle_order WHERE store_id=? AND member_id=? "
                            + "ORDER BY created_at DESC LIMIT ?",
                    ctx.storeId, m.get("id"), historyLimit);
            if (orders.isEmpty()) {
                sb.append("  历史配镜：无（新客尚未在本店配过）\n");
                continue;
            }
            sb.append("  历史配镜 ").append(orders.size()).append(" 单：\n");
            int withRx = 0;
            for (Map<String, Object> o : orders) {
                sb.append("    · ").append(nvl(o.get("d"))).append("（").append(nvl(o.get("days"))).append(" 天前）")
                  .append(" ").append(nvl(o.get("order_no")))
                  .append(" 状态 ").append(nvl(o.get("status")))
                  .append(" 镜架 ").append(emptyAs(o, "frame_name", "未记录"))
                  .append(" 镜片 ").append(emptyAs(o, "lens_name", "未记录"))
                  .append(" 实付 ").append(nvl(o.get("actual_pay_amount")))
                  .append('\n');
                String rx = rx(o);
                if (!rx.isEmpty()) {
                    withRx++;
                    sb.append("      验光：").append(rx).append('\n');
                }
            }
            // 一条度数都没有时，汇总成一句话，而不是让模型自己从满屏「—」里猜
            if (withRx == 0) {
                sb.append("  注意：这 ").append(orders.size())
                  .append(" 单都没有记录验光度数，配镜前必须重新验光，不要沿用旧度数。\n");
            }
        }
        return sb.toString();
    }

    /** 在售镜架 / 镜片。开单推荐必须给本店真有的货，不能凭空报型号 */
    private String catalog(AgentToolContext ctx, String type, int limit) {
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT id, name, product_code, retail_price, supply_price, stock, spec_json,"
                        + " lens_function, lens_refractive_index, degree_range "
                        + "FROM lc_merchant_product WHERE type=? AND status='ACTIVE' "
                        + "ORDER BY stock DESC LIMIT ?", type, limit);
        StringBuilder sb = new StringBuilder();
        sb.append(type.equals("FRAME") ? "【本店在售镜架】\n" : "【本店在售镜片】\n");
        if (rows.isEmpty()) {
            sb.append("无。商品档案库里没有该类型的在售商品，开单时不要编型号，如实告诉客户需要调货。\n");
            return sb.toString();
        }
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(nvl(r.get("name")))
              .append("（").append(nvl(r.get("product_code"))).append("）")
              .append(" 零售 ").append(nvl(r.get("retail_price")))
              .append(" 库存 ").append(nvl(r.get("stock")));
            if ("LENS".equals(type)) {
                sb.append(" 功能 ").append(emptyAs(r, "lens_function", "常规"))
                  .append(" 折射率 ").append(emptyAs(r, "lens_refractive_index", "未标"));
            }
            sb.append('\n');
        }
        sb.append("共 ").append(rows.size()).append(" 款。推荐时只从上面挑，不要自己编型号。");
        return sb.toString();
    }

    /** 近期成交单：看本店最近在开什么单、客单价多少 */
    private String recent(AgentToolContext ctx, int limit) {
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT order_no, consumer_name, status, total_amount, actual_pay_amount, frame_name,"
                        + " lens_name, processing_fee, DATE_FORMAT(created_at,'%Y-%m-%d %H:%i') d "
                        + "FROM lc_spectacle_order WHERE store_id=? ORDER BY created_at DESC LIMIT ?",
                ctx.storeId, limit);
        StringBuilder sb = new StringBuilder("【本店近期配镜单】\n");
        if (rows.isEmpty()) {
            sb.append("本店还没有配镜单记录\n");
            return sb.toString();
        }
        long sum = 0;
        for (Map<String, Object> r : rows) {
            sb.append("  - ").append(nvl(r.get("d"))).append(" ").append(nvl(r.get("consumer_name")))
              .append(" ").append(nvl(r.get("order_no")))
              .append(" 状态 ").append(nvl(r.get("status")))
              .append(" 应收 ").append(nvl(r.get("total_amount")))
              .append(" 实付 ").append(nvl(r.get("actual_pay_amount")))
              .append(" 镜架 ").append(emptyAs(r, "frame_name", "-"))
              .append(" 镜片 ").append(emptyAs(r, "lens_name", "-")).append('\n');
            Object pa = r.get("actual_pay_amount");
            if (pa instanceof Number) sum += ((Number) pa).longValue();
        }
        sb.append("合计 ").append(rows.size()).append(" 单，实付总额 ").append(sum)
          .append("，客单价 ").append(rows.isEmpty() ? 0 : sum / rows.size());
        return sb.toString();
    }

    private static String rx(Map<String, Object> o) {
        String l = side(o, "left"), r = side(o, "right");
        String pd = raw(o.get("left_pd"));
        if (pd.isEmpty()) pd = raw(o.get("right_pd"));
        // 三个都没有就整行不输出。
        // 2026-11-01 实测：这里原先判空用的是 nvl()，而 nvl 把 null 显示成「—」，
        // 于是 isEmpty() 永远为假 —— 一条度数都没记的单子照样吐 7 行
        // 「R — / — × — / L — / — × — PD —」，纯噪声还撑爆上下文（坑 #162 的第二次发作）。
        if (l.isEmpty() && r.isEmpty() && pd.isEmpty()) return "";
        return "R " + (r.isEmpty() ? "未记录" : r) + " / L " + (l.isEmpty() ? "未记录" : l)
                + (pd.isEmpty() ? "" : " PD " + pd);
    }

    private static String side(Map<String, Object> o, String p) {
        String sph = raw(o.get(p + "_sph"));
        if (sph.isEmpty()) return "";
        return sph + " / " + raw(o.get(p + "_cyl")) + " × " + raw(o.get(p + "_axis"));
    }

    /**
     * 取原始值判空：null 与空白一律空串，不做任何显示美化。
     * nvl() 是给「显示」用的（null → 「—」），拿它判空等于把占位符当成有值。
     */
    private static String raw(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return s.isEmpty() || "—".equals(s) || "-".equals(s) ? "" : s;
    }

    /** 空串显示成占位，避免模型把「没记录」当成「0」 */
    private static String emptyAs(Map<String, Object> m, String key, String placeholder) {
        String v = nvl(m.get(key));
        return v.isEmpty() ? placeholder : v;
    }

    /** 取参：null、空白、占位「—」都视为缺失 */
    private static String val(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "—".equals(s) || "-".equals(s) ? "" : s;
    }
}
