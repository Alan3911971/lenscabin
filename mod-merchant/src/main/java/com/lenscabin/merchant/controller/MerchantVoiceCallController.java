package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.VoiceCallTask;
import com.lenscabin.common.repository.VoiceCallTaskRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 外呼管理 */
@Controller
@RequestMapping("/merchant/voice-calls")
public class MerchantVoiceCallController {

    private final VoiceCallTaskRepository voiceRepo;

    public MerchantVoiceCallController(VoiceCallTaskRepository voiceRepo) {
        this.voiceRepo = voiceRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<VoiceCallTask> calls = storeId != null ? voiceRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("calls", calls);
        // 指标卡统计口径：本店全量外呼任务
        long pending = calls.stream().filter(v -> v.getStatus() == null || "PENDING".equals(v.getStatus())
                || "QUEUED".equals(v.getStatus())).count();
        long ringing = calls.stream().filter(v -> "RINGING".equals(v.getStatus())).count();
        long success = calls.stream().filter(v -> "SUCCESS".equals(v.getStatus())).count();
        long failed = calls.stream().filter(v -> "FAILED".equals(v.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("外呼任务总数", calls.size()),
                ListStats.stat("待处理", pending, "warn"),
                ListStats.stat("呼叫中", ringing, "accent"),
                ListStats.stat("呼叫成功", success, "ok"),
                ListStats.stat("呼叫失败", failed, "danger")
        ));
        model.addAttribute("pageTitle", "外呼管理");
        return "voice-calls";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String phone,
                       @RequestParam(defaultValue = "回访") String scene,
                       @RequestParam(required = false) String orderNo,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        VoiceCallTask v = id != null ? voiceRepo.findById(id).orElse(new VoiceCallTask()) : new VoiceCallTask();
        v.setStoreId(storeId);
        v.setPhone(phone);
        v.setScene(scene);
        v.setOrderNo(orderNo);
        if (v.getStatus() == null) v.setStatus("PENDING");
        voiceRepo.save(v);
        ra.addFlashAttribute("success", "外呼任务已创建：" + phone);
        return "redirect:/merchant/voice-calls";
    }
}
