package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 门店后台 — 试戴记录统计 */
@Controller
@RequestMapping("/merchant/tryon-stats")
public class MerchantTryonStatsController {

    private final TryonRecordRepository recordRepo;

    public MerchantTryonStatsController(TryonRecordRepository recordRepo) {
        this.recordRepo = recordRepo;
    }

    @GetMapping({"", "/"})
    public String stats(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<TryonRecord> records = storeId != null
                ? recordRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        long total = records.size();
        long device = records.stream().filter(r -> "DEVICE".equalsIgnoreCase(r.getSource())).count();
        long online = records.stream().filter(r -> "ONLINE".equalsIgnoreCase(r.getSource())).count();
        long withSnapshot = records.stream().filter(r -> r.getSnapshotUrl() != null).count();
        // 按导购统计
        Map<Long, Long> byGuide = new LinkedHashMap<>();
        for (TryonRecord r : records) {
            if (r.getGuideId() != null) {
                byGuide.merge(r.getGuideId(), 1L, Long::sum);
            }
        }
        model.addAttribute("total", total);
        model.addAttribute("device", device);
        model.addAttribute("online", online);
        model.addAttribute("withSnapshot", withSnapshot);
        model.addAttribute("byGuide", byGuide);
        model.addAttribute("pageTitle", "试戴记录统计");
        return "tryon-stats";
    }
}
