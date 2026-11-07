package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.dto.fission.FissionMemberDetail;
import com.lenscabin.merchant.dto.fission.FissionMemberListItem;
import com.lenscabin.merchant.service.FissionMemberService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 门店后台 — 知遇会员·入会会员收益明细（预览 zySheet 的真实化版本） */
@Controller
@RequestMapping("/merchant/fission/members")
public class MerchantFissionMemberController {

    private final FissionMemberService service;

    public MerchantFissionMemberController(FissionMemberService service) {
        this.service = service;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String keyword, Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FissionMemberListItem> members = service.list(storeId, keyword);
        model.addAttribute("members", members);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "入会会员（知遇会员）");
        return "fission-members";
    }

    @GetMapping("/{id}")
    @ResponseBody
    public FissionMemberDetail detail(@PathVariable Long id) {
        return service.detail(id);
    }
}
