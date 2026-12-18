package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店额度管理 Controller（改造自原余额管理）
 * 展示门店的火山图生图额度 + 模型API额度 + 消耗流水
 */
@Controller
@RequestMapping("/admin/balance")
public class AdminBalanceController {

    private final StoreQuotaTryonRepository tryonRepo;
    private final StoreQuotaModelRepository modelRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final StoreRepository storeRepository;

    public AdminBalanceController(StoreQuotaTryonRepository tryonRepo,
                                  StoreQuotaModelRepository modelRepo,
                                  QuotaConsumptionRepository consumptionRepo,
                                  StoreRepository storeRepository) {
        this.tryonRepo = tryonRepo;
        this.modelRepo = modelRepo;
        this.consumptionRepo = consumptionRepo;
        this.storeRepository = storeRepository;
    }

    @GetMapping
    public String list(Model model) {
        List<Store> stores = storeRepository.findAll();
        model.addAttribute("stores", stores);

        List<StoreQuotaTryon> tryonQuotas = tryonRepo.findAll();
        List<StoreQuotaModel> modelQuotas = modelRepo.findAll();
        model.addAttribute("tryonQuotas", tryonQuotas);
        model.addAttribute("modelQuotas", modelQuotas);
        // 2026-10-23：模板原写法 ${tryonQuotas.?[storeId == s.id].iterator().next().balance} 有两处必炸：
        // ① SpEL 选择体 .?[...] 内引用外层 th:each 变量 s 会抛 EL1008E（选择体里只认 #this）；
        // ② 空集合上 .iterator().next() 抛 NoSuchElementException。
        // 改为控制器预算 storeId → 额度对象 的 Map，模板用 Map[key] + 安全导航取值。
        Map<Long, StoreQuotaTryon> tryonQuotaMap = new LinkedHashMap<>();
        for (StoreQuotaTryon t : tryonQuotas) {
            if (t.getStoreId() != null) tryonQuotaMap.put(t.getStoreId(), t);
        }
        Map<Long, StoreQuotaModel> modelQuotaMap = new LinkedHashMap<>();
        for (StoreQuotaModel m : modelQuotas) {
            if (m.getStoreId() != null) modelQuotaMap.put(m.getStoreId(), m);
        }
        model.addAttribute("tryonQuotaMap", tryonQuotaMap);
        model.addAttribute("modelQuotaMap", modelQuotaMap);
        // 指标卡：口径为全部门店额度汇总（不受下方列表分页/展示影响）
        long tryonBalanceSum = 0L;
        long tryonConsumedSum = 0L;
        long modelBalanceSum = 0L;
        long modelConsumedSum = 0L;
        for (StoreQuotaTryon t : tryonQuotas) {
            tryonBalanceSum += t.getBalance() == null ? 0 : t.getBalance();
            tryonConsumedSum += t.getTotalConsumed() == null ? 0 : t.getTotalConsumed();
        }
        for (StoreQuotaModel m : modelQuotas) {
            modelBalanceSum += m.getBalance() == null ? 0L : m.getBalance();
            modelConsumedSum += m.getTotalConsumed() == null ? 0L : m.getTotalConsumed();
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("门店总数", stores.size()),
                ListStats.stat("AI试戴剩余合计", tryonBalanceSum, "ok"),
                ListStats.stat("AI试戴已消耗合计", tryonConsumedSum, "warn"),
                ListStats.stat("模型剩余合计", modelBalanceSum, "accent"),
                ListStats.stat("模型已消耗合计", modelConsumedSum, "danger")
        ));
        model.addAttribute("pageTitle", "门店额度管理");
        return "admin/store-quota";
    }

    @GetMapping("/detail/{storeId}")
    public String storeDetail(@PathVariable Long storeId, Model model) {
        Store store = storeRepository.findById(storeId).orElse(null);
        StoreQuotaTryon tryon = tryonRepo.findByStoreId(storeId).orElse(new StoreQuotaTryon());
        StoreQuotaModel quotaModel = modelRepo.findByStoreId(storeId).orElse(new StoreQuotaModel());
        List<QuotaConsumption> logs = consumptionRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

        model.addAttribute("store", store);
        model.addAttribute("tryon", tryon);
        model.addAttribute("quotaModel", quotaModel);
        model.addAttribute("logs", logs);
        // 指标卡：口径为该门店全量额度与消耗流水（替换原 4 张非标准 KPI 卡）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("AI试戴剩余", tryon.getBalance() == null ? 0 : tryon.getBalance(), "ok"),
                ListStats.stat("AI试戴累计消耗", tryon.getTotalConsumed() == null ? 0 : tryon.getTotalConsumed(), "warn"),
                ListStats.stat("模型剩余", quotaModel.getBalance() == null ? 0L : quotaModel.getBalance(), "accent"),
                ListStats.stat("模型累计消耗", quotaModel.getTotalConsumed() == null ? 0L : quotaModel.getTotalConsumed(), "danger"),
                ListStats.stat("消耗流水", logs.size())
        ));
        model.addAttribute("pageTitle", (store != null ? store.getStoreName() : "门店") + " - 额度明细");
        return "admin/store-quota-detail";
    }
}