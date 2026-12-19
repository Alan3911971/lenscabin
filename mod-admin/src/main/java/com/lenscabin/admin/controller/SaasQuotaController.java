package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * SaaS额度管理 Controller
 * 管理商家级额度的采购与分销
 */
@Controller
@RequestMapping("/admin/quota")
public class SaasQuotaController {

    private final FactoryRepository factoryRepository;
    private final StoreRepository storeRepository;
    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final QuotaPurchaseRepository purchaseRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final SaasConfigRepository configRepo;
    private final QuotaTopupRepository topupRepo;
    private final com.lenscabin.saas.service.QuotaLedgerService quotaLedger;
    private final com.lenscabin.saas.service.AiCreditService aiCreditService;
    private final StoreAiCreditRepository storeAiCreditRepo;
    private final AiCreditLogRepository aiCreditLogRepo;

    public SaasQuotaController(FactoryRepository factoryRepository,
                               StoreRepository storeRepository,
                               WholesaleQuotaTryonRepository wTryonRepo,
                               WholesaleQuotaModelRepository wModelRepo,
                               StoreQuotaTryonRepository sTryonRepo,
                               StoreQuotaModelRepository sModelRepo,
                               QuotaPurchaseRepository purchaseRepo,
                               QuotaConsumptionRepository consumptionRepo,
                               SaasConfigRepository configRepo,
                               QuotaTopupRepository topupRepo,
                               com.lenscabin.saas.service.QuotaLedgerService quotaLedger,
                               com.lenscabin.saas.service.AiCreditService aiCreditService,
                               StoreAiCreditRepository storeAiCreditRepo,
                               AiCreditLogRepository aiCreditLogRepo) {
        this.factoryRepository = factoryRepository;
        this.storeRepository = storeRepository;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.purchaseRepo = purchaseRepo;
        this.consumptionRepo = consumptionRepo;
        this.configRepo = configRepo;
        this.topupRepo = topupRepo;
        this.quotaLedger = quotaLedger;
        this.aiCreditService = aiCreditService;
        this.storeAiCreditRepo = storeAiCreditRepo;
        this.aiCreditLogRepo = aiCreditLogRepo;
    }
    // ─── 手动充值页（2026-12-15 起：统一为「门店 AI 积分」，不再按旧次数/Token 充值） ───
    // 口径说明：AI 积分账户只有门店级（lc_store_ai_credit），商家批发池无积分账户；
    // 旧 lc_store_quota_* 已标注「不再扣减」，故本页只充积分，写入 AiCreditService。
    @GetMapping("/recharge")
    public String rechargePage(@RequestParam(required = false) Long storeId,
                               Model model) {
        List<Store> stores = storeRepository.findAll();
        model.addAttribute("stores", stores);

        Long currentStoreId = storeId;
        if (currentStoreId == null && !stores.isEmpty()) {
            currentStoreId = stores.get(0).getId();
        }
        model.addAttribute("selectedStoreId", currentStoreId);

        String currentTargetName = "";
        int creditBalance = 0, creditRecharged = 0, creditConsumed = 0;
        if (currentStoreId != null) {
            for (Store s : stores) {
                if (s.getId().equals(currentStoreId)) {
                    currentTargetName = s.getStoreName();
                    break;
                }
            }
            creditBalance = aiCreditService.readBalance(currentStoreId);
            StoreAiCredit acc = storeAiCreditRepo.findByStoreId(currentStoreId).orElse(null);
            if (acc != null) {
                creditRecharged = acc.getTotalRecharged() == null ? 0 : acc.getTotalRecharged();
                creditConsumed = acc.getTotalConsumed() == null ? 0 : acc.getTotalConsumed();
            }
        }
        model.addAttribute("currentTargetName", currentTargetName);
        model.addAttribute("currentCreditBalance", creditBalance);
        model.addAttribute("currentCreditRecharged", creditRecharged);
        model.addAttribute("currentCreditConsumed", creditConsumed);

        // 店铺积分数额概览（右侧列表）
        List<Map<String, Object>> storeBalances = new ArrayList<>();
        for (Store s : stores) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("storeId", s.getId());
            item.put("storeName", s.getStoreName());
            item.put("creditBalance", aiCreditService.readBalance(s.getId()));
            storeBalances.add(item);
        }
        model.addAttribute("storeBalances", storeBalances);

        // 积分单价（元/分）：用于「预计金额」展示，仅参考，不改变充值积分数量
        BigDecimal creditPrice = new BigDecimal(configRepo.findByConfigKey("ai.credit.price")
                .map(SaasConfig::getConfigValue).orElse("0.099"));
        model.addAttribute("creditPrice", creditPrice.toPlainString());

        model.addAttribute("pageTitle", "手动充值");
        return "admin/quota-recharge";
    }

    /**
     * 手动给门店充值 AI 积分。
     * 2026-12-15 起：本入口只写积分账户（lc_store_ai_credit），走 AiCreditService.topup 统一加账本。
     */
    @PostMapping("/recharge/credit")
    public String rechargeCredit(@RequestParam Long storeId,
                                 @RequestParam Integer credits,
                                 @RequestParam(required = false) String remark,
                                 RedirectAttributes ra) {
        if (storeId == null) {
            ra.addFlashAttribute("error", "请选择门店");
            return "redirect:/admin/quota/recharge";
        }
        if (credits == null || credits <= 0) {
            ra.addFlashAttribute("error", "充值积分必须大于 0");
            return "redirect:/admin/quota/recharge?storeId=" + storeId;
        }
        if (credits > 100000) {
            ra.addFlashAttribute("error", "单次充值不能超过 100000 积分，请分次");
            return "redirect:/admin/quota/recharge?storeId=" + storeId;
        }
        String storeName = "";
        for (Store s : storeRepository.findAll()) {
            if (s.getId().equals(storeId)) { storeName = s.getStoreName(); break; }
        }
        try {
            aiCreditService.topup(storeId, credits, null,
                    "SaaS手动充值" + (remark == null || remark.isEmpty() ? "" : "：" + remark));
            ra.addFlashAttribute("success", "已为门店「" + storeName + "」充值 " + credits
                    + " 积分，当前余额 " + aiCreditService.readBalance(storeId) + " 分");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "充值失败：" + ex.getMessage());
        }
        return "redirect:/admin/quota/recharge?storeId=" + storeId;
    }

    // ─── 额度总览（同时显示两种额度） ───
    @GetMapping
    public String index() {
        return "redirect:/admin/quota/tryon";
    }

    // ─── 火山图生图额度 ───
    // view=legacy 切到旧「次数/Token」批发池只读视图；默认展示 AI 积分
    @GetMapping("/tryon")
    public String tryonList(@RequestParam(required = false) String view, Model model) {
        model.addAttribute("view", view);
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (WholesaleQuotaTryon q : wTryonRepo.findAll()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("factoryId", q.getFactoryId());
            item.put("factoryName", factoryRepository.findById(q.getFactoryId()).map(Factory::getFactoryName).orElse("未知"));
            item.put("totalPurchased", q.getTotalPurchased());
            item.put("totalDistributed", q.getTotalDistributed());
            item.put("balance", q.getBalance());
            enriched.add(item);
        }
        model.addAttribute("quotas", enriched);
        // 同时加载模型额度数据
        List<Map<String, Object>> modelEnriched = new ArrayList<>();
        for (WholesaleQuotaModel q : wModelRepo.findAll()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("factoryId", q.getFactoryId());
            item.put("factoryName", factoryRepository.findById(q.getFactoryId()).map(Factory::getFactoryName).orElse("未知"));
            item.put("totalPurchased", q.getTotalPurchased());
            item.put("totalDistributed", q.getTotalDistributed());
            item.put("balance", q.getBalance());
            modelEnriched.add(item);
        }
        model.addAttribute("modelQuotas", modelEnriched);
        // 顶部统计卡汇总
        long tPurchased = enriched.stream().mapToLong(m -> ((Number)m.get("totalPurchased")).longValue()).sum();
        long tDistributed = enriched.stream().mapToLong(m -> ((Number)m.get("totalDistributed")).longValue()).sum();
        long tBalance = enriched.stream().mapToLong(m -> ((Number)m.get("balance")).longValue()).sum();
        long mPurchased = modelEnriched.stream().mapToLong(m -> ((Number)m.get("totalPurchased")).longValue()).sum();
        long mDistributed = modelEnriched.stream().mapToLong(m -> ((Number)m.get("totalDistributed")).longValue()).sum();
        long mBalance = modelEnriched.stream().mapToLong(m -> ((Number)m.get("balance")).longValue()).sum();
        model.addAttribute("tPurchased", tPurchased);
        model.addAttribute("tDistributed", tDistributed);
        model.addAttribute("tBalance", tBalance);
        model.addAttribute("mPurchased", mPurchased);
        model.addAttribute("mDistributed", mDistributed);
        model.addAttribute("mBalance", mBalance);

        // ─── AI 积分（现行口径，2026-12-15 起为平台主额度池） ───
        List<Map<String, Object>> creditRows = new ArrayList<>();
        long cBalance = 0, cRecharged = 0, cConsumed = 0;
        int lowCount = 0;
        for (Store s : storeRepository.findAll()) {
            StoreAiCredit acc = storeAiCreditRepo.findByStoreId(s.getId()).orElse(null);
            int bal = acc == null || acc.getBalance() == null ? 0 : acc.getBalance();
            int re = acc == null || acc.getTotalRecharged() == null ? 0 : acc.getTotalRecharged();
            int co = acc == null || acc.getTotalConsumed() == null ? 0 : acc.getTotalConsumed();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("storeId", s.getId());
            item.put("storeName", s.getStoreName());
            item.put("balance", bal);
            item.put("totalRecharged", re);
            item.put("totalConsumed", co);
            creditRows.add(item);
            cBalance += bal;
            cRecharged += re;
            cConsumed += co;
            if (bal < 5) lowCount++;
        }
        model.addAttribute("creditRows", creditRows);
        model.addAttribute("cBalance", cBalance);
        model.addAttribute("cRecharged", cRecharged);
        model.addAttribute("cConsumed", cConsumed);
        model.addAttribute("cLowCount", lowCount);
        // 指标卡（2026-12-17 列表页标准块）：全部门店 AI 积分汇总，不受筛选影响
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("门店数", creditRows.size(), "accent"),
                ListStats.stat("积分总余额", cBalance),
                ListStats.stat("累计充值", cRecharged, "ok"),
                ListStats.stat("累计消耗", cConsumed, "warn"),
                ListStats.stat("低余额门店", lowCount, lowCount > 0 ? "danger" : "")
        ));

        model.addAttribute("pageTitle", "额度管理");
        model.addAttribute("quotaType", "TRYON");
        return "admin/quota-tryon";
    }

    /**
     * 积分入账流水（充值 TOPUP / 赠送 GIFT），按门店聚合展示，供采购记录页「积分充值」视图使用。
     */
    private List<Map<String, Object>> creditTopupRows(Map<Long, String> storeNames) {
        List<AiCreditLog> logs = aiCreditLogRepo.findTop300ByRefTypeInOrderByIdDesc(
                java.util.Arrays.asList("TOPUP", "GIFT"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AiCreditLog l : logs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", l.getId());
            String nm = storeNames.get(l.getStoreId());
            item.put("storeId", l.getStoreId());
            item.put("storeName", nm != null ? nm : ("门店 " + l.getStoreId()));
            item.put("refType", l.getRefType());
            item.put("change", l.getChangeAmount());
            item.put("balanceAfter", l.getBalanceAfter());
            item.put("remark", l.getRemark());
            String t = l.getCreatedAt() == null ? "" : l.getCreatedAt().toString().replace("T", " ");
            item.put("createdAt", t.length() > 16 ? t.substring(0, 16) : t);
            rows.add(item);
        }
        return rows;
    }

    @GetMapping("/tryon/detail/{factoryId}")
    public String tryonDetail(@PathVariable Long factoryId, Model model) {
        Optional<WholesaleQuotaTryon> q = wTryonRepo.findByFactoryId(factoryId);
        WholesaleQuotaTryon quota = q.orElse(new WholesaleQuotaTryon());
        List<QuotaPurchase> purchases = purchaseRepo.findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(factoryId, "TRYON");
        model.addAttribute("quota", quota);
        model.addAttribute("factory", factoryRepository.findById(factoryId).orElse(null));
        model.addAttribute("purchases", purchases);
        // 指标卡：口径为商家全量额度（不受下方采购记录列表影响）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("累计采购", quota.getTotalPurchased()),
                ListStats.stat("已分销", quota.getTotalDistributed(), "warn"),
                ListStats.stat("剩余可分销", quota.getBalance(), "ok"),
                ListStats.stat("采购记录", purchases.size(), "accent")
        ));
        model.addAttribute("pageTitle", "商家火山额度详情");
        return "admin/quota-tryon-detail";
    }

    // ─── 模型API额度 ───
    @GetMapping("/model")
    public String modelList(Model model) {
        List<WholesaleQuotaModel> quotas = wModelRepo.findAll();
        model.addAttribute("quotas", quotas);
        List<Factory> factories = factoryRepository.findAll();
        model.addAttribute("factories", factories);
        // 2026-10-23：模板原写法 ${factories.?[id == q.factoryId].iterator().next().factoryName} 有两处必炸：
        // ① SpEL 选择体 .?[...] 内引用外层 th:each 变量 q 会抛 EL1008E（选择体里只认 #this）；
        // ② 空集合/无匹配时 .iterator().next() 抛 NoSuchElementException。
        // 改为控制器预算 id → 商家名 的 Map，模板用 Map[key] + Elvis 兜底。
        Map<Long, String> factoryNames = new LinkedHashMap<>();
        for (Factory f : factories) {
            if (f != null && f.getId() != null) factoryNames.put(f.getId(), f.getFactoryName());
        }
        model.addAttribute("factoryNames", factoryNames);
        // 指标卡口径：全部商家模型额度汇总（真实聚合）
        long mTotalPurchased = quotas.stream().mapToLong(q -> q.getTotalPurchased() == null ? 0L : q.getTotalPurchased()).sum();
        long mTotalDistributed = quotas.stream().mapToLong(q -> q.getTotalDistributed() == null ? 0L : q.getTotalDistributed()).sum();
        long mTotalBalance = quotas.stream().mapToLong(q -> q.getBalance() == null ? 0L : q.getBalance()).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("商家数", quotas.size(), "accent"),
                ListStats.stat("已采购 Token", mTotalPurchased),
                ListStats.stat("已分销 Token", mTotalDistributed),
                ListStats.stat("剩余可分销 Token", mTotalBalance, "ok")
        ));
        model.addAttribute("pageTitle", "模型API额度管理");
        model.addAttribute("quotaType", "MODEL");
        return "admin/quota-model";
    }

    @GetMapping("/model/detail/{factoryId}")
    public String modelDetail(@PathVariable Long factoryId, Model model) {
        Optional<WholesaleQuotaModel> q = wModelRepo.findByFactoryId(factoryId);
        WholesaleQuotaModel quota = q.orElse(new WholesaleQuotaModel());
        List<QuotaPurchase> purchases = purchaseRepo.findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(factoryId, "MODEL");
        model.addAttribute("quota", quota);
        model.addAttribute("factory", factoryRepository.findById(factoryId).orElse(null));
        model.addAttribute("purchases", purchases);
        // 指标卡口径：该商家模型额度全量（采购/分销/剩余），替换原三张自定义 KPI 卡
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("累计采购(Token)", quota.getTotalPurchased() == null ? 0L : quota.getTotalPurchased(), "accent"),
                ListStats.stat("已分销(Token)", quota.getTotalDistributed() == null ? 0L : quota.getTotalDistributed()),
                ListStats.stat("剩余可分销(Token)", quota.getBalance() == null ? 0L : quota.getBalance(), "ok")
        ));
        model.addAttribute("pageTitle", "商家模型额度详情");
        return "admin/quota-model-detail";
    }

    // ─── 采购管理 ───
    // 2026-12-15：新增充值一律走 AI 积分（lc_store_ai_credit）；旧「采购」单据（次数/Token 批发池）只读留档。
    @GetMapping("/purchases")
    public String purchaseList(@RequestParam(required = false) String type,
                               @RequestParam(required = false) String view,
                               Model model) {
        // 积分充值记录（来自 lc_ai_credit_log 的 TOPUP / GIFT 流水）
        Map<Long, String> storeNameMap = new LinkedHashMap<>();
        for (Store s : storeRepository.findAll()) {
            storeNameMap.put(s.getId(), s.getStoreName());
        }
        List<Map<String, Object>> creditTopups = creditTopupRows(storeNameMap);
        long totalCredits = 0;
        for (Map<String, Object> r : creditTopups) {
            totalCredits += ((Number) r.get("change")).longValue();
        }
        model.addAttribute("creditTopups", creditTopups);
        model.addAttribute("totalCredits", totalCredits);
        model.addAttribute("stores", storeRepository.findAll());
        model.addAttribute("view", view);
        // 积分参考单价，仅用于「预计金额」展示
        BigDecimal creditPrice = new BigDecimal(configRepo.findByConfigKey("ai.credit.price")
                .map(SaasConfig::getConfigValue).orElse("0.099"));
        model.addAttribute("creditPrice", creditPrice.toPlainString());

        // 历史采购单据（旧批发池，只读）
        List<QuotaPurchase> rawPurchases;
        if (type != null && !type.isEmpty()) {
            rawPurchases = purchaseRepo.findByQuotaTypeOrderByCreatedAtDesc(type);
        } else {
            rawPurchases = purchaseRepo.findAll();
        }
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (QuotaPurchase p : rawPurchases) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("factoryName", factoryRepository.findById(p.getFactoryId()).map(Factory::getFactoryName).orElse("未知"));
            item.put("quotaType", p.getQuotaType());
            item.put("tryonAmount", p.getTryonAmount());
            // 修复：原实现统一取 modelAmount，TRYON 类型永远显示 0
            item.put("modelAmount", "TRYON".equals(p.getQuotaType())
                    ? (p.getTryonAmount() + " 次")
                    : (p.getModelAmount() + " Token"));
            item.put("unitPrice", p.getUnitPrice());
            item.put("totalAmount", p.getTotalAmount());
            item.put("paymentStatus", p.getPaymentStatus());
            item.put("remark", p.getRemark());
            item.put("operator", p.getOperator());
            item.put("createdAt", p.getCreatedAt());
            enriched.add(item);
        }
        model.addAttribute("purchases", enriched);
        model.addAttribute("type", type);
        model.addAttribute("factories", factoryRepository.findAll());
        // 指标卡（2026-12-17 列表页标准块）：积分流水 + 历史采购单据全量汇总
        long paidCount = rawPurchases.stream().filter(x -> "PAID".equals(x.getPaymentStatus())).count();
        long unpaidCount = rawPurchases.stream().filter(x -> !"PAID".equals(x.getPaymentStatus())).count();
        java.math.BigDecimal purchaseAmount = rawPurchases.stream()
                .map(x -> x.getTotalAmount() == null ? java.math.BigDecimal.ZERO : x.getTotalAmount())
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("累计充值积分", totalCredits, "accent"),
                ListStats.stat("入账记录", creditTopups.size()),
                ListStats.stat("历史采购单", rawPurchases.size()),
                ListStats.stat("已支付", paidCount, "ok"),
                ListStats.stat("待支付", unpaidCount, unpaidCount > 0 ? "warn" : ""),
                ListStats.stat("采购金额", "¥" + purchaseAmount.setScale(2, java.math.RoundingMode.HALF_UP))
        ));
        model.addAttribute("pageTitle", "额度采购记录");
        return "admin/quota-purchases";
    }

    @PostMapping("/purchases/create")
    public String createPurchase(@RequestParam(required = false) Long factoryId,
                                 @RequestParam(required = false) Long storeId,
                                 @RequestParam(required = false, defaultValue = "FACTORY") String targetType,
                                 @RequestParam String quotaType,
                                 @RequestParam(required = false) Integer tryonAmount,
                                 @RequestParam(required = false) Long modelAmount,
                                 @RequestParam BigDecimal unitPrice,
                                 @RequestParam(required = false) String remark,
                                 RedirectAttributes ra) {
        BigDecimal amount = BigDecimal.ZERO;
        if ("TRYON".equals(quotaType)) {
            int qty = tryonAmount != null ? tryonAmount : 0;
            amount = BigDecimal.valueOf(qty);
        } else {
            long qty = modelAmount != null ? modelAmount : 0L;
            amount = BigDecimal.valueOf(qty);
        }
        BigDecimal total = unitPrice.multiply(amount);

        if ("STORE".equals(targetType) && storeId != null) {
            // 给门店充值：必须走 QuotaLedgerService，禁止再出现「直接 setBalance 不落凭证」的写法
            long qty = "TRYON".equals(quotaType)
                    ? (tryonAmount != null ? tryonAmount : 0)
                    : (modelAmount != null ? modelAmount : 0L);
            if (qty <= 0) {
                ra.addFlashAttribute("error", "充值数量必须大于 0");
                return "redirect:/admin/quota/recharge?targetType=STORE&storeId=" + storeId;
            }
            try {
                com.lenscabin.saas.service.QuotaLedgerService.CreditResult r = quotaLedger.creditStore(
                        storeId, quotaType, qty, "SAAS_MANUAL", null,
                        unitPrice, total, null, "SaaS管理员",
                        "SaaS后台手工充值" + (remark == null || remark.isEmpty() ? "" : "：" + remark));
                if (!r.isApplied()) {
                    ra.addFlashAttribute("error", "该笔充值重复，已跳过入账");
                    return "redirect:/admin/quota/recharge?targetType=STORE&storeId=" + storeId;
                }
                ra.addFlashAttribute("success", "门店充值成功，额度已入账并生成台账凭证 #" + r.getTopupId()
                        + "，当前余额 " + r.getBalanceAfter());
            } catch (IllegalArgumentException ex) {
                ra.addFlashAttribute("error", "充值失败：" + ex.getMessage());
            }
            return "redirect:/admin/quota/recharge?targetType=STORE&storeId=" + storeId;
        } else if (factoryId != null) {
            // 给商家（工厂批发池）充值
            QuotaPurchase p = new QuotaPurchase();
            p.setFactoryId(factoryId);
            p.setQuotaType(quotaType);
            if ("TRYON".equals(quotaType)) {
                p.setTryonAmount(tryonAmount != null ? tryonAmount : 0);
                p.setModelAmount(0L);
            } else {
                p.setModelAmount(modelAmount != null ? modelAmount : 0L);
                p.setTryonAmount(0);
            }
            p.setUnitPrice(unitPrice);
            p.setTotalAmount(total);
            p.setRemark(remark);
            p.setOperator("SaaS管理员");
            purchaseRepo.save(p);

            // SaaS 手工录入视为已到账，走总闸入账并留凭证
            try {
                com.lenscabin.saas.service.QuotaLedgerService.CreditResult r = creditQuota(p);
                if (!r.isApplied()) {
                    ra.addFlashAttribute("error", "该采购单已入账，请勿重复提交");
                    return "redirect:/admin/quota/purchases?type=" + quotaType;
                }
                p.setPaymentStatus("PAID");
                purchaseRepo.save(p);
                ra.addFlashAttribute("success", "采购记录创建成功，工厂批发额度已入账（台账凭证 #" + r.getTopupId() + "）");
            } catch (Exception ex) {
                p.setPaymentStatus("UNPAID");
                purchaseRepo.save(p);
                ra.addFlashAttribute("error", "采购记录已创建但入账失败：" + ex.getMessage() + "，请在列表重新确认到账");
            }
            return "redirect:/admin/quota/purchases?type=" + quotaType;
        } else {
            ra.addFlashAttribute("error", "请选择充值对象");
            return "redirect:/admin/quota/recharge";
        }
    }

    // ─── 确认到账（商家自助充值 UNPAID → PAID + 入账批发额度） ───
    @PostMapping("/purchases/confirm/{id}")
    public String confirmPurchase(@PathVariable Long id, RedirectAttributes ra) {
        Optional<QuotaPurchase> opt = purchaseRepo.findById(id);
        if (opt.isEmpty()) {
            ra.addFlashAttribute("error", "采购记录不存在");
            return "redirect:/admin/quota/purchases";
        }
        QuotaPurchase p = opt.get();
        if (!"UNPAID".equals(p.getPaymentStatus())) {
            ra.addFlashAttribute("error", "该笔采购已到账，请勿重复确认");
            return "redirect:/admin/quota/purchases";
        }
        // payment_ref 用采购单号做幂等键：同一笔采购无论被确认几次，只入一次账
        try {
            com.lenscabin.saas.service.QuotaLedgerService.CreditResult r = creditQuota(p);
            if (!r.isApplied()) {
                p.setPaymentStatus("PAID");
                purchaseRepo.save(p);
                ra.addFlashAttribute("success", "该采购单此前已入账，未重复计入");
                return "redirect:/admin/quota/purchases";
            }
            p.setPaymentStatus("PAID");
            purchaseRepo.save(p);
            ra.addFlashAttribute("success", "已确认到账，工厂批发额度已入账（台账凭证 #" + r.getTopupId() + "）");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "确认失败：" + ex.getMessage());
        }
        return "redirect:/admin/quota/purchases";
    }

    /**
     * 采购单入账 → 工厂批发额度
     *
     * 2026-10-27 起统一走 QuotaLedgerService：原子自增 + 落 lc_quota_topup 台账，同事务。
     * 在此之前这里是 findById 后 setBalance 再 save，既无凭证，并发两次确认还会丢更新。
     */
    private com.lenscabin.saas.service.QuotaLedgerService.CreditResult creditQuota(QuotaPurchase p) {
        long qty = "TRYON".equals(p.getQuotaType())
                ? (p.getTryonAmount() == null ? 0L : p.getTryonAmount())
                : (p.getModelAmount() == null ? 0L : p.getModelAmount());
        if (qty <= 0) {
            throw new IllegalArgumentException("采购数量必须大于 0");
        }
        String ref = "SAAS-PURCHASE-" + p.getId();
        return quotaLedger.creditFactory(p.getFactoryId(), p.getQuotaType(), qty, "SAAS_MANUAL", ref,
                p.getUnitPrice(), p.getTotalAmount(), p.getOperator(),
                "SaaS后台录入采购单 #" + p.getId()
                        + (p.getRemark() == null || p.getRemark().isEmpty() ? "" : "；" + p.getRemark()));
    }

    // ─── 门店额度双账本（充值台账 + 消耗流水，含余额校验） ───
    @GetMapping("/consumption/{storeId}")
    public String storeConsumption(@PathVariable Long storeId, Model model) {
        List<QuotaConsumption> tryonLogs = consumptionRepo.findByStoreIdAndQuotaTypeOrderByCreatedAtDesc(storeId, "TRYON");
        List<QuotaConsumption> modelLogs = consumptionRepo.findByStoreIdAndQuotaTypeOrderByCreatedAtDesc(storeId, "MODEL");
        List<QuotaTopup> topupLogs = topupRepo.findByStoreIdOrderByIdDesc(storeId);
        model.addAttribute("tryonLogs", tryonLogs);
        model.addAttribute("modelLogs", modelLogs);
        model.addAttribute("topupLogs", topupLogs);

        // 账本校验：balance 必须等于「∑台账 − ∑消耗」，不等说明有代码绕过了 QuotaLedgerService
        long modelTopupSum = sumTopup(storeId, "MODEL");
        long tryonTopupSum = sumTopup(storeId, "TRYON");
        long modelPaySum = modelLogs.stream().mapToLong(c -> c.getModelTokens() == null ? 0L : c.getModelTokens()).sum();
        long tryonPaySum = tryonLogs.stream().mapToLong(QuotaConsumption::getTryonCount).sum();
        long modelBalance = sModelRepo.findByStoreId(storeId).map(StoreQuotaModel::getBalance).orElse(0L);
        long tryonBalance = sTryonRepo.findByStoreId(storeId).map(StoreQuotaTryon::getBalance)
                .map(Integer::longValue).orElse(0L);

        model.addAttribute("modelTopupSum", modelTopupSum);
        model.addAttribute("modelPaySum", modelPaySum);
        model.addAttribute("modelBalance", modelBalance);
        model.addAttribute("modelCheck", modelTopupSum - modelPaySum == modelBalance ? "OK" : "不符");
        model.addAttribute("tryonTopupSum", tryonTopupSum);
        model.addAttribute("tryonPaySum", tryonPaySum);
        model.addAttribute("tryonBalance", tryonBalance);
        model.addAttribute("tryonCheck", tryonTopupSum - tryonPaySum == tryonBalance ? "OK" : "不符");

        // 指标卡口径：该门店全量账本（充值凭证数 + 余额 + 消耗流水数）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("充值凭证", topupLogs.size(), "accent"),
                ListStats.stat("AI试戴余额", tryonBalance + " 次", "ok"),
                ListStats.stat("模型余额", modelBalance + " T", "ok"),
                ListStats.stat("消耗流水", tryonLogs.size() + modelLogs.size())
        ));

        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "门店额度双账本");
        return "admin/quota-consumption";
    }

    private long sumTopup(Long storeId, String quotaType) {
        Long v = topupRepo.sumEffectiveByStore(storeId, quotaType);
        return v == null ? 0L : v;
    }

    // ─── 额度消耗报表 ───
    @GetMapping("/report")
    public String consumptionReport(@RequestParam(required = false) Long factoryId,
                                     @RequestParam(required = false) String quotaType,
                                     Model model) {
        List<Factory> factories = factoryRepository.findAll();
        model.addAttribute("factories", factories);
        if (factoryId == null && !factories.isEmpty()) factoryId = factories.get(0).getId();

        List<QuotaConsumption> records;
        if (factoryId != null && quotaType != null && !quotaType.isEmpty()) {
            records = consumptionRepo.findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(factoryId, quotaType);
        } else if (factoryId != null) {
            records = consumptionRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        } else {
            records = consumptionRepo.findAll();
        }
        // 按天统计
        java.util.LinkedHashMap<String, Long> dailyTryon = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Long> dailyModel = new java.util.LinkedHashMap<>();
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("MM-dd");
        for (QuotaConsumption r : records) {
            String day = sdf.format(java.util.Date.from(r.getCreatedAt().atZone(java.time.ZoneId.systemDefault()).toInstant()));
            if ("TRYON".equals(r.getQuotaType())) dailyTryon.merge(day, (long)r.getTryonCount(), Long::sum);
            else dailyModel.merge(day, r.getModelTokens() != null ? r.getModelTokens() : 0L, Long::sum);
        }
        long totalTryon = records.stream().filter(r -> "TRYON".equals(r.getQuotaType())).mapToLong(r -> r.getTryonCount()).sum();
        long totalModel = records.stream().filter(r -> "MODEL".equals(r.getQuotaType())).mapToLong(r -> r.getModelTokens() != null ? r.getModelTokens() : 0L).sum();
        model.addAttribute("records", records);
        model.addAttribute("dailyTryon", dailyTryon);
        model.addAttribute("dailyModel", dailyModel);
        model.addAttribute("totalTryon", totalTryon);
        model.addAttribute("totalModel", totalModel);
        model.addAttribute("selectedFactoryId", factoryId);
        model.addAttribute("selectedType", quotaType);

        // 指标卡口径：全平台额度消耗流水全量汇总，不受上方商家/类型筛选影响
        List<QuotaConsumption> allRecords = consumptionRepo.findAll();
        // tryonCount 是基本类型 int，不能和 null 比较
        long allTryon = allRecords.stream().filter(r -> "TRYON".equals(r.getQuotaType()))
                .mapToLong(r -> (long) r.getTryonCount()).sum();
        long allModel = allRecords.stream().filter(r -> "MODEL".equals(r.getQuotaType()))
                .mapToLong(r -> r.getModelTokens() == null ? 0L : r.getModelTokens()).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("消耗流水", allRecords.size(), "accent"),
                ListStats.stat("AI试戴消耗", allTryon + " 次"),
                ListStats.stat("模型Token消耗", allModel + " T", "ok")
        ));

        model.addAttribute("pageTitle", "额度消耗报表");
        return "admin/quota-report";
    }
}
