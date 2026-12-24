package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 门店业绩排行 —— 共享取数层（2026-12-20 新增）
 *
 * <p><b>为什么要抽出来</b>：门店业绩排行原本只有独立页 {@code /merchant/store-ranking}
 * 一处实现（{@code MerchantStoreRankingController} 里内联的 SQL）。2026-12-20 把这个能力
 * 并入「全渠道运营控制大屏 / 商家数据大屏」的门店组织面板，如果两边各写一份 SQL，
 * 口径迟早会漂——同一个「成交额」在两处数不一样，正是这个模块最初被单独抽页要解决的问题。
 * 所以把取数与排序统一收进本 Service，大屏是唯一调用方。
 * <p><b>2026-12-21</b>：独立页与侧边栏入口彻底删除，本 Service 只服务大屏「门店组织」tab
 * 的排行面板（旧链接 302 到大屏并定位到该面板）。
 *
 * <p><b>成交口径</b>（与 {@link MerchantAnalyticsService} 保持一致）：
 * <ul>
 *   <li>成交 = PAID / PENDING_PROCESS / PROCESSING / SHIPPED / COMPLETED，
 *       不含 PENDING、CANCELLED、REFUNDED、REFUNDING；</li>
 *   <li>退款单 = REFUNDED / REFUNDING（退款额单列，不冲减成交额）；</li>
 *   <li>时间按 created_at（下单时间）归属所选时段。</li>
 * </ul>
 *
 * <p><b>可见范围</b>：只看调用方传入的门店集合，不自行决定权限。
 * 权限判定（谁能看全商家 / 谁只能看自己店）由各自的 Controller 负责，
 * 这里只负责「给这些门店算出排行」。
 */
@Service
public class MerchantStoreRankingService {

    private static final String DEAL_IN = "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED'";
    private static final DecimalFormat MONEY = new DecimalFormat("#,##0.00");
    private static final DecimalFormat INT = new DecimalFormat("#,##0");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final StoreRepository storeRepo;

    public MerchantStoreRankingService(JdbcTemplate jdbc, StoreRepository storeRepo) {
        this.jdbc = jdbc;
        this.storeRepo = storeRepo;
    }

    /** 支持的时间维度。 */
    public enum Range {
        TODAY("today", "今日"),
        D7("7", "近 7 天"),
        D30("30", "近 30 天"),
        MONTH("month", "本月"),
        ALL("all", "全部时间");

        private final String key;
        private final String label;

        Range(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public String key() { return key; }
        public String label() { return label; }

        /** 未知 key 一律落到 D30（与独立页 default 一致）。 */
        public static Range of(String key) {
            for (Range r : values()) {
                if (r.key.equals(key)) return r;
            }
            return D30;
        }
    }

    /** 一家门店的排行行。 */
    public static class Row {
        public Long storeId;
        public String code = "—";
        public String name = "";
        public String typeLabel = "";
        public boolean master;
        public long dealCnt;
        public double dealAmt;
        public String amtText = "¥0.00";
        public String avgText = "—";
        public long refundCnt;
        public String refundText = "¥0.00";
        public long cancelCnt;
        public double share;      // 占商家成交额百分比
        public int rank;
    }

    /** 全量聚合结果。 */
    public static class Result {
        public Range range = Range.D30;
        public String rangeLabel = "";
        public List<Row> rows = new ArrayList<>();
        public double totalAmt;
        public long totalDeal;
        public long totalRefund;
        public double totalRefundAmt;
        public long totalCancel;
        public int storeCount;
        public int activeStores;

        public String totalAmtText() { return "¥" + MONEY.format(totalAmt); }
        public String totalDealText() { return INT.format(totalDeal); }
        public String avgText() { return totalDeal > 0 ? "¥" + MONEY.format(totalAmt / totalDeal) : "—"; }
        public String totalRefundText() { return INT.format(totalRefund); }
        public String totalRefundAmtText() { return "¥" + MONEY.format(totalRefundAmt); }
        public String totalCancelText() { return INT.format(totalCancel); }
    }

    /**
     * 按商家维度计算门店排行。
     *
     * @param factoryId 商家 ID
     * @param range     时间维度
     * @param single    true = 只算单个门店（单门店大屏），false = 算该商家全部门店
     * @param onlyStoreId single=true 时指定的门店 ID
     */
    public Result rank(Long factoryId, Range range, boolean single, Long onlyStoreId) {
        Result out = new Result();
        out.range = range;
        out.rangeLabel = range.label();
        if (factoryId == null) return out;

        List<Store> stores = storeRepo.findByFactoryId(factoryId);
        if (single && onlyStoreId != null) {
            List<Store> one = new ArrayList<>();
            for (Store s : stores) {
                if (onlyStoreId.equals(s.getId())) { one.add(s); break; }
            }
            stores = one;
        }
        out.storeCount = stores.size();
        if (stores.isEmpty()) return out;

        List<Long> ids = new ArrayList<>();
        for (Store s : stores) ids.add(s.getId());

        String timeW = timeWhere(range);
        Map<Long, Map<String, Object>> stats = new HashMap<>();
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT store_id sid, COUNT(*) all_cnt,"
                        + " SUM(CASE WHEN status IN (" + DEAL_IN + ") THEN 1 ELSE 0 END) deal_cnt,"
                        + " IFNULL(SUM(CASE WHEN status IN (" + DEAL_IN + ") THEN total_amount ELSE 0 END),0) deal_amt,"
                        + " SUM(CASE WHEN status IN ('REFUNDED','REFUNDING') THEN 1 ELSE 0 END) refund_cnt,"
                        + " IFNULL(SUM(CASE WHEN status IN ('REFUNDED','REFUNDING') THEN total_amount ELSE 0 END),0) refund_amt,"
                        + " SUM(CASE WHEN status = 'CANCELLED' THEN 1 ELSE 0 END) cancel_cnt"
                        + " FROM lc_spectacle_order WHERE store_id IN (" + sb + ")" + timeW
                        + " GROUP BY store_id")) {
            stats.put(((Number) r.get("sid")).longValue(), r);
        }

        for (Store s : stores) {
            Map<String, Object> r = stats.get(s.getId());
            Row it = new Row();
            it.storeId = s.getId();
            it.code = safeCode(s.getStoreCode());
            it.name = s.getStoreName();
            it.typeLabel = com.lenscabin.merchant.config.MerchantScope.storeTypeLabel(s);
            it.master = com.lenscabin.merchant.config.MerchantScope.isMasterStore(storeRepo, s);
            double refundAmt = 0;
            if (r != null) {
                it.dealCnt = num(r.get("deal_cnt")).longValue();
                it.dealAmt = num(r.get("deal_amt")).doubleValue();
                it.refundCnt = num(r.get("refund_cnt")).longValue();
                refundAmt = num(r.get("refund_amt")).doubleValue();
                it.refundText = "¥" + MONEY.format(refundAmt);
                it.cancelCnt = num(r.get("cancel_cnt")).longValue();
                long allCnt = num(r.get("all_cnt")).longValue();
                if (allCnt > 0) out.activeStores++;
            }
            it.amtText = "¥" + MONEY.format(it.dealAmt);
            it.avgText = it.dealCnt > 0 ? "¥" + MONEY.format(it.dealAmt / it.dealCnt) : "—";
            out.rows.add(it);

            out.totalAmt += it.dealAmt;
            out.totalDeal += it.dealCnt;
            out.totalRefund += it.refundCnt;
            out.totalRefundAmt += refundAmt;
            out.totalCancel += it.cancelCnt;
        }

        // 排行：成交额降序，同额比成交单，再比门店编号；无单门店排最后但仍列出
        out.rows.sort((a, b) -> {
            int c = Double.compare(b.dealAmt, a.dealAmt);
            if (c != 0) return c;
            c = Long.compare(b.dealCnt, a.dealCnt);
            if (c != 0) return c;
            return Long.compare(a.storeId, b.storeId);
        });
        int rank = 0;
        for (Row it : out.rows) {
            rank++;
            it.rank = rank;
            it.share = out.totalAmt > 0 ? Math.round(it.dealAmt * 1000.0 / out.totalAmt) / 10.0 : 0;
        }
        return out;
    }

    /** 各时间维度的时间过滤条件。 */
    private static String timeWhere(Range range) {
        switch (range) {
            case TODAY:
                return " AND created_at >= CURDATE()";
            case D7:
                return " AND created_at >= '" + LocalDateTime.now().minusDays(7).format(TS) + "'";
            case MONTH:
                return " AND created_at >= DATE_FORMAT(NOW(),'%Y-%m-01')";
            case ALL:
                return "";
            default:
                return " AND created_at >= '" + LocalDateTime.now().minusDays(30).format(TS) + "'";
        }
    }

    private static String safeCode(String code) {
        return code == null || code.trim().isEmpty() ? "—" : code.trim();
    }

    private static Number num(Object o) {
        return o == null ? 0 : (Number) o;
    }
}
