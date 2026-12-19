package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 商品上架/下架到商城（危险工具：只登记待确认动作，不写库）。
 *
 * <p><b>为什么不直接写库</b>：上架会让商品在消费者端（小程序/官网）立即可见，
 * 且是<b>厂家级</b>可见 —— 本商家下全部门店的顾客都会看到。选错商品就等于把错货推给了所有顾客。
 * 所以本工具 {@link #dangerous()} 返回 true，引擎在代码层拦截（{@code AgentEngine} 闸门 2），
 * 只往待确认队列里塞一条动作；真正的写动作由店长在 App 上点「确认上架」后，
 * 走独立端点 {@code POST /merchant/api/app/ai/agent/pending/execute} 执行。
 *
 * <p><b>本工具只做参数体检</b>：商品存在吗？归属本店商家吗？状态值合法吗？
 * 体检不通过就抛 {@link NonRetryable}（不重试，模型换个参数也是一样的错）。
 * <b>它自己一个字段都不写</b> —— 写库只发生在确认后的独立端点里。
 *
 * <p><b>商城 = 平台商城</b>，落点是 {@code lc_merchant_product.status}：
 * 上架 = {@code INACTIVE → ACTIVE}，下架反之。消费者端四个查询全部硬编码
 * {@code status="ACTIVE"}，所以 {@code ON_SALE} / {@code OFF_SALE} 写进去反而让消费者看不见。
 */
@Component
public class ShelfGoodsTool implements AgentTool {

    /** 只写这两个值；其余一律拒绝 */
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_INACTIVE = "INACTIVE";

    /** 参数键：登记时读到的商品当前状态，用于执行时的乐观并发校验 */
    public static final String ARG_EXPECTED_STATUS = "expectedStatus";

    @Override
    public String name() {
        return "shelf_goods";
    }

    @Override
    public String description() {
        return "把商品上架/下架到平台商城（消费者小程序与官网可见的那批）。"
                + "★ 只有店长明确说了「把这款上架」「把某款下架」才用它；"
                + "店长只是问「这款现在在不在架」「哪些该补货」时用 query_goods"
                + "（mode=catalog 的每行带 id 与商城状态），不要用这个。"
                + "本工具不会真的改状态，只生成一张待确认卡片，店长点了「确认上架」才生效。";
    }

    @Override
    public String argsExample() {
        return "{\"productId\":123,\"action\":\"ON\"}";
    }

    @Override
    public boolean dangerous() {
        return true;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        check(args, ctx);
        return "OK（已生成待确认卡片，未上架；需店长在 App 上点「确认上架」才会真的生效）";
    }

    @Override
    public String confirmText(Map<String, Object> args, AgentToolContext ctx) {
        try {
            check(args, ctx);
        } catch (NonRetryable e) {
            // 不抛出去：引擎对 confirmText 的异常是兜底成一行 JSON，店长看不懂。
            // 这里直接把原因写进卡片，店长一眼知道这个动作为什么没成。
            return "✗ 无法生成上架卡片：" + e.getMessage();
        }
        Long productId = longArg(args, "productId");
        boolean on = "ON".equalsIgnoreCase(action(args));

        StringBuilder sb = new StringBuilder();
        sb.append("【商品").append(on ? "上架" : "下架").append("到平台商城】\n");
        sb.append("商品：").append(productName(ctx, productId)).append('\n');
        sb.append("动作：").append(on ? "上架（消费者端立即可见）" : "下架（消费者端不再展示）").append('\n');
        sb.append("影响范围：商城是本厂家统一可见，本次操作后本厂家下全部门店的顾客都能看到。\n");
        sb.append("需要店长点「确认上架」才会真正生效。");
        return sb.toString();
    }

    /**
     * 参数体检：商品存在 → 归属本店商家 → 状态值合法 → 不是重复动作。
     * 任何一步不过都抛 NonRetryable：不重试，因为换个参数也是同一个错。
     */
    private void check(Map<String, Object> args, AgentToolContext ctx) {
        Long productId = longArg(args, "productId");
        if (productId == null) {
            throw new NonRetryable("productId 缺失或不是数字");
        }
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT id, name, status, factory_id FROM lc_merchant_product WHERE id=?", productId);
        if (rows.isEmpty()) {
            throw new NonRetryable("商品不存在（id=" + productId + "），请先用 query_goods 查准确商品编号");
        }
        Map<String, Object> p = rows.get(0);
        Long productFactoryId = asLong(p.get("factory_id"));

        Long storeFactoryId = storeFactoryId(ctx);
        if (storeFactoryId == null) {
            throw new NonRetryable("本店归属商家取不到，无法校验商品归属");
        }
        if (productFactoryId == null || !productFactoryId.equals(storeFactoryId)) {
            throw new NonRetryable("该商品不属于本商家，无权上架或下架");
        }

        String action = action(args);
        if (!"ON".equalsIgnoreCase(action) && !"OFF".equalsIgnoreCase(action)) {
            throw new NonRetryable("action 只能是 ON（上架）或 OFF（下架）");
        }
        String status = p.get("status") == null ? "" : String.valueOf(p.get("status")).trim();
        boolean on = "ON".equalsIgnoreCase(action);
        // 已是目标状态：不是错误，但提示模型别再重复申请
        if (on && STATUS_ACTIVE.equalsIgnoreCase(status)) {
            throw new NonRetryable("该商品已经在架，无需重复上架");
        }
        if (!on && STATUS_INACTIVE.equalsIgnoreCase(status)) {
            throw new NonRetryable("该商品已经下架，无需重复下架");
        }

        /* 记下「店长看到时的状态」：引擎先调 confirmText、再把同一个 args Map 注册成待确认动作，
           所以在这里写进去的值会随 pending 落到任务 outputContent。
           执行端拿它做乐观并发比对：期间被别人改过状态就拒绝执行，让店长重新让 Agent 生成一次。 */
        args.put(ARG_EXPECTED_STATUS, status);
    }

    private String productName(AgentToolContext ctx, Long productId) {
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT name FROM lc_merchant_product WHERE id=?", productId);
        if (rows.isEmpty()) return "（商品 " + productId + "）";
        Object n = rows.get(0).get("name");
        return n == null ? "（商品 " + productId + "）" : String.valueOf(n);
    }

    /** 本店所属商家；取不到返回 null */
    private Long storeFactoryId(AgentToolContext ctx) {
        if (ctx.storeId == null) return null;
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT factory_id FROM lc_store WHERE id=?", ctx.storeId);
        if (rows.isEmpty()) return null;
        return asLong(rows.get(0).get("factory_id"));
    }

    private static Long longArg(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        try {
            return Long.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String action(Map<String, Object> args) {
        Object v = args.get("action");
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static Long asLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).longValue();
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
