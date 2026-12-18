package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.WechatPayService;
import com.lenscabin.common.util.ListStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 门店后台 — 额度管理
 * 门店查看余额、查看定价、向商家购买额度、查看消耗记录
 */
@Controller
@RequestMapping("/admin/store/quota")
public class StoreQuotaController {

    private static final Logger logger = LoggerFactory.getLogger(StoreQuotaController.class);

    /** 微信支付结果通知地址（与 WechatPayCallbackController 对应） */
    private static final String NOTIFY_URL = "https://saas.lenscabin.com/api/wechat-pay/callback";

    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final StoreQuotaPricingRepository pricingRepo;
    private final StoreQuotaPurchaseRepository storePurchaseRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final WechatPayService wechatPayService;
    private final QuotaTopupRepository topupRepo;

    public StoreQuotaController(StoreQuotaTryonRepository sTryonRepo,
                                StoreQuotaModelRepository sModelRepo,
                                StoreQuotaPricingRepository pricingRepo,
                                StoreQuotaPurchaseRepository storePurchaseRepo,
                                QuotaConsumptionRepository consumptionRepo,
                                WechatPayService wechatPayService,
                                QuotaTopupRepository topupRepo) {
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.pricingRepo = pricingRepo;
        this.storePurchaseRepo = storePurchaseRepo;
        this.consumptionRepo = consumptionRepo;
        this.wechatPayService = wechatPayService;
        this.topupRepo = topupRepo;
    }

    /**
     * 门店端「我的充值台账」：让门店自己也能看到每一笔额度是哪来的。
     * 页面顶部给出账单自证：充值合计 - 消耗合计 = 当前余额，对不上就飘红。
     */
    @GetMapping("/ledger")
    public String ledger(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) {
            model.addAttribute("error", "未找到门店信息");
            model.addAttribute("topups", List.of());
            model.addAttribute("modelTopup", 0L);
            model.addAttribute("modelPay", 0L);
            model.addAttribute("modelBalance", 0L);
            model.addAttribute("modelCheck", "OK");
            model.addAttribute("tryonTopup", 0L);
            model.addAttribute("tryonPay", 0L);
            model.addAttribute("tryonBalance", 0L);
            model.addAttribute("tryonCheck", "OK");
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("充值记录", 0, "accent"),
                    ListStats.stat("已生效", 0, "ok"),
                    ListStats.stat("已作废", 0, "")
            ));
            model.addAttribute("pageTitle", "充值台账");
            return "admin/store/quota/ledger";
        }

        List<QuotaTopup> topups = topupRepo.findByStoreIdOrderByIdDesc(storeId);
        model.addAttribute("topups", topups);
        long effectiveTopups = topups.stream().filter(t -> "EFFECTIVE".equals(t.getStatus())).count();

        long modelTopup = value(topupRepo.sumEffectiveByStore(storeId, "MODEL"));
        long modelPay = value(consumptionRepo.sumModelTokensByStore(storeId));
        long modelBalance = value(sModelRepo.readBalance(storeId));
        model.addAttribute("modelTopup", modelTopup);
        model.addAttribute("modelPay", modelPay);
        model.addAttribute("modelBalance", modelBalance);
        model.addAttribute("modelCheck", (modelTopup - modelPay) == modelBalance ? "OK" : "MISMATCH");

        long tryonTopup = value(topupRepo.sumEffectiveByStore(storeId, "TRYON"));
        long tryonPay = value(consumptionRepo.sumTryonCountByStore(storeId));
        long tryonBalance = value(sTryonRepo.readBalance(storeId));
        model.addAttribute("tryonTopup", tryonTopup);
        model.addAttribute("tryonPay", tryonPay);
        model.addAttribute("tryonBalance", tryonBalance);
        model.addAttribute("tryonCheck", (tryonTopup - tryonPay) == tryonBalance ? "OK" : "MISMATCH");

        model.addAttribute("storeId", storeId);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("充值记录", topups.size(), "accent"),
                ListStats.stat("已生效", effectiveTopups, "ok"),
                ListStats.stat("已作废", topups.size() - effectiveTopups, "")
        ));
        model.addAttribute("pageTitle", "充值台账");
        return "admin/store/quota/ledger";
    }

    private static long value(Long v) {
        return v == null ? 0L : v;
    }

    // ═══════════════════════════════════════════════
    // 1. 额度总览
    // ═══════════════════════════════════════════════

    @GetMapping("")
    public String dashboard(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) {
            // 未绑定门店也必须塞齐模型，否则模板裸引用 ${tryon.balance} 会抛 EL1007E
            model.addAttribute("error", "未找到门店信息");
            model.addAttribute("tryon", new StoreQuotaTryon());
            model.addAttribute("quotaModel", new StoreQuotaModel());
            model.addAttribute("consumptions", List.of());
            model.addAttribute("pageTitle", "额度管理");
            return "admin/store/quota/dashboard";
        }

        StoreQuotaTryon tryon = sTryonRepo.findByStoreId(storeId).orElse(new StoreQuotaTryon());
        StoreQuotaModel qm = sModelRepo.findByStoreId(storeId).orElse(new StoreQuotaModel());

        List<QuotaConsumption> recent = consumptionRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        if (recent.size() > 20) recent = recent.subList(0, 20);

        model.addAttribute("tryon", tryon);
        model.addAttribute("quotaModel", qm);
        model.addAttribute("consumptions", recent);
        model.addAttribute("pageTitle", "额度管理");
        return "admin/store/quota/dashboard";
    }

    // ═══════════════════════════════════════════════
    // 2. 向商家购买额度
    // ═══════════════════════════════════════════════

    @GetMapping("/purchase")
    public String purchasePage(Model model) {
        fillPurchaseModel(model);
        return "admin/store/quota/purchase";
    }

    /** 购买页所需数据（下单成功后就地渲染二维码，也需要同一套数据） */
    private void fillPurchaseModel(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        Long factoryId = SessionUtils.currentFactoryId();

        List<StoreQuotaPricing> pricings = factoryId != null ? pricingRepo.findByFactoryId(factoryId) : List.of();
        StoreQuotaTryon tryon = storeId != null ? sTryonRepo.findByStoreId(storeId).orElse(new StoreQuotaTryon()) : new StoreQuotaTryon();
        StoreQuotaModel qm = storeId != null ? sModelRepo.findByStoreId(storeId).orElse(new StoreQuotaModel()) : new StoreQuotaModel();
        List<StoreQuotaPurchase> history = storeId != null ? storePurchaseRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        model.addAttribute("pricings", pricings);
        model.addAttribute("tryon", tryon);
        model.addAttribute("quotaModel", qm);
        model.addAttribute("history", history);
        model.addAttribute("pageTitle", "购买额度");
    }

    @PostMapping("/purchase/create")
    public String createPurchase(@RequestParam String quotaType,
                                 @RequestParam int amount,
                                 @RequestParam(required = false) String paymentMethod,
                                 @RequestParam(required = false) String remark,
                                 Model model,
                                 RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        Long factoryId = SessionUtils.currentFactoryId();
        if (storeId == null || factoryId == null) {
            ra.addFlashAttribute("error", "未找到门店信息");
            return "redirect:/admin/store/quota/purchase";
        }
        if (amount <= 0) {
            ra.addFlashAttribute("error", "数量必须大于0");
            return "redirect:/admin/store/quota/purchase";
        }

        StoreQuotaPricing pricing = pricingRepo.findByFactoryIdAndQuotaType(factoryId, quotaType).orElse(null);
        if (pricing == null) {
            ra.addFlashAttribute("error", "商家尚未设定该类型额度价格，请联系商家设置");
            return "redirect:/admin/store/quota/purchase";
        }

        // 金额一律由服务端按定价计算，绝不采信前端传值
        BigDecimal totalAmount = pricing.getUnitPrice().multiply(BigDecimal.valueOf(amount));
        if (totalAmount.compareTo(BigDecimal.ZERO) <= 0) {
            ra.addFlashAttribute("error", "应付金额异常，请联系管理员检查定价");
            return "redirect:/admin/store/quota/purchase";
        }
        int amountFen = totalAmount.multiply(BigDecimal.valueOf(100)).intValue();
        if (amountFen <= 0) {
            ra.addFlashAttribute("error", "应付金额不足 1 分，无法发起微信支付");
            return "redirect:/admin/store/quota/purchase";
        }

        StoreQuotaPurchase p = new StoreQuotaPurchase();
        p.setStoreId(storeId);
        p.setFactoryId(factoryId);
        p.setQuotaType(quotaType);
        p.setUnitPrice(pricing.getUnitPrice());
        p.setPaymentMethod("WECHAT");

        if ("TRYON".equals(quotaType)) {
            p.setTryonAmount(amount);
            p.setModelAmount(0L);
        } else {
            p.setModelAmount((long) amount);
            p.setTryonAmount(0);
        }
        p.setTotalAmount(totalAmount);
        p.setPaymentStatus("UNPAID");

        // 订单号必须落进 remark，回调靠「后缀匹配」定位购买记录。
        // ⚠ 用户备注必须拼在订单号前面：若拼在后面，remark 就不再以订单号结尾，EndingWith 永远查不到。
        String orderNo = "LC" + System.currentTimeMillis()
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        String userRemark = (remark != null && !remark.isBlank()) ? remark.trim() : "";
        // remark 列长 200，留足订单号空间，超长截断避免插入失败
        if (userRemark.length() > 140) {
            userRemark = userRemark.substring(0, 140) + "…";
        }
        if (!userRemark.isEmpty()) {
            userRemark = userRemark + "；";
        }
        p.setRemark(userRemark + "微信支付订单号：" + orderNo);
        storePurchaseRepo.save(p);

        String description = ("TRYON".equals(quotaType) ? "AI试戴额度" + amount + "次"
                : "模型Token " + amount);
        String codeUrl = null;
        try {
            codeUrl = wechatPayService.createNativePayOrder(orderNo, description, amountFen, NOTIFY_URL);
        } catch (Exception e) {
            logger.error("[门店充值] 发起微信支付异常 purchaseId={} orderNo={}", p.getId(), orderNo, e);
        }

        if (codeUrl == null || codeUrl.isEmpty()) {
            p.setPaymentStatus("ORDER_FAILED");
            storePurchaseRepo.save(p);
            logger.error("[门店充值] 微信下单失败 purchaseId={} orderNo={} amountFen={}", p.getId(), orderNo, amountFen);
            ra.addFlashAttribute("error", "微信下单失败，请稍后重试；若持续失败请联系管理员检查支付配置");
            return "redirect:/admin/store/quota/purchase";
        }

        logger.info("[门店充值] 支付码已生成 purchaseId={} orderNo={} amountFen={}", p.getId(), orderNo, amountFen);

        fillPurchaseModel(model);
        model.addAttribute("codeUrl", codeUrl);
        model.addAttribute("payOrderNo", orderNo);
        model.addAttribute("payAmount", totalAmount);
        model.addAttribute("payQuantity", amount);
        model.addAttribute("payQuotaType", quotaType);
        model.addAttribute("payDescription", description);
        return "admin/store/quota/purchase";
    }

    /**
     * 支付状态轮询：二维码展示后由页面每 3 秒调用一次，到账即刷新余额
     */
    @GetMapping("/purchase/status")
    @ResponseBody
    public Map<String, Object> purchaseStatus(@RequestParam String orderNo) {
        Map<String, Object> r = new HashMap<>();
        Long storeId = SessionUtils.currentStoreId();
        List<StoreQuotaPurchase> list = storePurchaseRepo.findByRemarkEndingWithOrderByIdDesc(orderNo);
        StoreQuotaPurchase found = null;
        for (StoreQuotaPurchase x : list) {
            if (storeId == null || storeId.equals(x.getStoreId())) {
                found = x;
                break;
            }
        }
        if (found == null) {
            r.put("found", false);
            return r;
        }
        r.put("found", true);
        r.put("paymentStatus", found.getPaymentStatus());
        return r;
    }
}
