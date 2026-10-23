package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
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
        model.addAttribute("pageTitle", (store != null ? store.getStoreName() : "门店") + " - 额度明细");
        return "admin/store-quota-detail";
    }
}