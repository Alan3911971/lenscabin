package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App「顾客消费明细 / 消费凭证」只读接口（2026-11-09 新建，第 2 批第 10/11 屏）
 *
 * <p><b>为什么单开一个类</b>：这两屏的口径既不是「收款流水」（{@code lc_payment_record}），
 * 也不是「营收明细」的流水视角 —— 它是<b>按顾客归因</b>，主体是
 * {@code lc_spectacle_order}（门店开单）+ {@code lc_store_refund}（退款台账）。
 * 塞进 {@code MerchantAppFinanceController} 会把「一笔流水」和「一个人」两套聚合混在一起。
 *
 * <p><b>归因键是手机号，不是 member_id（这条最容易搞错）</b>。
 * 生产实测（2026-11-09）：手机号 {@code 13851918986} 同时出现在 4 个 {@code member_id}
 * （32 主账号 28 单、0 散客 6 单、1 测试单、34 Alank 1 单）。按 member_id 聚合会把同一个人
 * 拆成 4 行，店长看到必然认为「数据错了」。店长认的是<b>人</b>，所以主键取手机号；
 * member_id 只用来取会员等级做标记。手机号为空的订单聚成一条 {@code NOPHONE} 行，
 * 不丢弃 —— 丢了会让「顾客合计」对不上营收明细。
 *
 * <p><b>金额与状态口径与财务概览同源</b>（规矩 309，同一指标单一统计实现）：
 * {@code status IN ('PAID','COMPLETED','SHIPPED')} + {@code total_amount}，
 * 与 {@code SpectacleOrderRepository.aggregateRevenueStructure()} 完全一致。
 * 不用 {@code actual_pay_amount} —— 它在 PENDING_PROCESS 单上只有 200 而 total 是 3,575
 * （是定金不是货款），混用会让两个页面的「消费额」对不上。
 * 退款按 {@code lc_store_refund} <b>全部状态</b>求和（「申请口径」），与财务对账页一致。
 *
 * <p>含顾客手机号与消费金额，整类限 {@code MANAGER}；返回体的手机号一律走
 * {@link #maskPhone(String)}，{@code cid} 用原文只用于同店定位、前端不直接展示。
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppCustomerController {

    /** 手机号为空的顾客桶 key。前端原样回传，服务端识别后走 {@code IS NULL OR ''} 条件。 */
    private static final String NOPHONE = "NOPHONE";

    /** 与 aggregateRevenueStructure 同一状态口径，改这里必须同步改那里。 */
    private static final String PAID_STATUS = "'PAID','COMPLETED','SHIPPED'";

    private final JdbcTemplate jdbc;

    public MerchantAppCustomerController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 顾客消费列表（按手机号聚合，消费额降序）
     * GET /merchant/api/app/customers?page=1&amp;size=20&amp;q=
     *
     * <p>{@code q} 支持姓名 / 手机号模糊查（店长现场找人用）。传进来先做长度裁剪，
     * 不拼原始 SQL —— 用 {@code ?} 占位符。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/customers")
    public Map<String, Object> customers(@RequestParam(required = false) String q,
                                        @RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        Long storeId = requireStore();
        int sz = Math.max(1, Math.min(size, 50));
        int pg = Math.max(1, page);

        String kw = q == null ? "" : q.trim();
        if (kw.length() > 30) kw = kw.substring(0, 30);

        String agg =
                "SELECT IFNULL(NULLIF(TRIM(o.consumer_phone), ''), '" + NOPHONE + "') AS phone,"
                        + " MAX(NULLIF(TRIM(o.consumer_name), '')) AS nm,"
                        + " COUNT(*) AS orders,"
                        + " IFNULL(SUM(o.total_amount), 0) AS amount,"
                        + " MAX(o.created_at) AS lastAt"
                        + " FROM lc_spectacle_order o"
                        + " WHERE o.store_id = ? AND o.status IN (" + PAID_STATUS + ")"
                        + " GROUP BY phone";
        List<Object> aggArgs = new ArrayList<>();
        aggArgs.add(storeId);

        // 姓名/手机号筛选放在聚合之后：聚合一行的 nm 是 MAX，先过滤明细会导致
        // 「同一个手机号有的单有名字有的没名字」时行数变化。所以用 HAVING 过滤聚合结果。
        String having = "";
        List<Object> havingArgs = new ArrayList<>();
        if (!kw.isEmpty()) {
            having = " HAVING (nm LIKE ? OR phone LIKE ?)";
            havingArgs.add("%" + kw + "%");
            havingArgs.add("%" + kw + "%");
        }

        String refundAgg =
                "SELECT IFNULL(NULLIF(TRIM(r.customer_phone), ''), '" + NOPHONE + "') AS phone,"
                        + " COUNT(*) AS c, IFNULL(SUM(r.refund_amount), 0) AS amt"
                        + " FROM lc_store_refund r WHERE r.store_id = ? GROUP BY phone";

        String base = "SELECT a.phone AS cid, a.nm AS name, a.orders AS orders, a.amount AS amount,"
                + " IFNULL(b.c, 0) AS refundCount, IFNULL(b.amt, 0) AS refund, a.lastAt AS lastAt"
                + " FROM (" + agg + having + ") a"
                + " LEFT JOIN (" + refundAgg + ") b ON b.phone = a.phone";

        // 参数顺序必须严格按 SQL 文本出现顺序：agg.store_id → having → refundAgg.store_id。
        // base 里 refundAgg 排在 having 之后，所以 storeId 要在尾巴上再补一个。
        List<Object> countArgs = new ArrayList<>(aggArgs);
        countArgs.addAll(havingArgs);
        countArgs.add(storeId);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM (" + base + ") t", Long.class,
                countArgs.toArray());

        List<Object> pageArgs = new ArrayList<>(countArgs);
        pageArgs.add(sz);
        pageArgs.add((pg - 1) * sz);
        List<Map<String, Object>> rows = jdbc.queryForList(
                base + " ORDER BY a.amount DESC, a.phone ASC LIMIT ? OFFSET ?", pageArgs.toArray());

        // 会员等级：同一手机号可能挂多个 member_id，取等级最高的那个（金卡 > 银卡 > 普通）
        Map<String, String> levelByPhone = memberLevels(storeId);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String cid = String.valueOf(row.get("cid"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("cid", cid);                                    // 原文，仅用于深链定位
            m.put("name", row.get("name"));
            m.put("phone", NOPHONE.equals(cid) ? null : maskPhone(cid));
            m.put("orders", row.get("orders"));
            m.put("amount", row.get("amount"));
            m.put("refundCount", row.get("refundCount"));
            m.put("refund", row.get("refund"));
            m.put("net", new BigDecimal(String.valueOf(row.get("amount")))
                    .subtract(new BigDecimal(String.valueOf(row.get("refund")))));
            m.put("lastAt", row.get("lastAt") == null ? null : String.valueOf(row.get("lastAt")));
            m.put("memberLevel", levelByPhone.get(cid));
            list.add(m);
        }

        // ---- 汇总（全店，不受分页/筛选影响）----
        Map<String, Object> s = new LinkedHashMap<>();
        Map<String, Object> sum = jdbc.queryForMap(
                "SELECT COUNT(DISTINCT IFNULL(NULLIF(TRIM(o.consumer_phone), ''), '" + NOPHONE + "')) AS cust,"
                        + " COUNT(*) AS orders, IFNULL(SUM(o.total_amount), 0) AS amount"
                        + " FROM lc_spectacle_order o"
                        + " WHERE o.store_id = ? AND o.status IN (" + PAID_STATUS + ")", storeId);
        Map<String, Object> rsum = jdbc.queryForMap(
                "SELECT COUNT(*) AS c, IFNULL(SUM(refund_amount), 0) AS amt FROM lc_store_refund"
                        + " WHERE store_id = ?", storeId);
        s.put("customers", sum.get("cust"));
        s.put("orders", sum.get("orders"));
        s.put("amount", sum.get("amount"));
        s.put("refundCount", rsum.get("c"));
        s.put("refund", rsum.get("amt"));
        s.put("net", new BigDecimal(String.valueOf(sum.get("amount")))
                .subtract(new BigDecimal(String.valueOf(rsum.get("amt")))));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("summary", s);
        r.put("total", total == null ? 0 : total);
        r.put("page", pg);
        r.put("size", sz);
        r.put("list", list);
        return r;
    }

    /**
     * 单个顾客的消费明细（汇总 + 支付方式分布 + 订单/退款流水）
     * GET /merchant/api/app/customers/detail?cid=13851918986
     *
     * <p>流水最多回 200 条：App 这屏是「翻一翻」，不是台账导出；超过 200 提示去电脑端。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/customers/detail")
    public Map<String, Object> detail(@RequestParam String cid) {
        Long storeId = requireStore();
        String key = cid == null ? "" : cid.trim();
        if (key.isEmpty()) throw new IllegalArgumentException("缺少顾客标识");

        String[] cond = phoneCond(key, "o.consumer_phone");
        Object[] args = {storeId, cond[1]};

        Map<String, Object> head = jdbc.queryForMap(
                "SELECT COUNT(*) AS orders, IFNULL(SUM(o.total_amount), 0) AS amount,"
                        + " MIN(o.created_at) AS firstAt, MAX(o.created_at) AS lastAt,"
                        + " MAX(NULLIF(TRIM(o.consumer_name), '')) AS nm"
                        + " FROM lc_spectacle_order o"
                        + " WHERE o.store_id = ? AND o.status IN (" + PAID_STATUS + ")"
                        + " AND " + cond[0], args);

        String[] rcond = phoneCond(key, "r.customer_phone");
        Map<String, Object> rhead = jdbc.queryForMap(
                "SELECT COUNT(*) AS c, IFNULL(SUM(r.refund_amount), 0) AS amt,"
                        + " MAX(NULLIF(TRIM(r.customer_name), '')) AS nm"
                        + " FROM lc_store_refund r WHERE r.store_id = ? AND " + rcond[0],
                new Object[]{storeId, rcond[1]});

        String nm = head.get("nm") != null ? String.valueOf(head.get("nm"))
                : (rhead.get("nm") == null ? null : String.valueOf(rhead.get("nm")));

        Map<String, Object> h = new LinkedHashMap<>();
        h.put("cid", key);
        h.put("name", nm);
        h.put("phone", NOPHONE.equals(key) ? null : maskPhone(key));
        h.put("orders", head.get("orders"));
        h.put("amount", head.get("amount"));
        h.put("refundCount", rhead.get("c"));
        h.put("refund", rhead.get("amt"));
        h.put("net", new BigDecimal(String.valueOf(head.get("amount")))
                .subtract(new BigDecimal(String.valueOf(rhead.get("amt")))));
        h.put("firstAt", head.get("firstAt") == null ? null : String.valueOf(head.get("firstAt")));
        h.put("lastAt", head.get("lastAt") == null ? null : String.valueOf(head.get("lastAt")));
        h.put("memberLevel", NOPHONE.equals(key) ? null : memberLevels(storeId).get(key));

        // 支付方式分布：只统计已成交单，与头部金额同一批数据
        Map<String, Object> byPay = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT IFNULL(NULLIF(TRIM(o.payment_method), ''), 'UNKNOWN') AS pm,"
                        + " COUNT(*) AS c, IFNULL(SUM(o.total_amount), 0) AS amt"
                        + " FROM lc_spectacle_order o"
                        + " WHERE o.store_id = ? AND o.status IN (" + PAID_STATUS + ")"
                        + " AND " + cond[0] + " GROUP BY pm ORDER BY amt DESC", args)) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("count", row.get("c"));
            one.put("amount", row.get("amt"));
            byPay.put(String.valueOf(row.get("pm")), one);
        }

        String sql = "SELECT 'ORDER' AS kind, o.id AS rid, o.order_no AS orderNo,"
                + " o.total_amount AS amount, o.status AS status,"
                + " o.payment_method AS platform, o.created_at AS at,"
                + " TRIM(BOTH ' · ' FROM CONCAT_WS(' · ', NULLIF(TRIM(o.frame_name), ''),"
                + " NULLIF(TRIM(o.lens_name), ''))) AS item,"
                + " o.staff_name AS staff"
                + " FROM lc_spectacle_order o"
                + " WHERE o.store_id = ? AND o.status IN (" + PAID_STATUS + ")"
                + " AND " + cond[0]
                + " UNION ALL "
                + "SELECT 'REFUND', r.id, o.order_no, r.refund_amount, r.status, r.platform, r.created_at,"
                + " TRIM(BOTH ' · ' FROM CONCAT_WS(' · ', NULLIF(TRIM(r.refund_type), ''),"
                + " NULLIF(TRIM(r.after_sale_type), ''))), r.handled_by"
                + " FROM lc_store_refund r LEFT JOIN lc_spectacle_order o ON o.id = r.order_id"
                + " WHERE r.store_id = ? AND " + rcond[0];

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM (" + sql + ") t ORDER BY t.at DESC, t.kind ASC, t.rid DESC LIMIT 200",
                storeId, cond[1], storeId, rcond[1]);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", row.get("kind"));
            m.put("id", row.get("rid"));
            m.put("orderNo", row.get("orderNo"));
            m.put("amount", row.get("amount"));
            m.put("status", row.get("status"));
            m.put("platform", row.get("platform"));
            m.put("at", row.get("at") == null ? null : String.valueOf(row.get("at")));
            m.put("item", row.get("item"));
            m.put("staff", row.get("staff"));
            list.add(m);
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("head", h);
        r.put("byPay", byPay);
        r.put("list", list);
        return r;
    }

    /**
     * 单笔消费凭证（订单 or 退款）
     * GET /merchant/api/app/customers/receipt?kind=ORDER&amp;id=123
     *
     * <p>只要一笔，且必须属于当前门店 —— {@code where id = ? and store_id = ?} 是
     * 唯一的越权防线：光靠 id 递增就能读到别家店的单，所以这两个条件缺一不可。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/customers/receipt")
    public Map<String, Object> receipt(@RequestParam String kind,
                                      @RequestParam Long id) {
        Long storeId = requireStore();
        String k = kind == null ? "" : kind.trim().toUpperCase();

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("kind", k);

        if ("ORDER".equals(k)) {
            List<Map<String, Object>> os = jdbc.queryForList(
                    "SELECT * FROM lc_spectacle_order WHERE id = ? AND store_id = ?", id, storeId);
            if (os.isEmpty()) throw new IllegalArgumentException("找不到这笔订单（或不属于当前门店）");
            Map<String, Object> o = os.get(0);
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("orderNo", o.get("order_no"));
            h.put("amount", o.get("total_amount"));
            h.put("status", o.get("status"));
            h.put("at", o.get("created_at") == null ? null
                    : String.valueOf(o.get("created_at")));
            h.put("customer", o.get("consumer_name"));
            h.put("phone", maskPhone(o.get("consumer_phone") == null ? null
                    : String.valueOf(o.get("consumer_phone"))));
            h.put("platform", o.get("payment_method"));
            h.put("staff", o.get("staff_name"));
            h.put("channel", o.get("channel_name"));

            List<Map<String, Object>> items = new ArrayList<>();
            items.add(item("镜架", o.get("frame_name"), o.get("frame_price")));
            items.add(item("镜片", o.get("lens_name"), o.get("lens_price")));
            items.add(item("加工费", null, o.get("processing_fee")));
            r.put("head", h);
            r.put("items", items);
            r.put("discount", o.get("discount_amount"));
            r.put("total", o.get("total_amount"));
            r.put("cid", o.get("consumer_phone") == null ? NOPHONE
                    : String.valueOf(o.get("consumer_phone")));
            return r;
        }

        if ("REFUND".equals(k)) {
            List<Map<String, Object>> xs = jdbc.queryForList(
                    "SELECT r.*, o.order_no AS o_no, o.total_amount AS o_amount,"
                            + " o.payment_method AS o_pay, o.staff_name AS o_staff"
                            + " FROM lc_store_refund r LEFT JOIN lc_spectacle_order o ON o.id = r.order_id"
                            + " WHERE r.id = ? AND r.store_id = ?", id, storeId);
            if (xs.isEmpty()) throw new IllegalArgumentException("找不到这笔退款（或不属于当前门店）");
            Map<String, Object> x = xs.get(0);
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("orderNo", x.get("o_no"));
            h.put("amount", x.get("refund_amount"));
            h.put("status", x.get("status"));
            h.put("at", x.get("created_at") == null ? null : String.valueOf(x.get("created_at")));
            h.put("customer", x.get("customer_name"));
            h.put("phone", maskPhone(x.get("customer_phone") == null ? null
                    : String.valueOf(x.get("customer_phone"))));
            h.put("platform", x.get("platform"));
            h.put("staff", x.get("handled_by"));
            h.put("reason", x.get("reason"));
            h.put("refundType", x.get("refund_type"));
            h.put("afterSaleType", x.get("after_sale_type"));
            h.put("orderAmount", x.get("o_amount"));
            h.put("orderPay", x.get("o_pay"));
            h.put("orderStaff", x.get("o_staff"));
            r.put("head", h);
            r.put("cid", x.get("customer_phone") == null ? NOPHONE
                    : String.valueOf(x.get("customer_phone")));
            return r;
        }

        throw new IllegalArgumentException("kind 只支持 ORDER / REFUND");
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private Long requireStore() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) throw new IllegalStateException("未登录或门店信息缺失");
        return storeId;
    }

    /**
     * 手机号条件。返回 {@code [sql 片段, 参数]}：
     * <ul>
     *   <li>{@code NOPHONE} → {@code (col IS NULL OR TRIM(col) = '')}，无参数占位</li>
     *   <li>普通手机号 → {@code TRIM(col) = ?}</li>
     * </ul>
     * 用 TRIM 是为了兜住生产里带空格的脏值（退款表 customer_phone 是 varchar(255)，
     * 人工录入过）。
     */
    private String[] phoneCond(String key, String col) {
        // 两个分支都必须正好一个 ? 占位符 —— 调用方一律按 [storeId, arg] 传参，
        // 这里给「无参数片段」会让 JdbcTemplate 报参数个数不符。
        if (NOPHONE.equalsIgnoreCase(key)) {
            return new String[]{"IFNULL(NULLIF(TRIM(" + col + "), ''), '" + NOPHONE + "') = ?", NOPHONE};
        }
        return new String[]{"TRIM(" + col + ") = ?", key};
    }

    /**
     * 手机号 → 会员等级。同一手机号挂多个 member_id 时取等级最高的
     * （GOLD/金卡 > SILVER/银卡 > 其他 > NORMAL）。没有会员记录就不给值，前端不显示标签。
     */
    private Map<String, String> memberLevels(Long storeId) {
        Map<String, String> out = new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT DISTINCT TRIM(o.consumer_phone) AS ph, u.member_level AS lv"
                        + " FROM lc_spectacle_order o JOIN lc_user u ON u.id = o.member_id"
                        + " WHERE o.store_id = ? AND o.member_id IS NOT NULL"
                        + " AND o.consumer_phone IS NOT NULL AND TRIM(o.consumer_phone) <> ''"
                        + " AND u.member_level IS NOT NULL", storeId);
        for (Map<String, Object> row : rows) {
            String ph = String.valueOf(row.get("ph"));
            String lv = String.valueOf(row.get("lv"));
            String old = out.get(ph);
            if (old == null || rank(lv) > rank(old)) out.put(ph, lv);
        }
        return out;
    }

    private int rank(String lv) {
        String s = lv == null ? "" : lv.toUpperCase();
        if (s.contains("GOLD") || s.contains("金")) return 4;
        if (s.contains("SILVER") || s.contains("银")) return 3;
        if (s.contains("VIP") || s.contains("钻")) return 2;
        return 1;
    }

    private Map<String, Object> item(String label, Object name, Object price) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("name", name);
        m.put("price", price);
        return m;
    }

    /** 与财务控制器同一掩码规则：保留前 3 后 4，中间四位星号。 */
    private String maskPhone(String phone) {
        if (phone == null) return null;
        String p = phone.trim();
        if (p.length() < 7) return p;
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }
}
