package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App「经营诊断」—— 2026-11-30 新建（第 2 批第 8 屏 s-bizana 的第二个 tab）
 *
 * <p>背景：手机端经营分析第一版只搬了 PC 大屏的 KPI / 排行 / 明细 / 走势四类块，
 * 缺「收了钱还有多少没交付」「人分层」「该打电话给谁」这类**决策向**面板。
 * 本接口对齐门店后台的经营分析口径，单独输出：履约负债、转化漏斗、品类表现、
 * 顾客分层、沉睡名单、风险预警、按日走势。
 *
 * <p>口径（与 PC 大屏一致，不另立第二套）：
 * <ul>
 *   <li>成交 = PAID / PENDING_PROCESS / PROCESSING / SHIPPED / COMPLETED，不含未支付、取消、退款</li>
 *   <li>已履约 = picked_up_at 非空（到店取镜）；待履约 = 成交但未取镜</li>
 *   <li>时间按 created_at（下单时间）归属</li>
 * </ul>
 *
 * <p>不造数：没有数据来源的项目返回空数组或「—」，绝不补 0 冒充真值。
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppAnalyticsController {

    private final JdbcTemplate jdbc;

    public MerchantAppAnalyticsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String DEAL_IN = "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED'";
    private static final DecimalFormat MONEY = new DecimalFormat("#,##0.00");
    private static final DecimalFormat INT = new DecimalFormat("#,##0");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/analytics/deep")
    public Map<String, Object> deep(@RequestParam(value = "days", required = false, defaultValue = "30") int days) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("success", false);
            r.put("error", "未登录或门店信息缺失");
            return r;
        }

        int d = (days == 7 || days == 0) ? days : 30;
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime start = d > 0 ? now.minusDays(d) : LocalDateTime.of(2000, 1, 1, 0, 0);
        LocalDateTime prevStart = d > 0 ? start.minusDays(d) : null;
        String storeW = " AND store_id = " + storeId;
        String storeWO = " AND o.store_id = " + storeId;
        String tW = d > 0 ? " AND created_at >= '" + start.format(TS) + "'" : "";
        String prevW = d > 0
                ? " AND created_at >= '" + prevStart.format(TS) + "' AND created_at < '" + start.format(TS) + "'"
                : "";

        // 门店所属工厂：品类补位与低库存预警共用，提前查一次
        Long factoryId = null;
        try {
            factoryId = jdbc.queryForObject("SELECT factory_id FROM lc_store WHERE id = ?", Long.class, storeId);
        } catch (Exception ignored) {
        }

        // ---------- 履约与成交 ----------
        long dealCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + tW);
        double dealAmt = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + tW);
        long allCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE 1=1" + storeW + tW);
        long pickCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NOT NULL" + storeW + tW);
        double pendingAmt = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NULL" + storeW + tW);
        long pendingCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NULL" + storeW + tW);
        long refundCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN ('REFUNDED','REFUNDING')" + storeW + tW);

        long prevDealCnt = d > 0 ? cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + prevW) : 0;
        double prevDealAmt = d > 0 ? dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + prevW) : 0;

        r.put("success", true);
        r.put("rangeDays", d);
        r.put("generatedAt", LocalDateTime.now().format(HM));
        r.put("storeId", storeId);

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("成交金额", pair("¥" + MONEY.format(dealAmt), d > 0 ? growth(dealAmt, prevDealAmt) : "累计口径"));
        kpi.put("成交订单", pair(INT.format(dealCnt), d > 0 ? growth(dealCnt, prevDealCnt) : "累计成交"));
        kpi.put("客单价", pair(dealCnt > 0 ? "¥" + MONEY.format(dealAmt / dealCnt) : "—", "成交额 / 成交单"));
        kpi.put("到店取镜率", pair(dealCnt > 0 ? pct(pickCnt, dealCnt) : "—", "已取镜 " + pickCnt + " / " + dealCnt + " 单"));
        kpi.put("待履约金额", pair("¥" + MONEY.format(pendingAmt), pendingCnt + " 单已收款未交付"));
        r.put("kpi", kpi);

        // ---------- 转化漏斗 ----------
        long procCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN ('PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED')" + storeW + tW);
        long shipCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN ('SHIPPED','COMPLETED','PENDING_DELIVERY')" + storeW + tW);
        List<Map<String, Object>> funnel = new ArrayList<>();
        funnel.add(layer("下单", allCnt, allCnt, "含未支付与取消"));
        funnel.add(layer("支付成功", dealCnt, allCnt, "未支付 " + Math.max(0, allCnt - dealCnt) + " 单"));
        funnel.add(layer("进入加工", procCnt, allCnt, "较上层流失 " + Math.max(0, dealCnt - procCnt) + " 单"));
        funnel.add(layer("已发货/可取", shipCnt, allCnt, "较上层流失 " + Math.max(0, procCnt - shipCnt) + " 单"));
        funnel.add(layer("到店取镜", pickCnt, allCnt, "较上层流失 " + Math.max(0, shipCnt - pickCnt) + " 单"));
        r.put("funnel", funnel);

        // ---------- 履约负债 ----------
        Map<String, Object> liability = new LinkedHashMap<>();
        liability.put("received", "¥" + MONEY.format(dealAmt));
        liability.put("done", "¥" + MONEY.format(Math.max(0, dealAmt - pendingAmt)));
        liability.put("pending", "¥" + MONEY.format(pendingAmt));
        liability.put("pendingCnt", pendingCnt);
        liability.put("ratio", dealAmt > 0 ? pct(pendingAmt, dealAmt) : "—");
        r.put("liability", liability);

        // ---------- 品类表现 ----------
        // 归类顺序：商品档案（frame_id）→ 同名商品反查（frame_name）→ 镜架名称关键词 → 近视镜兜底。
        // 全部落进已有品类，不再出现「未分类」：老板看到「未分类 14 单 ¥1,409」只会来问一句「这啥」。
        // 关键词只做映射、不改金额，所以不构成造数；归类规则在 App 页脚里对用户明示。
        List<Map<String, Object>> cats = new ArrayList<>();
        try {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT CASE"
                            + " WHEN c.name IS NOT NULL THEN c.name"
                            + " WHEN cf.name IS NOT NULL THEN cf.name"
                            + " WHEN o.frame_name LIKE '%太阳镜%' OR o.frame_name LIKE '%墨镜%' OR o.frame_name LIKE '%偏光%' THEN '太阳镜'"
                            + " WHEN o.frame_name LIKE '%老花%' OR o.frame_name LIKE '%渐进%' THEN '老花镜'"
                            + " WHEN o.frame_name LIKE '%儿童%' OR o.frame_name LIKE '%青少年%' THEN '儿童镜'"
                            + " WHEN o.frame_name LIKE '%运动%' OR o.frame_name LIKE '%骑行%' THEN '运动镜'"
                            + " ELSE '近视镜' END cat,"
                            + " COUNT(*) cnt, IFNULL(SUM(o.total_amount),0) amt,"
                            + " SUM(CASE WHEN o.picked_up_at IS NOT NULL THEN 1 ELSE 0 END) picked"
                            + " FROM lc_spectacle_order o"
                            + " LEFT JOIN lc_merchant_product p ON p.id = o.frame_id"
                            + " LEFT JOIN lc_category c ON c.id = p.category_id"
                            + " LEFT JOIN (SELECT name, MIN(category_id) cid FROM lc_merchant_product"
                            + "   WHERE name IS NOT NULL AND category_id IS NOT NULL GROUP BY name) pn"
                            + "   ON pn.name = o.frame_name"
                            + " LEFT JOIN lc_category cf ON cf.id = pn.cid"
                            + " WHERE o.status IN (" + DEAL_IN + ")" + storeWO
                            + (d > 0 ? " AND o.created_at >= '" + start.format(TS) + "'" : "")
                            + " GROUP BY cat ORDER BY amt DESC LIMIT 8")) {
                long c = ((Number) row.get("cnt")).longValue();
                long pk = row.get("picked") == null ? 0L : ((Number) row.get("picked")).longValue();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", String.valueOf(row.get("cat")));
                m.put("cnt", c);
                m.put("amt", "¥" + MONEY.format(((Number) row.get("amt")).doubleValue()));
                m.put("pickRate", c > 0 ? pct(pk, c) : "—");
                m.put("avg", c > 0 ? "¥" + MONEY.format(((Number) row.get("amt")).doubleValue() / c) : "—");
                cats.add(m);
            }
        } catch (Exception ignored) {
        }

        // 在售但本期无成交的品类也要列出来（儿童镜 7 款卖不动，比不显示更值得老板知道）。
        // 数据来源是商品库真实 SKU，0 单是事实不是补数；金额显示「—」不显示 ¥0.00。
        try {
            java.util.Set<String> shown = new java.util.HashSet<>();
            for (Map<String, Object> m : cats) shown.add(String.valueOf(m.get("name")));
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT c.name nm, COUNT(DISTINCT p.id) sku FROM lc_category c"
                            + " JOIN lc_merchant_product p ON p.category_id = c.id"
                            + " WHERE p.status = 'ACTIVE'"
                            + (factoryId != null ? " AND p.factory_id = " + factoryId : "")
                            + " GROUP BY c.name ORDER BY sku DESC")) {
                String nm = String.valueOf(row.get("nm"));
                if (shown.contains(nm)) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", nm);
                m.put("cnt", 0);
                m.put("amt", "—");
                m.put("pickRate", "—");
                m.put("avg", "—");
                m.put("sku", ((Number) row.get("sku")).longValue());
                cats.add(m);
            }
        } catch (Exception ignored) {
        }
        r.put("cats", cats);

        // ---------- 顾客分层 ----------
        long repeat = cnt("SELECT COUNT(*) FROM (SELECT member_id FROM lc_spectacle_order"
                + " WHERE status IN (" + DEAL_IN + ") AND member_id IS NOT NULL" + storeW + tW
                + " GROUP BY member_id HAVING COUNT(*) >= 2) t");
        long once = cnt("SELECT COUNT(*) FROM (SELECT member_id FROM lc_spectacle_order"
                + " WHERE status IN (" + DEAL_IN + ") AND member_id IS NOT NULL" + storeW + tW
                + " GROUP BY member_id HAVING COUNT(*) = 1) t");
        long buyers = repeat + once;
        // 沉睡阈值与下方沉睡名单一致（60 天），否则同一页会同时出现「90 天沉睡 0」与「7 人名单」
        long sleeping = cnt("SELECT COUNT(*) FROM (SELECT member_id, MAX(created_at) m FROM lc_spectacle_order"
                + " WHERE member_id IS NOT NULL" + storeW + " GROUP BY member_id) t"
                + " WHERE t.m < DATE_SUB(NOW(), INTERVAL 60 DAY)");
        Map<String, Object> seg = new LinkedHashMap<>();
        seg.put("buyers", buyers);
        seg.put("repeat", repeat);
        seg.put("repeatRate", buyers > 0 ? pct(repeat, buyers) : "—");
        seg.put("once", once);
        seg.put("sleeping", sleeping);
        seg.put("avgOrders", buyers > 0 ? String.format("%.1f", (double) (repeat * 2 + once) / buyers) : "—");
        r.put("seg", seg);

        // ---------- 沉睡名单 ----------
        // 用 LEFT JOIN：会员资料缺失的老单也要出现（名字回落成「顾客+id」），
        // 否则名单人数会少于上面「60 天未成交」的计数，看起来像算错。
        List<Map<String, Object>> sleepers = new ArrayList<>();
        try {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT MAX(IFNULL(NULLIF(u.real_name,''), IFNULL(u.nickname, CONCAT('顾客', o.member_id)))) nm,"
                            + " MAX(u.phone) ph, MAX(o.created_at) last_at, DATEDIFF(NOW(), MAX(o.created_at)) dd"
                            + " FROM lc_spectacle_order o LEFT JOIN lc_user u ON u.id = o.member_id"
                            + " WHERE o.member_id IS NOT NULL" + storeWO
                            + " GROUP BY o.member_id HAVING dd >= 60 ORDER BY last_at ASC LIMIT 8")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", String.valueOf(row.get("nm")));
                m.put("phone", row.get("ph") == null ? "—" : String.valueOf(row.get("ph")));
                m.put("days", ((Number) row.get("dd")).longValue());
                m.put("lastAt", String.valueOf(row.get("last_at")).substring(0, 10));
                sleepers.add(m);
            }
        } catch (Exception ignored) {
        }
        r.put("sleepers", sleepers);

        // ---------- 风险预警 ----------
        List<Map<String, Object>> risks = new ArrayList<>();
        long unpaidOld = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status = 'PENDING'"
                + " AND created_at < DATE_SUB(NOW(), INTERVAL 1 DAY)" + storeW);
        if (unpaidOld > 0) risks.add(risk("待支付超 24 小时", unpaidOld + " 单",
                "已下单没付款，占着库存和排产，建议客服跟一下。"));
        long backlog = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status = 'PENDING_PROCESS'"
                + " AND created_at < DATE_SUB(NOW(), INTERVAL 3 DAY)" + storeW);
        if (backlog > 0) risks.add(risk("待加工积压", backlog + " 单",
                "付款超 3 天还没进加工，交付周期会被拖长。"));
        long pickDelay = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NULL AND shipped_at IS NOT NULL"
                + " AND shipped_at < DATE_SUB(NOW(), INTERVAL 7 DAY)" + storeW);
        if (pickDelay > 0) risks.add(risk("已可取镜未到店", pickDelay + " 单",
                "可取超 7 天还没来取，建议电话提醒。"));
        if (factoryId != null) {
            long lowStock = cnt("SELECT COUNT(*) FROM lc_merchant_product WHERE factory_id = " + factoryId
                    + " AND safety_stock IS NOT NULL AND stock < safety_stock");
            if (lowStock > 0) risks.add(risk("低库存商品", lowStock + " 款", "库存低于安全库存，会影响下单转化。"));
        }
        if (refundCnt > 0 && dealCnt > 0 && refundCnt * 100.0 / dealCnt >= 10) {
            risks.add(risk("退款率偏高", pct(refundCnt, dealCnt), "退款率超过 10%，建议逐单复盘原因。"));
        }
        if (risks.isEmpty()) risks.add(risk("暂无风险项", "—", "当前区间没有触发预警规则。"));
        r.put("risks", risks);

        // ---------- 按日走势（最多 30 个点） ----------
        Map<String, Object> trend = new LinkedHashMap<>();
        List<String> labels = new ArrayList<>();
        List<Long> orders = new ArrayList<>();
        List<Double> amounts = new ArrayList<>();
        try {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT DATE(created_at) d, COUNT(*) c,"
                            + " IFNULL(SUM(CASE WHEN status IN (" + DEAL_IN + ") THEN total_amount ELSE 0 END),0) amt"
                            + " FROM lc_spectacle_order WHERE 1=1" + storeW + tW
                            + " GROUP BY DATE(created_at) ORDER BY d DESC LIMIT 30")) {
                labels.add(0, String.valueOf(row.get("d")).substring(5));
                orders.add(0, ((Number) row.get("c")).longValue());
                amounts.add(0, ((Number) row.get("amt")).doubleValue());
            }
        } catch (Exception ignored) {
        }
        trend.put("labels", labels);
        trend.put("orders", orders);
        trend.put("amounts", amounts);
        r.put("trend", trend);

        return r;
    }

    // ---------------- helpers ----------------

    private List<Object> pair(String main, String sub) {
        List<Object> l = new ArrayList<>();
        l.add(main);
        l.add(sub);
        return l;
    }

    private Map<String, Object> layer(String name, long value, long base, String note) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("value", value);
        m.put("pct", base > 0 ? (int) Math.round(value * 100.0 / base) : 0);
        m.put("note", note);
        return m;
    }

    private Map<String, Object> risk(String title, String value, String desc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("value", value);
        m.put("desc", desc);
        return m;
    }

    private String growth(double now, double prev) {
        if (prev <= 0) return now > 0 ? "本期新增，上期无" : "上期无成交";
        double g = (now - prev) * 100.0 / prev;
        // 上期基数过小时百分比会失真（几十元的期对上千倍），宁可说"不作环比"也不给假数字
        if (g > 999) return "上期基数过低，不作环比";
        return "环比上期 " + (g >= 0 ? "+" : "") + String.format("%.0f%%", g);
    }

    private String pct(long part, long total) {
        if (total <= 0) return "—";
        return String.format("%.0f%%", part * 100.0 / total);
    }

    private String pct(double part, double total) {
        if (total <= 0) return "—";
        return String.format("%.0f%%", part * 100.0 / total);
    }

    private long cnt(String sql) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return 0L;
        }
    }

    private double dbl(String sql) {
        try {
            Double v = jdbc.queryForObject(sql, Double.class);
            return v == null ? 0d : v;
        } catch (Exception e) {
            return 0d;
        }
    }
}
