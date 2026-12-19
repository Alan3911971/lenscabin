package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.AiCreditLog;
import com.lenscabin.common.entity.AiCreditOrder;
import com.lenscabin.common.entity.AiCreditPackage;
import com.lenscabin.common.entity.StoreAiCredit;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.AiCreditOrderRepository;
import com.lenscabin.common.repository.AiCreditPackageRepository;
import com.lenscabin.common.repository.StoreAiCreditRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.AiCreditService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SaaS 后台 — 门店 AI 积分管理（2026-11-30 新建）
 *
 * <p>为什么单独开一个页面而不是塞进「额度管理」：那套页面的单位是 token 与试戴次数，
 * 是给技术和对账看的；这里给运营用，单位只有「积分」，一眼看到每家店还剩多少。</p>
 *
 * <p>充值必须走 {@link AiCreditService#topup}，它会同时写 lc_ai_credit_log，
 * 保证「余额 = 流水合计」可对账；禁止在这里直接 setBalance。</p>
 */
@Controller
@RequestMapping("/admin/ai-credit")
public class AdminAiCreditController {

    private final AiCreditService creditService;
    private final StoreAiCreditRepository creditRepo;
    private final StoreRepository storeRepo;
    private final AiCreditOrderRepository orderRepo;
    private final AiCreditPackageRepository packageRepo;

    public AdminAiCreditController(AiCreditService creditService,
                                   StoreAiCreditRepository creditRepo,
                                   StoreRepository storeRepo,
                                   AiCreditOrderRepository orderRepo,
                                   AiCreditPackageRepository packageRepo) {
        this.creditService = creditService;
        this.creditRepo = creditRepo;
        this.storeRepo = storeRepo;
        this.orderRepo = orderRepo;
        this.packageRepo = packageRepo;
    }

    @GetMapping
    public String list(@RequestParam(required = false) Long storeId,
                       @RequestParam(required = false) String success,
                       @RequestParam(required = false) String error,
                       Model model) {
        Map<Long, Store> stores = new LinkedHashMap<>();
        for (Store s : storeRepo.findAll()) {
            stores.put(s.getId(), s);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        long totalBalance = 0;
        long totalRechargedSum = 0;
        long totalConsumedSum = 0;
        for (Store s : stores.values()) {
            StoreAiCredit acc = creditRepo.findByStoreId(s.getId()).orElse(null);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("storeId", s.getId());
            m.put("storeName", s.getStoreName());
            m.put("storeCode", s.getStoreCode());
            m.put("balance", acc == null || acc.getBalance() == null ? 0 : acc.getBalance());
            m.put("totalRecharged", acc == null || acc.getTotalRecharged() == null ? 0 : acc.getTotalRecharged());
            m.put("totalConsumed", acc == null || acc.getTotalConsumed() == null ? 0 : acc.getTotalConsumed());
            totalBalance += (int) m.get("balance");
            totalRechargedSum += ((Number) m.get("totalRecharged")).longValue();
            totalConsumedSum += ((Number) m.get("totalConsumed")).longValue();
            rows.add(m);
        }

        // 选中门店的流水
        Long sel = storeId;
        if (sel == null && !stores.isEmpty()) {
            sel = stores.keySet().iterator().next();
        }
        List<Map<String, Object>> logs = new ArrayList<>();
        if (sel != null) {
            for (AiCreditLog l : creditService.recentLogs(sel, 50)) {
                Map<String, Object> m = new LinkedHashMap<>();
                String tRaw = l.getCreatedAt() == null ? "" : l.getCreatedAt().toString().replace("T", " ");
                m.put("time", tRaw.length() > 16 ? tRaw.substring(0, 16) : tRaw);
                m.put("type", l.getRefType());
                m.put("actionName", l.getActionName());
                m.put("change", l.getChangeAmount());
                m.put("balanceAfter", l.getBalanceAfter());
                m.put("tokens", l.getTokens());
                m.put("remark", l.getRemark());
                logs.add(m);
            }
        }

        model.addAttribute("pageTitle", "AI积分");
        model.addAttribute("rows", rows);
        model.addAttribute("totalBalance", totalBalance);
        model.addAttribute("selectedStoreId", sel);
        model.addAttribute("logs", logs);
        model.addAttribute("matched", sel == null ? true : creditService.sumLog(sel) == creditService.readBalance(sel));

        // 全平台最近购买订单（店主自己花钱买的，运营要能看见钱到没到、分加没加）
        List<Map<String, Object>> orderRows = new ArrayList<>();
        for (AiCreditOrder o : orderRepo.findTop50ByOrderByIdDesc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orderNo", o.getOrderNo());
            m.put("storeId", o.getStoreId());
            Store st = stores.get(o.getStoreId());
            m.put("storeName", st == null ? ("门店 " + o.getStoreId()) : st.getStoreName());
            m.put("credits", o.getCredits());
            m.put("amount", o.getAmountFen() == null ? "0.00" : String.format("%.2f", o.getAmountFen() / 100.0));
            m.put("status", o.getStatus());
            m.put("createdAt", o.getCreatedAt() == null ? "" : o.getCreatedAt().toString().replace("T", " ").substring(0, 16));
            m.put("paidAt", o.getPaidAt() == null ? "" : o.getPaidAt().toString().replace("T", " ").substring(0, 16));
            orderRows.add(m);
        }
        model.addAttribute("orders", orderRows);
        long paidOrders = orderRows.stream().filter(o -> "PAID".equals(o.get("status"))).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("门店数", rows.size()),
                ListStats.stat("余额合计", totalBalance, "accent"),
                ListStats.stat("累计充值", totalRechargedSum, "ok"),
                ListStats.stat("累计消耗", totalConsumedSum, "warn"),
                ListStats.stat("已支付订单", paidOrders)
        ));
        // 套餐定价读库，不在页面写死
        List<Map<String, Object>> packages = new ArrayList<>();
        for (AiCreditPackage p : packageRepo.findByEnabledTrueOrderBySortNoAsc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.getName());
            m.put("credits", p.getCredits());
            m.put("price", p.getPriceFen() == null ? "0.00" : String.format("%.2f", p.getPriceFen() / 100.0));
            packages.add(m);
        }
        model.addAttribute("packages", packages);
        model.addAttribute("success", success);
        model.addAttribute("error", error);
        return "admin/store/ai-credit";
    }

    @PostMapping("/topup")
    public String topup(@RequestParam Long storeId,
                        @RequestParam Integer amount,
                        @RequestParam(required = false) String remark,
                        RedirectAttributes ra) {
        if (amount == null || amount <= 0) {
            ra.addAttribute("error", "充值积分必须大于 0");
            ra.addAttribute("storeId", storeId);
            return "redirect:/admin/ai-credit";
        }
        if (amount > 100000) {
            ra.addAttribute("error", "单次充值不能超过 100000 积分，请分次");
            ra.addAttribute("storeId", storeId);
            return "redirect:/admin/ai-credit";
        }
        try {
            creditService.topup(storeId, amount, null,
                    remark == null || remark.isEmpty() ? "后台手动充值" : remark);
            ra.addAttribute("success", "已为门店 " + storeId + " 充值 " + amount + " 积分");
        } catch (Exception e) {
            ra.addAttribute("error", "充值失败：" + e.getMessage());
        }
        ra.addAttribute("storeId", storeId);
        return "redirect:/admin/ai-credit";
    }
}
