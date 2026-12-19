package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.util.ListStats;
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
        // 使用findAll获取所有记录，然后在内存中过滤storeId，确保数据正确返回
        List<TryonRecord> allRecords = recordRepo.findAll();
        List<TryonRecord> records = storeId != null
                ? allRecords.stream().filter(r -> storeId.equals(r.getStoreId())).toList()
                : allRecords;
        long total = records.size();
        long device = records.stream().filter(r -> "DEVICE".equalsIgnoreCase(r.getSource())).count();
        long online = records.stream().filter(r -> "ONLINE".equalsIgnoreCase(r.getSource())).count();
        long pc = records.stream().filter(r -> "PC".equalsIgnoreCase(r.getSource())).count();
        long mobile = records.stream().filter(r -> "MOBILE".equalsIgnoreCase(r.getSource())).count();
        long kiosk = records.stream().filter(r -> "KIOSK".equalsIgnoreCase(r.getSource())).count();
        long other = total - device - online - pc - mobile - kiosk;
        long withSnapshot = records.stream().filter(r -> r.getSnapshotUrl() != null || r.getResultImage() != null).count();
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
        model.addAttribute("pc", pc);
        model.addAttribute("mobile", mobile);
        model.addAttribute("kiosk", kiosk);
        model.addAttribute("other", other);
        model.addAttribute("withSnapshot", withSnapshot);
        model.addAttribute("byGuide", byGuide);
        // 指标卡：口径为全部试戴记录（与下方按导购汇总同源）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总试戴次数", total, "accent"),
                ListStats.stat("试戴机", device),
                ListStats.stat("线上", online),
                ListStats.stat("PC端", pc),
                ListStats.stat("移动端", mobile, "warn"),
                ListStats.stat("带结果图", withSnapshot, "ok")
        ));
        model.addAttribute("pageTitle", "试戴记录统计");
        return "tryon-stats";
    }
}
