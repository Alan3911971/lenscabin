package com.lenscabin.merchant.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 经营分析 —— 共享取数层（2026-12-20 新增）
 *
 * <p><b>为什么要抽出来</b>：经营分析原本只有独立页 {@code /merchant/analytics} 一处实现
 * （{@code MerchantAnalyticsController} 里内联的一整套 SQL）。现在要把这个能力并入
 * 「全渠道运营控制大屏」的「交易履约」tab，如果两边各写一份，口径必然漂移 ——
 * 同一个「成交额」「取镜率」在大屏和独立页数出两个值，正是这个模块最忌讳的事。
 * 所以把取数统一收进本 Service，两边都调它。
 *
 * <p><b>口径</b>（与原 Controller 完全一致，未做任何改动）：
 * <ul>
 *   <li>成交 = PAID / PENDING_PROCESS / PROCESSING / SHIPPED / COMPLETED，
 *       不含 PENDING（未支付）、CANCELLED、REFUNDED、REFUNDING；</li>
 *   <li>已履约 = picked_up_at 非空（到店取镜）；待履约 = 成交但未取镜；</li>
 *   <li>时间范围按 created_at（下单时间）归属，环比取等长的上一段；</li>
 *   <li>没有数据来源的指标显示「暂无」，绝不编数字。</li>
 * </ul>
 */
@Service
public class MerchantAnalyticsService {

    private static final String DEAL_IN = "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED'";
    private static final DecimalFormat MONEY = new DecimalFormat("#,##0.00");
    private static final DecimalFormat INT = new DecimalFormat("#,##0");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;

    public MerchantAnalyticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 支持的时间维度（与独立页一致：7 / 30 / all）。 */
    public enum Range {
        D7("7", "近 7 天"),
        D30("30", "近 30 天"),
        ALL("all", "全部");

        private final String key;
        private final String label;

        Range(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public String key() { return key; }
        public String label() { return label; }
        public int days() { return this == D7 ? 7 : (this == ALL ? 0 : 30); }

        public static Range of(String key) {
            if ("7".equals(key)) return D7;
            if ("all".equals(key)) return ALL;
            return D30;
        }
    }

    /**
     * 计算经营分析全量数据。
     *
     * @param factoryId 商家 ID
     * @param storeId   指定门店；null 且 role 为厂商管理员时看全商家
     * @param allStores 是否看全商家
     * @param range     时间维度
     */
    public Map<String, Object> analyse(Long factoryId, Long storeId, boolean allStores, Range range) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (factoryId == null) return out;

        int days = range.days();
        String rangeStr = range.label();

        // ---- 门店范围 ----
        List<Long> storeIds = safeList(jdbc.queryForList(
                "SELECT id FROM lc_store WHERE factory_id = ?", Long.class, factoryId));
        String storeW;
        String storeWO;
        if (allStores) {
            StringBuilder sb = new StringBuilder();
            for (Long id : storeIds) {
                if (sb.length() > 0) sb.append(',');
                sb.append(id);
            }
            String ids = sb.length() == 0 ? "-1" : sb.toString();
            storeW = " AND store_id IN (" + ids + ")";
            storeWO = " AND o.store_id IN (" + ids + ")";
        } else {
            Long sid = storeId != null ? storeId : (storeIds.isEmpty() ? -1L : storeIds.get(0));
            storeW = " AND store_id = " + sid;
            storeWO = " AND o.store_id = " + sid;
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime start = days > 0 ? now.minusDays(days) : LocalDateTime.of(2000, 1, 1, 0, 0);
        LocalDateTime prevStart = days > 0 ? start.minusDays(days) : null;
        String tW = days > 0 ? " AND created_at >= '" + start.format(TS) + "'" : "";
        String prevW = days > 0
                ? " AND created_at >= '" + prevStart.format(TS) + "' AND created_at < '" + start.format(TS) + "'"
                : "";

        // ================= 一、KPI =================
        long dealCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + tW);
        double dealAmt = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + tW);
        long allCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE 1=1" + storeW + tW);
        long pickCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NOT NULL" + storeW + tW);
        double pendingAmt = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NULL" + storeW + tW);
        long refundCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN ('REFUNDED','REFUNDING')" + storeW + tW);
        double refundAmt = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN ('REFUNDED','REFUNDING')" + storeW + tW);

        long prevDealCnt = days > 0 ? cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + prevW) : 0;
        double prevDealAmt = days > 0 ? dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + prevW) : 0;

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("dealAmt", "¥" + MONEY.format(dealAmt));
        kpi.put("dealAmtSub", days > 0 ? growth(dealAmt, prevDealAmt) + " 环比上期" : "累计口径");
        kpi.put("dealCnt", INT.format(dealCnt));
        kpi.put("dealCntSub", days > 0 ? growth(dealCnt, prevDealCnt) + " 环比上期" : "累计成交订单");
        kpi.put("allCnt", INT.format(allCnt));
        kpi.put("allCntSub", "含未支付与取消");
        kpi.put("avg", dealCnt > 0 ? "¥" + MONEY.format(dealAmt / dealCnt) : "暂无");
        kpi.put("avgSub", "成交额 / 成交单");
        kpi.put("pickRate", dealCnt > 0 ? pct(pickCnt, dealCnt) : "暂无");
        kpi.put("pickRateSub", "已取镜 " + INT.format(pickCnt) + " / " + INT.format(dealCnt) + " 单");
        kpi.put("pendingAmt", "¥" + MONEY.format(pendingAmt));
        kpi.put("pendingAmtSub", "已收款未交付");
        kpi.put("refundRate", dealCnt > 0 ? pct(refundCnt, dealCnt) : "暂无");
        kpi.put("refundRateSub", "退款 " + refundCnt + " 单 / ¥" + MONEY.format(refundAmt));
        out.put("kpi", kpi);
        out.put("range", range.key());
        out.put("rangeLabel", rangeStr);

        // ================= 二、经营趋势 =================
        String bucket = days == 0 ? "DATE_FORMAT(created_at,'%Y-%m')" : "DATE(created_at)";
        List<Map<String, Object>> trend = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT " + bucket + " b, COUNT(*) c,"
                        + " IFNULL(SUM(CASE WHEN status IN (" + DEAL_IN + ") THEN total_amount ELSE 0 END),0) amt"
                        + " FROM lc_spectacle_order WHERE 1=1" + storeW + tW + " GROUP BY b ORDER BY b")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", String.valueOf(r.get("b")));
            m.put("cnt", ((Number) r.get("c")).longValue());
            m.put("amt", ((Number) r.get("amt")).doubleValue());
            trend.add(m);
        }
        out.put("trend", trend);
        long peak = 0;
        for (Map<String, Object> m : trend) peak = Math.max(peak, ((Number) m.get("cnt")).longValue());
        out.put("peak", peak);

        // ================= 三、转化漏斗 =================
        long paidCnt = dealCnt;
        long procCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN ('PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED')" + storeW + tW);
        long shippedCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN ('SHIPPED','COMPLETED','PENDING_DELIVERY')" + storeW + tW);
        List<Map<String, Object>> funnel = new ArrayList<>();
        funnel.add(funnelItem("下单", allCnt, allCnt, null));
        funnel.add(funnelItem("支付成功", paidCnt, allCnt, "未支付 " + (allCnt - paidCnt) + " 单"));
        funnel.add(funnelItem("进入加工", procCnt, allCnt, "较上层流失 " + Math.max(0, paidCnt - procCnt) + " 单"));
        funnel.add(funnelItem("已发货/可取", shippedCnt, allCnt, "较上层流失 " + Math.max(0, procCnt - shippedCnt) + " 单"));
        funnel.add(funnelItem("到店取镜", pickCnt, allCnt, "较上层流失 " + Math.max(0, shippedCnt - pickCnt) + " 单"));
        out.put("funnel", funnel);

        // ================= 四、履约负债 =================
        Map<String, Object> liability = new LinkedHashMap<>();
        liability.put("received", "¥" + MONEY.format(dealAmt));
        liability.put("done", "¥" + MONEY.format(dealAmt - pendingAmt));
        liability.put("pending", "¥" + MONEY.format(pendingAmt));
        liability.put("pendingCnt", INT.format(
                cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ") AND picked_up_at IS NULL" + storeW + tW)));
        liability.put("ratio", dealAmt > 0 ? pct(pendingAmt, dealAmt) : "暂无");
        out.put("liability", liability);

        // ================= 五、品类表现 =================
        List<Map<String, Object>> cats = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT IFNULL(c.name,'未分类') cat, COUNT(*) cnt,"
                        + " IFNULL(SUM(o.total_amount),0) amt,"
                        + " SUM(CASE WHEN o.picked_up_at IS NOT NULL THEN 1 ELSE 0 END) picked"
                        + " FROM lc_spectacle_order o"
                        + " LEFT JOIN lc_merchant_product p ON p.id = o.frame_id"
                        + " LEFT JOIN lc_category c ON c.id = p.category_id"
                        + " WHERE o.status IN (" + DEAL_IN + ")" + storeWO + (days > 0 ? " AND o.created_at >= '" + start.format(TS) + "'" : "")
                        + " GROUP BY cat ORDER BY amt DESC")) {
            long c = ((Number) r.get("cnt")).longValue();
            long pk = r.get("picked") == null ? 0 : ((Number) r.get("picked")).longValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", String.valueOf(r.get("cat")));
            m.put("cnt", c);
            m.put("amt", "¥" + MONEY.format(((Number) r.get("amt")).doubleValue()));
            m.put("pickRate", c > 0 ? pct(pk, c) : "—");
            m.put("avg", c > 0 ? "¥" + MONEY.format(((Number) r.get("amt")).doubleValue() / c) : "—");
            cats.add(m);
        }
        out.put("cats", cats);

        // ================= 六、顾客分层 =================
        long repeatUsers = cnt("SELECT COUNT(*) FROM (SELECT member_id FROM lc_spectacle_order"
                + " WHERE status IN (" + DEAL_IN + ") AND member_id IS NOT NULL" + storeW + tW
                + " GROUP BY member_id HAVING COUNT(*) >= 2) t");
        long oneTimeUsers = cnt("SELECT COUNT(*) FROM (SELECT member_id FROM lc_spectacle_order"
                + " WHERE status IN (" + DEAL_IN + ") AND member_id IS NOT NULL" + storeW + tW
                + " GROUP BY member_id HAVING COUNT(*) = 1) t");
        long buyerUsers = repeatUsers + oneTimeUsers;
        long sleepingUsers = cnt("SELECT COUNT(*) FROM (SELECT member_id, MAX(created_at) m FROM lc_spectacle_order"
                + " WHERE member_id IS NOT NULL" + storeW + " GROUP BY member_id) t"
                + " WHERE t.m < DATE_SUB(NOW(), INTERVAL 90 DAY)");
        Map<String, Object> seg = new LinkedHashMap<>();
        seg.put("buyerUsers", INT.format(buyerUsers));
        seg.put("repeatUsers", INT.format(repeatUsers));
        seg.put("repeatRate", buyerUsers > 0 ? pct(repeatUsers, buyerUsers) : "暂无");
        seg.put("oneTimeUsers", INT.format(oneTimeUsers));
        seg.put("sleepingUsers", INT.format(sleepingUsers));
        double avgOrders = buyerUsers > 0 ? (double) (repeatUsers * 2 + oneTimeUsers) / buyerUsers : 0;
        seg.put("avgOrders", buyerUsers > 0 ? String.format("%.1f", avgOrders) : "暂无");
        out.put("seg", seg);

        // 沉睡名单（最后下单 ≥ 60 天）
        List<Map<String, Object>> sleepers = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT IFNULL(NULLIF(u.real_name,''), IFNULL(u.nickname, CONCAT('顾客', u.id))) nm,"
                        + " u.phone ph, MAX(o.created_at) last_at, DATEDIFF(NOW(), MAX(o.created_at)) dd"
                        + " FROM lc_spectacle_order o JOIN lc_user u ON u.id = o.member_id"
                        + " WHERE o.member_id IS NOT NULL" + storeWO
                        + " GROUP BY o.member_id, nm, u.phone HAVING dd >= 60 ORDER BY last_at ASC LIMIT 8")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", String.valueOf(r.get("nm")));
            m.put("phone", r.get("ph") == null ? "—" : String.valueOf(r.get("ph")));
            m.put("days", ((Number) r.get("dd")).longValue());
            String la = String.valueOf(r.get("last_at"));
            m.put("lastAt", la.length() >= 10 ? la.substring(0, 10) : la);
            sleepers.add(m);
        }
        out.put("sleepers", sleepers);

        // ================= 七、知遇会员 =================
        Map<String, Object> fission = new LinkedHashMap<>();
        long mCnt = cnt("SELECT COUNT(*) FROM lc_fission_member WHERE 1=1" + storeW);
        double earned = dbl("SELECT IFNULL(SUM(total_earned),0) FROM lc_fission_member WHERE 1=1" + storeW);
        double bal = dbl("SELECT IFNULL(SUM(balance),0) FROM lc_fission_member WHERE 1=1" + storeW);
        long teams = cnt("SELECT COUNT(*) FROM lc_fission_team WHERE status = 'COMPLETED'" + storeW);
        long invites = (long) dbl("SELECT IFNULL(SUM(direct_count),0) FROM lc_fission_member WHERE 1=1" + storeW);
        fission.put("members", INT.format(mCnt));
        fission.put("earned", "¥" + MONEY.format(earned));
        fission.put("balance", "¥" + MONEY.format(bal));
        fission.put("teams", INT.format(teams));
        fission.put("invites", INT.format(invites));
        fission.put("avgInvite", mCnt > 0 ? String.format("%.1f", (double) invites / mCnt) : "暂无");
        out.put("fission", fission);

        // ================= 八、到店效率 =================
        Map<String, Object> efficiency = new LinkedHashMap<>();
        Double avgHours = qdbl("SELECT AVG(TIMESTAMPDIFF(HOUR, IFNULL(pay_time, created_at), picked_up_at))"
                + " FROM lc_spectacle_order WHERE picked_up_at IS NOT NULL" + storeW + tW);
        efficiency.put("avgPickDays", avgHours == null ? "暂无" : String.format("%.1f", avgHours / 24.0));
        Double perVisit = qdbl("SELECT COUNT(*) * 1.0 / NULLIF(COUNT(DISTINCT DATE(picked_up_at)),0)"
                + " FROM lc_spectacle_order WHERE picked_up_at IS NOT NULL" + storeW + tW);
        efficiency.put("perVisit", perVisit == null ? "暂无" : String.format("%.1f", perVisit));
        efficiency.put("pickTotal", INT.format(pickCnt));
        efficiency.put("peakHour", "—");
        out.put("efficiency", efficiency);

        // 导购/员工产出
        List<Map<String, Object>> staff = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT IFNULL(NULLIF(staff_name,''),'未记名') nm, COUNT(*) cnt, IFNULL(SUM(total_amount),0) amt"
                        + " FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")" + storeW + tW
                        + " GROUP BY nm ORDER BY amt DESC LIMIT 8")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", String.valueOf(r.get("nm")));
            m.put("cnt", ((Number) r.get("cnt")).longValue());
            m.put("amt", "¥" + MONEY.format(((Number) r.get("amt")).doubleValue()));
            staff.add(m);
        }
        out.put("staff", staff);

        // ================= 九、风险预警 =================
        List<Map<String, Object>> risks = new ArrayList<>();
        long unpaidOld = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status = 'PENDING'"
                + " AND created_at < DATE_SUB(NOW(), INTERVAL 1 DAY)" + storeW);
        if (unpaidOld > 0) risks.add(risk("待支付超 24 小时", unpaidOld + " 单",
                "已下单未付款，建议客服跟进，避免占住库存与排产。"));
        long backlog = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status = 'PENDING_PROCESS'"
                + " AND created_at < DATE_SUB(NOW(), INTERVAL 3 DAY)" + storeW);
        if (backlog > 0) risks.add(risk("待加工积压", backlog + " 单",
                "付款超过 3 天仍未进入加工，交付周期会拖长，建议排产优先处理。"));
        long pickDelay = cnt("SELECT COUNT(*) FROM lc_spectacle_order WHERE status IN (" + DEAL_IN + ")"
                + " AND picked_up_at IS NULL AND shipped_at IS NOT NULL AND shipped_at < DATE_SUB(NOW(), INTERVAL 7 DAY)" + storeW);
        if (pickDelay > 0) risks.add(risk("已可取镜未到店", pickDelay + " 单",
                "发货/可取超过 7 天顾客还没来取，建议电话提醒，长期不取会占压成品架位。"));
        long lowStock = cnt("SELECT COUNT(*) FROM lc_merchant_product WHERE factory_id = " + factoryId
                + " AND safety_stock IS NOT NULL AND stock < safety_stock");
        if (lowStock > 0) risks.add(risk("低库存商品", lowStock + " 款",
                "库存低于安全库存，可能影响下单转化，建议补货或下架。"));
        if (refundCnt > 0 && dealCnt > 0 && refundCnt * 100.0 / dealCnt >= 10) {
            risks.add(risk("退款率偏高", pct(refundCnt, dealCnt),
                    "退款原因建议逐单复盘，集中在加工时长或度数不符时优先修流程。"));
        }
        if (risks.isEmpty()) risks.add(risk("暂无风险项", "—", "当前区间没有触发预警规则，保持现状即可。"));
        out.put("risks", risks);

        out.put("stamp", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        return out;
    }

    // ---------------- helpers -------------

    private Map<String, Object> funnelItem(String name, long value, long base, String note) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("value", value);
        m.put("pct", base > 0 ? String.format("%.0f%%", value * 100.0 / base) : "—");
        m.put("note", note == null ? "" : note);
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
        if (prev <= 0) return now > 0 ? "新增" : "—";
        double g = (now - prev) * 100.0 / prev;
        return (g >= 0 ? "+" : "") + String.format("%.0f%%", g);
    }

    private String pct(long part, long total) {
        if (total <= 0) return "暂无";
        return String.format("%.0f%%", part * 100.0 / total);
    }

    private String pct(double part, double total) {
        if (total <= 0) return "暂无";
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
        Double v = qdbl(sql);
        return v == null ? 0d : v;
    }

    private Double qdbl(String sql) {
        try {
            return jdbc.queryForObject(sql, Double.class);
        } catch (Exception e) {
            return null;
        }
    }

    private <T> List<T> safeList(List<T> in) {
        return in == null ? new ArrayList<>() : in;
    }
}
