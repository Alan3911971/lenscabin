package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.AiActionPrice;
import com.lenscabin.common.entity.AiCreditLog;
import com.lenscabin.common.entity.AiCreditOrder;
import com.lenscabin.common.entity.AiCreditPackage;
import com.lenscabin.common.entity.StoreAiCredit;
import com.lenscabin.common.repository.AiActionPriceRepository;
import com.lenscabin.common.repository.StoreAiCreditRepository;
import com.lenscabin.saas.service.AiCreditOrderService;
import com.lenscabin.saas.service.AiCreditService;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App「我的 → AI积分」接口（2026-11-30 新建）。
 *
 * <p>口径：对外只有「积分」，token 一律不出现。余额不足时由
 * {@code ModelRouterService} 抛 {@code QuotaInsufficientException}，
 * 消息里带「请到我的 → AI积分购买」。</p>
 *
 * <p><b>鉴权</b>：类级 {@code @RequireAppRole(OPERATOR)}——店主/店长/店员都能看自己店的余额，
 * 但只有店主的账号才需要自己掏钱买，角色档位不影响查看。</p>
 *
 * <p><b>门店隔离</b>：storeId 只从 {@link MerchantAppContext} 取，不接受前端传参。</p>
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppAiCreditController {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final AiCreditService creditService;
    private final StoreAiCreditRepository creditRepo;
    private final AiActionPriceRepository priceRepo;
    private final AiCreditOrderService orderService;

    public MerchantAppAiCreditController(AiCreditService creditService,
                                         StoreAiCreditRepository creditRepo,
                                         AiActionPriceRepository priceRepo,
                                         AiCreditOrderService orderService) {
        this.creditService = creditService;
        this.creditRepo = creditRepo;
        this.priceRepo = priceRepo;
        this.orderService = orderService;
    }

    /**
     * GET /merchant/api/app/ai/credit
     * → {success, storeId, balance, totalConsumed, totalRecharged, lowBalance, list[], pricing[]}
     */
    @GetMapping("/credit")
    public Map<String, Object> credit() {
        Long sid = MerchantAppContext.currentStoreId();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("storeId", sid);

        StoreAiCredit acc = creditRepo.findByStoreId(sid).orElse(null);
        int balance = acc == null || acc.getBalance() == null ? 0 : acc.getBalance();
        r.put("balance", balance);
        r.put("totalConsumed", acc == null || acc.getTotalConsumed() == null ? 0 : acc.getTotalConsumed());
        r.put("totalRecharged", acc == null || acc.getTotalRecharged() == null ? 0 : acc.getTotalRecharged());
        // 低于 5 分提示「快用完了」，与「余额不足」分开：前者还能用，后者才拦截
        r.put("lowBalance", balance > 0 && balance < 5);

        List<Map<String, Object>> logs = new ArrayList<>();
        for (AiCreditLog l : creditService.recentLogs(sid, 50)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", l.getCreatedAt() == null ? "" : l.getCreatedAt().format(FMT));
            m.put("type", l.getRefType());
            m.put("typeCn", typeCn(l.getRefType()));
            m.put("actionName", l.getActionName());
            m.put("change", l.getChangeAmount());
            m.put("balanceAfter", l.getBalanceAfter());
            m.put("remark", l.getRemark());
            logs.add(m);
        }
        r.put("list", logs);

        List<Map<String, Object>> pricing = new ArrayList<>();
        for (AiActionPrice p : priceRepo.findAll()) {
            if (p.getEnabled() != null && p.getEnabled() == 0) continue;
            if ("DEFAULT".equals(p.getActionKey()) || "UNIT_TEST".equals(p.getActionKey())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("actionKey", p.getActionKey());
            m.put("actionName", p.getActionName());
            m.put("credits", p.getCredits());
            pricing.add(m);
        }
        r.put("pricing", pricing);

        // 对账提示：账户余额与流水合计不一致时明确暴露，不静默
        long sum = creditService.sumLog(sid);
        r.put("ledgerMatched", sum == balance);
        return r;
    }

    // ==================== 自助购买（2026-11-30） ====================

    /**
     * GET /merchant/api/app/ai/credit/packages
     * → 可购买套餐（价格单位元，积分买断不过期）
     */
    @GetMapping("/credit/packages")
    public Map<String, Object> packages() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (AiCreditPackage p : orderService.enabledPackages()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", p.getPackageKey());
            m.put("name", p.getName());
            m.put("credits", p.getCredits());
            m.put("priceYuan", p.getPriceYuan());
            m.put("note", p.getNote());
            list.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("list", list);
        r.put("expireRule", "购买后长期有效，不月底清零");
        return r;
    }

    /**
     * POST /merchant/api/app/ai/credit/order {packageKey}
     * → {success, orderNo, credits, amountYuan, codeUrl}
     *
     * <p>金额与积分一律取套餐表，不接受前端传价。codeUrl 为微信 Native 二维码内容，
     * 前端渲染成二维码后用 /credit/order/{orderNo} 轮询到账。</p>
     */
    @PostMapping("/credit/order")
    public Map<String, Object> createOrder(@RequestBody Map<String, Object> body) {
        Long sid = MerchantAppContext.currentStoreId();
        Map<String, Object> r = new LinkedHashMap<>();
        Object pk = body == null ? null : body.get("packageKey");
        if (pk == null || String.valueOf(pk).trim().isEmpty()) {
            r.put("success", false);
            r.put("message", "请选择积分套餐");
            return r;
        }
        AiCreditOrder order;
        try {
            order = orderService.createOrder(sid, String.valueOf(pk).trim(), MerchantAppContext.currentStaffId());
        } catch (IllegalArgumentException e) {
            r.put("success", false);
            r.put("message", e.getMessage());
            return r;
        }
        String codeUrl = orderService.nativeCodeUrl(order);
        if (codeUrl == null || codeUrl.trim().isEmpty()) {
            // 支付通道未配置时如实告知，不生成假二维码
            r.put("success", false);
            r.put("orderNo", order.getOrderNo());
            r.put("message", "微信支付通道暂不可用，请联系平台充值");
            return r;
        }
        r.put("success", true);
        r.put("orderNo", order.getOrderNo());
        r.put("credits", order.getCredits());
        r.put("amountYuan", String.format("%.2f", order.getAmountFen() / 100.0));
        r.put("codeUrl", codeUrl);
        return r;
    }

    /**
     * GET /merchant/api/app/ai/credit/order/{orderNo}
     * → {success, status, credits, balance}  （PAID 时 balance 为最新余额）
     */
    @GetMapping("/credit/order/{orderNo}")
    public Map<String, Object> orderStatus(@PathVariable String orderNo) {
        Long sid = MerchantAppContext.currentStoreId();
        Map<String, Object> r = new LinkedHashMap<>();
        AiCreditOrder o = orderService.findByOrderNo(orderNo).orElse(null);
        if (o == null || !sid.equals(o.getStoreId())) {
            r.put("success", false);
            r.put("message", "订单不存在");
            return r;
        }
        r.put("success", true);
        r.put("status", o.getStatus());
        r.put("credits", o.getCredits());
        r.put("balance", creditService.readBalance(sid));
        return r;
    }

    private String typeCn(String t) {
        if (t == null) return "—";
        switch (t) {
            case "TOPUP": return "充值";
            case "GIFT": return "赠送";
            case "CONSUME": return "消耗";
            case "REFUND": return "退还";
            default: return t;
        }
    }
}
