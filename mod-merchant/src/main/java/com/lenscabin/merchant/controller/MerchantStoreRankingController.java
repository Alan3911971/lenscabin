package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantScope;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 门店业绩排行（2026-12-02 新增）
 *
 * <p>为什么单独做一页：商家后台此前只有「大屏 TOP10 条状图」和「单店经营分析」，
 * 没有一张能把母店、二级分店放在一起按业绩排的表。865 母店要看 866 这类二级店
 * 贡献多少单、多少钱，只能靠肉眼看订单列表数，数不出来。
 *
 * <p>口径与 {@link MerchantAnalyticsController} 保持一致，避免同一个「成交额」两处数不一样：
 * <ul>
 *   <li>成交 = PAID / PENDING_PROCESS / PROCESSING / SHIPPED / COMPLETED，不含 PENDING、CANCELLED、REFUNDED、REFUNDING；</li>
 *   <li>退款单 = REFUNDED / REFUNDING（退款额单列，不冲减成交额）；</li>
 *   <li>时间按 created_at（下单时间）归属。</li>
 * </ul>
 *
 * <p>可见范围：厂商管理员与母店（同商家最早建的 SELF 店）看全商家；二级分店看这页没有意义，
 * 直接 302 回自己门店详情，别让它们看到别家店的数据。
 */
@Controller
@RequestMapping("/merchant/store-ranking")
public class MerchantStoreRankingController {

    private static final String DEAL_IN = "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED'";
    private static final DecimalFormat MONEY = new DecimalFormat("#,##0.00");
    private static final DecimalFormat INT = new DecimalFormat("#,##0");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final StoreRepository storeRepo;

    public MerchantStoreRankingController(JdbcTemplate jdbc, StoreRepository storeRepo) {
        this.jdbc = jdbc;
        this.storeRepo = storeRepo;
    }

    @GetMapping("")
    public String index(@RequestParam(value = "range", required = false, defaultValue = "30") String range,
                        Model model, RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Long myStoreId = MerchantSessionUtils.currentStoreId();
        String role = MerchantSessionUtils.currentRole();

        if (factoryId == null) {
            ra.addFlashAttribute("error", "请先登录");
            return "redirect:/merchant/login";
        }

        // 谁能看：厂商管理员 / 母店。二级分店回到自己的门店页。
        boolean factoryAdmin = "FACTORY_ADMIN".equals(role);
        if (!factoryAdmin) {
            Store mine = myStoreId == null ? null : storeRepo.findById(myStoreId).orElse(null);
            if (!MerchantScope.isMasterStore(storeRepo, mine)) {
                return myStoreId == null ? "redirect:/merchant/login" : "redirect:/merchant/stores/" + myStoreId;
            }
        }

        int days;
        String rangeStr;
        String timeW;
        switch (range) {
            case "today":
                days = 0;
                rangeStr = "今日";
                timeW = " AND created_at >= CURDATE()";
                break;
            case "7":
                days = 7;
                rangeStr = "近 7 天";
                timeW = " AND created_at >= '" + LocalDateTime.now().minusDays(7).format(TS) + "'";
                break;
            case "month":
                days = 0;
                rangeStr = "本月";
                timeW = " AND created_at >= DATE_FORMAT(NOW(),'%Y-%m-01')";
                break;
            case "all":
                days = 0;
                rangeStr = "全部时间";
                timeW = "";
                break;
            default:
                days = 30;
                rangeStr = "近 30 天";
                timeW = " AND created_at >= '" + LocalDateTime.now().minusDays(30).format(TS) + "'";
                break;
        }

        List<Store> stores = storeRepo.findByFactoryId(factoryId);
        List<Long> ids = new ArrayList<>();
        for (Store s : stores) ids.add(s.getId());

        Map<Long, Map<String, Object>> stats = new HashMap<>();
        if (!ids.isEmpty()) {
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
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        double totalAmt = 0;
        long totalDeal = 0, totalRefund = 0, totalCancel = 0;
        double totalRefundAmt = 0;
        int activeStores = 0;

        for (Store s : stores) {
            Map<String, Object> r = stats.get(s.getId());
            long dealCnt = r == null ? 0 : num(r.get("deal_cnt")).longValue();
            double dealAmt = r == null ? 0 : num(r.get("deal_amt")).doubleValue();
            long refundCnt = r == null ? 0 : num(r.get("refund_cnt")).longValue();
            double refundAmt = r == null ? 0 : num(r.get("refund_amt")).doubleValue();
            long cancelCnt = r == null ? 0 : num(r.get("cancel_cnt")).longValue();
            long allCnt = r == null ? 0 : num(r.get("all_cnt")).longValue();

            Map<String, Object> it = new LinkedHashMap<>();
            it.put("storeId", s.getId());
            it.put("code", safeCode(s.getStoreCode()));
            it.put("name", s.getStoreName());
            it.put("typeLabel", com.lenscabin.merchant.config.MerchantScope.storeTypeLabel(s));
            it.put("isMaster", MerchantScope.isMasterStore(storeRepo, s));
            it.put("dealCnt", dealCnt);
            it.put("dealAmt", dealAmt);
            it.put("amtText", "¥" + MONEY.format(dealAmt));
            it.put("avgText", dealCnt > 0 ? "¥" + MONEY.format(dealAmt / dealCnt) : "—");
            it.put("refundCnt", refundCnt);
            it.put("refundText", "¥" + MONEY.format(refundAmt));
            it.put("cancelCnt", cancelCnt);
            it.put("allCnt", allCnt);
            rows.add(it);

            totalAmt += dealAmt;
            totalDeal += dealCnt;
            totalRefund += refundCnt;
            totalRefundAmt += refundAmt;
            totalCancel += cancelCnt;
            if (allCnt > 0) activeStores++;
        }

        // 排行：成交额降序，同额比成交单，再比门店编号；无单门店排最后但仍列出（能看到「这家还没开单」）
        rows.sort((a, b) -> {
            int c = Double.compare((Double) b.get("dealAmt"), (Double) a.get("dealAmt"));
            if (c != 0) return c;
            c = Long.compare((Long) b.get("dealCnt"), (Long) a.get("dealCnt"));
            if (c != 0) return c;
            return Long.compare((Long) a.get("storeId"), (Long) b.get("storeId"));
        });
        int rank = 0;
        for (Map<String, Object> it : rows) {
            rank++;
            it.put("rank", rank);
            double amt = (Double) it.get("dealAmt");
            it.put("share", totalAmt > 0 ? Math.round(amt * 1000.0 / totalAmt) / 10.0 : 0);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalAmt", "¥" + MONEY.format(totalAmt));
        summary.put("totalDeal", INT.format(totalDeal));
        summary.put("avg", totalDeal > 0 ? "¥" + MONEY.format(totalAmt / totalDeal) : "—");
        summary.put("refundCnt", INT.format(totalRefund));
        summary.put("refundAmt", "¥" + MONEY.format(totalRefundAmt));
        summary.put("cancelCnt", INT.format(totalCancel));
        summary.put("storeCount", stores.size());
        summary.put("activeStores", activeStores);

        model.addAttribute("pageTitle", "门店业绩排行");
        model.addAttribute("range", range);
        model.addAttribute("rangeStr", rangeStr);
        model.addAttribute("summary", summary);
        model.addAttribute("rows", rows);
        model.addAttribute("empty", rows.isEmpty());
        // 指标卡（2026-12-17 列表页标准块）：口径为所选时段商家全量门店聚合（同 summary，不受排行排序影响）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("成交额（" + rangeStr + "）", summary.get("totalAmt"), "accent"),
                ListStats.stat("成交单", summary.get("totalDeal")),
                ListStats.stat("有业绩门店", activeStores + " / " + stores.size(), "ok"),
                ListStats.stat("退款单", summary.get("refundCnt") + " 单", totalRefund > 0 ? "warn" : ""),
                ListStats.stat("已取消", summary.get("cancelCnt") + " 单")
        ));
        return "store-ranking";
    }


    private static String safeCode(String code) {
        return code == null || code.trim().isEmpty() ? "—" : code.trim();
    }

    private static Number num(Object o) {
        return o == null ? 0 : (Number) o;
    }
}
