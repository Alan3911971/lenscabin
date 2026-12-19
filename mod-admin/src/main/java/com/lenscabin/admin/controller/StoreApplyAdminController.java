package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.StoreOpenService;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Optional;

/**
 * 开店申请管理（SaaS 后台总览）。
 *
 * 流程（2026-12-16 更新）：
 * 1. 顾客在小程序提交姓名+手机号（前置条件：已知遇会员）；
 * 2. **知遇会员免审批** —— API 侧当场建店（StoreOpenService），本后台只做总览与异常补录；
 * 3. 后台这条记录点「开通」用于补录/重试，同样走 StoreOpenService，两处逻辑唯一。
 *
 * 2026-12-16：建店逻辑从本 Controller 下沉到 mod-saas-core 的 StoreOpenService，
 * 因为 mod-site-api 也要用它（小程序端提交即建档），而 mod-site-api 不能依赖 mod-admin。
 */
@Controller
@RequestMapping("/admin/store/apply")
public class StoreApplyAdminController {

    private final StoreApplyRepository applyRepo;
    private final StoreOpenService storeOpenService;

    public StoreApplyAdminController(StoreApplyRepository applyRepo,
                                     StoreOpenService storeOpenService) {
        this.applyRepo = applyRepo;
        this.storeOpenService = storeOpenService;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String status, Model model) {
        List<StoreApply> list = status == null || status.isEmpty()
                ? applyRepo.findAllByOrderByCreatedAtDesc()
                : applyRepo.findByStatusOrderByCreatedAtDesc(status);

        model.addAttribute("pageTitle", "开店申请");
        model.addAttribute("list", list);
        model.addAttribute("filterStatus", status);
        long pendingCount = applyRepo.countByStatus("PENDING");
        long openedCount = applyRepo.countByStatus("OPENED");
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("openedCount", openedCount);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("待开通", pendingCount, "warn"),
                ListStats.stat("已开通", openedCount, "ok"),
                ListStats.stat("申请总数", pendingCount + openedCount, "accent")
        ));
        return "admin/store/apply-list";
    }

    /** 一键开通：委托 StoreOpenService（与小程序端提交即建档走同一份逻辑） */
    @PostMapping("/{id}/open")
    public String open(@PathVariable Long id, RedirectAttributes ra) {
        Optional<StoreApply> opt = applyRepo.findById(id);
        if (opt.isEmpty()) {
            ra.addFlashAttribute("error", "申请记录不存在");
            return "redirect:/admin/store/apply";
        }
        StoreApply apply = opt.get();
        try {
            StoreOpenService.OpenResult r = storeOpenService.open(apply);
            if (!r.opened) {
                ra.addFlashAttribute("error", r.message);
                return "redirect:/admin/store/apply";
            }
            ra.addFlashAttribute("success", r.message
                    + "。登录密码已生成，见下表「初始密码」列，由专属管家人工发给店主"
                    + (r.qrcodeUrl == null ? "（工厂店码未生成，可稍后重试）" : ""));
        } catch (Exception e) {
            ra.addFlashAttribute("error", "开通失败：" + shortMsg(e));
        }
        return "redirect:/admin/store/apply";
    }

    /** 补生成工厂店码 */
    @PostMapping("/{id}/qrcode")
    public String rebuildQrcode(@PathVariable Long id, RedirectAttributes ra) {
        Optional<StoreApply> opt = applyRepo.findById(id);
        if (opt.isEmpty()) {
            ra.addFlashAttribute("error", "申请记录不存在");
            return "redirect:/admin/store/apply";
        }
        StoreApply apply = opt.get();
        try {
            storeOpenService.rebuildQrcode(apply);
            ra.addFlashAttribute("success", "工厂店码已生成");
        } catch (Exception e) {
            ra.addFlashAttribute("error", "工厂店码生成失败：" + shortMsg(e));
        }
        return "redirect:/admin/store/apply";
    }

    /** 删除记录（未开通的无效申请） */
    @PostMapping("/{id}/delete")
    @Transactional
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Optional<StoreApply> opt = applyRepo.findById(id);
        if (opt.isEmpty()) {
            ra.addFlashAttribute("error", "记录不存在");
            return "redirect:/admin/store/apply";
        }
        StoreApply apply = opt.get();
        if ("OPENED".equals(apply.getStatus())) {
            ra.addFlashAttribute("error", "已开通的记录不能删除（门店已建）");
            return "redirect:/admin/store/apply";
        }
        applyRepo.delete(apply);
        ra.addFlashAttribute("success", "已删除申请记录");
        return "redirect:/admin/store/apply";
    }


    private String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) {
            return e.getClass().getSimpleName();
        }
        return m.length() > 160 ? m.substring(0, 160) : m;
    }
}
