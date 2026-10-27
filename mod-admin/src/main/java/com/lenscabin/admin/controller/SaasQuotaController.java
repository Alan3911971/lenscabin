package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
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
                               com.lenscabin.saas.service.QuotaLedgerService quotaLedger) {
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
    }
    // ─── 手动充值页（SaaS直接给商家或门店充值，即录即到账） ───
    @GetMapping("/recharge")
    public String rechargePage(@RequestParam(required = false) Long factoryId,
                               @RequestParam(required = false) Long storeId,
                               @RequestParam(required = false, defaultValue = "FACTORY") String targetType,
                               Model model) {
        List<Factory> factories = factoryRepository.findAll();
        List<Store> stores = storeRepository.findAll();
        model.addAttribute("factories", factories);
        model.addAttribute("stores", stores);
        model.addAttribute("targetType", targetType);

        // 当前选中商家（默认第一个）
        Long currentFactoryId = factoryId;
        if (currentFactoryId == null && !factories.isEmpty()) {
            currentFactoryId = factories.get(0).getId();
        }
        model.addAttribute("selectedFactoryId", currentFactoryId);

        // 当前选中门店（默认第一个）
        Long currentStoreId = storeId;
        if (currentStoreId == null && !stores.isEmpty()) {
            currentStoreId = stores.get(0).getId();
        }
        model.addAttribute("selectedStoreId", currentStoreId);

        // 单价配置
        BigDecimal tryonPrice = new BigDecimal(configRepo.findByConfigKey("quota.tryon.price").map(SaasConfig::getConfigValue).orElse("0.05"));
        BigDecimal modelPrice = new BigDecimal(configRepo.findByConfigKey("quota.model.price").map(SaasConfig::getConfigValue).orElse("0.0001"));
        model.addAttribute("tryonPrice", tryonPrice.toPlainString());
        model.addAttribute("modelPrice", modelPrice.toPlainString());

        // 当前额度概览（根据目标类型显示商家或门店额度）
        long tryonBalance = 0L, tryonPurchased = 0L, tryonDistributed = 0L;
        long modelBalance = 0L, modelPurchased = 0L, modelDistributed = 0L;
        String currentTargetName = "";
        if ("STORE".equals(targetType) && currentStoreId != null) {
            // 门店额度
            for (Store s : stores) {
                if (s.getId().equals(currentStoreId)) {
                    currentTargetName = s.getStoreName();
                    break;
                }
            }
            StoreQuotaTryon tq = sTryonRepo.findByStoreId(currentStoreId).orElse(null);
            if (tq != null) {
                tryonBalance = tq.getBalance();
                tryonPurchased = tq.getTotalRecharged();
                tryonDistributed = tq.getTotalConsumed();
            }
            StoreQuotaModel mq = sModelRepo.findByStoreId(currentStoreId).orElse(null);
            if (mq != null) {
                modelBalance = mq.getBalance();
                modelPurchased = mq.getTotalRecharged();
                modelDistributed = mq.getTotalConsumed();
            }
        } else if (currentFactoryId != null) {
            // 商家额度
            for (Factory f : factories) {
                if (f.getId().equals(currentFactoryId)) {
                    currentTargetName = f.getFactoryName();
                    break;
                }
            }
            WholesaleQuotaTryon tq = wTryonRepo.findByFactoryId(currentFactoryId).orElse(null);
            if (tq != null) {
                tryonBalance = tq.getBalance();
                tryonPurchased = tq.getTotalPurchased();
                tryonDistributed = tq.getTotalDistributed();
            }
            WholesaleQuotaModel mq = wModelRepo.findByFactoryId(currentFactoryId).orElse(null);
            if (mq != null) {
                modelBalance = mq.getBalance();
                modelPurchased = mq.getTotalPurchased();
                modelDistributed = mq.getTotalDistributed();
            }
        }
        model.addAttribute("currentTargetName", currentTargetName);
        model.addAttribute("currentTryonBalance", tryonBalance);
        model.addAttribute("currentTryonPurchased", tryonPurchased);
        model.addAttribute("currentTryonDistributed", tryonDistributed);
        model.addAttribute("currentModelBalance", modelBalance);
        model.addAttribute("currentModelPurchased", modelPurchased);
        model.addAttribute("currentModelDistributed", modelDistributed);

        // 全部商家余额概览（右侧列表）
        List<Map<String, Object>> factoryBalances = new ArrayList<>();
        for (Factory f : factories) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("factoryId", f.getId());
            item.put("factoryName", f.getFactoryName());
            WholesaleQuotaTryon tq2 = wTryonRepo.findByFactoryId(f.getId()).orElse(null);
            WholesaleQuotaModel mq2 = wModelRepo.findByFactoryId(f.getId()).orElse(null);
            item.put("tryonBalance", tq2 != null ? tq2.getBalance() : 0L);
            item.put("modelBalance", mq2 != null ? mq2.getBalance() : 0L);
            factoryBalances.add(item);
        }
        model.addAttribute("factoryBalances", factoryBalances);

        // 全部门店余额概览（右侧列表）
        List<Map<String, Object>> storeBalances = new ArrayList<>();
        for (Store s : stores) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("storeId", s.getId());
            item.put("storeName", s.getStoreName());
            StoreQuotaTryon tq2 = sTryonRepo.findByStoreId(s.getId()).orElse(null);
            StoreQuotaModel mq2 = sModelRepo.findByStoreId(s.getId()).orElse(null);
            item.put("tryonBalance", tq2 != null ? tq2.getBalance() : 0L);
            item.put("modelBalance", mq2 != null ? mq2.getBalance() : 0L);
            storeBalances.add(item);
        }
        model.addAttribute("storeBalances", storeBalances);

        model.addAttribute("pageTitle", "手动充值");
        return "admin/quota-recharge";
    }

    // ─── 额度总览（同时显示两种额度） ───
    @GetMapping
    public String index() {
        return "redirect:/admin/quota/tryon";
    }

    // ─── 火山图生图额度 ───
    @GetMapping("/tryon")
    public String tryonList(Model model) {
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
        model.addAttribute("pageTitle", "额度管理");
        model.addAttribute("quotaType", "TRYON");
        return "admin/quota-tryon";
    }

    @GetMapping("/tryon/detail/{factoryId}")
    public String tryonDetail(@PathVariable Long factoryId, Model model) {
        Optional<WholesaleQuotaTryon> q = wTryonRepo.findByFactoryId(factoryId);
        WholesaleQuotaTryon quota = q.orElse(new WholesaleQuotaTryon());
        List<QuotaPurchase> purchases = purchaseRepo.findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(factoryId, "TRYON");
        model.addAttribute("quota", quota);
        model.addAttribute("factory", factoryRepository.findById(factoryId).orElse(null));
        model.addAttribute("purchases", purchases);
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
        model.addAttribute("pageTitle", "商家模型额度详情");
        return "admin/quota-model-detail";
    }

    // ─── 采购管理 ───
    @GetMapping("/purchases")
    public String purchaseList(@RequestParam(required = false) String type, Model model) {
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
            item.put("modelAmount", "TRYON".equals(p.getQuotaType()) ? (p.getTryonAmount() + "次") : (p.getModelAmount() + " Token"));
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
        model.addAttribute("pageTitle", "额度消耗报表");
        return "admin/quota-report";
    }
}
