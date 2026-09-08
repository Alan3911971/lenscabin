package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;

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