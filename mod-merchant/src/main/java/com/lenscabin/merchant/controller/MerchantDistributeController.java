package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Distribute;
import com.lenscabin.common.repository.DistributeRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 分发管理 */
@Controller
@RequestMapping("/merchant/distributes")
public class MerchantDistributeController {

    private final DistributeRepository distributeRepo;

    public MerchantDistributeController(DistributeRepository distributeRepo) {
        this.distributeRepo = distributeRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Distribute> distributes = storeId != null ? distributeRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("distributes", distributes);
        model.addAttribute("pageTitle", "分发管理");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量分发渠道，不受页面筛选影响
        long active = distributes.stream().filter(d -> "ACTIVE".equals(d.getStatus())).count();
        long disabled = distributes.size() - active;
        long staffChannels = distributes.stream().filter(d -> "STAFF".equals(d.getDistributeType())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("渠道总数", distributes.size()),
                ListStats.stat("生效中", active, "ok"),
                ListStats.stat("已停用", disabled, "warn"),
                ListStats.stat("导购渠道", staffChannels, "accent")
        ));
        return "distributes";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String channelName,
                       @RequestParam(required = false) String channelUrl,
                       @RequestParam(defaultValue = "CHANNEL") String distributeType,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Distribute d = id != null ? distributeRepo.findById(id).orElse(new Distribute()) : new Distribute();
        d.setStoreId(storeId);
        d.setChannelName(channelName);
        d.setChannelUrl(channelUrl);
        d.setDistributeType(distributeType);
        distributeRepo.save(d);
        ra.addFlashAttribute("success", "分发渠道已保存：" + channelName);
        return "redirect:/merchant/distributes";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        distributeRepo.findById(id).ifPresent(d -> {
            d.setStatus("ACTIVE".equals(d.getStatus()) ? "DISABLED" : "ACTIVE");
            distributeRepo.save(d);
        });
        ra.addFlashAttribute("success", "渠道状态已切换");
        return "redirect:/merchant/distributes";
    }
}
