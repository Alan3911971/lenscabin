package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantScope;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.MerchantAnalyticsService;
import com.lenscabin.merchant.service.MerchantStoreRankingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.*;

/**
 * 门店业绩排行（2026-12-02 新增）
 *
 * <p>为什么单独做一页：商家后台此前只有「大屏 TOP10 条状图」和「单店经营分析」，
 * 没有一张能把母店、二级分店放在一起按业绩排的表。865 母店要看 866 这类二级店
 * 贡献多少单、多少钱，只能靠肉眼看订单列表数，数不出来。
 *
 * <p>口径与 {@link MerchantAnalyticsService} 保持一致，避免同一个「成交额」两处数不一样：
 * <ul>
 *   <li>成交 = PAID / PENDING_PROCESS / PROCESSING / SHIPPED / COMPLETED，不含 PENDING、CANCELLED、REFUNDED、REFUNDING；</li>
 *   <li>退款单 = REFUNDED / REFUNDING（退款额单列，不冲减成交额）；</li>
 *   <li>时间按 created_at（下单时间）归属。</li>
 * </ul>
 *
 * <p><b>2026-12-20</b>：取数逻辑抽到 {@link MerchantStoreRankingService}，
 * 与全渠道运营控制大屏的「门店组织」面板共用同一份实现，两处口径永久一致。
 * 本 Controller 只保留权限判定与视图装配。
 *
 * <p>可见范围：厂商管理员与母店（同商家最早建的 SELF 店）看全商家；二级分店看这页没有意义，
 * 直接 302 回自己门店详情，别让它们看到别家店的数据。
 */
@Controller
@RequestMapping("/merchant/store-ranking")
public class MerchantStoreRankingController {

    private final StoreRepository storeRepo;
    private final MerchantStoreRankingService ranking;

    public MerchantStoreRankingController(StoreRepository storeRepo, MerchantStoreRankingService ranking) {
        this.storeRepo = storeRepo;
        this.ranking = ranking;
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

        MerchantStoreRankingService.Range rg = MerchantStoreRankingService.Range.of(range);
        MerchantStoreRankingService.Result res = ranking.rank(factoryId, rg, false, null);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (MerchantStoreRankingService.Row row : res.rows) {
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("storeId", row.storeId);
            it.put("code", row.code);
            it.put("name", row.name);
            it.put("typeLabel", row.typeLabel);
            it.put("isMaster", row.master);
            it.put("dealCnt", row.dealCnt);
            it.put("dealAmt", row.dealAmt);
            it.put("amtText", row.amtText);
            it.put("avgText", row.avgText);
            it.put("refundCnt", row.refundCnt);
            it.put("refundText", row.refundText);
            it.put("cancelCnt", row.cancelCnt);
            it.put("rank", row.rank);
            it.put("share", row.share);
            rows.add(it);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalAmt", res.totalAmtText());
        summary.put("totalDeal", res.totalDealText());
        summary.put("avg", res.avgText());
        summary.put("refundCnt", res.totalRefundText());
        summary.put("refundAmt", res.totalRefundAmtText());
        summary.put("cancelCnt", res.totalCancelText());
        summary.put("storeCount", res.storeCount);
        summary.put("activeStores", res.activeStores);

        model.addAttribute("pageTitle", "门店业绩排行");
        model.addAttribute("range", rg.key());
        model.addAttribute("rangeStr", res.rangeLabel);
        model.addAttribute("summary", summary);
        model.addAttribute("rows", rows);
        model.addAttribute("empty", rows.isEmpty());
        // 指标卡（2026-12-17 列表页标准块）：口径为所选时段商家全量门店聚合（同 summary，不受排行排序影响）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("成交额（" + res.rangeLabel + "）", summary.get("totalAmt"), "accent"),
                ListStats.stat("成交单", summary.get("totalDeal")),
                ListStats.stat("有业绩门店", res.activeStores + " / " + res.storeCount, "ok"),
                ListStats.stat("退款单", summary.get("refundCnt") + " 单", res.totalRefund > 0 ? "warn" : ""),
                ListStats.stat("已取消", summary.get("cancelCnt") + " 单")
        ));
        return "store-ranking";
    }
}
