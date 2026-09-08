package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.GroupBuyOrder;
import com.lenscabin.common.repository.GroupBuyOrderRepository;
import com.lenscabin.common.repository.GroupBuyRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 门店后台 — 拼团管理（拼团活动 + 拼团订单）
 */
@Controller
@RequestMapping("/admin/store/promotion/group-manage")
public class StoreGroupManageController {

    private final GroupBuyRepository groupBuyRepo;
    private final GroupBuyOrderRepository groupBuyOrderRepo;

    public StoreGroupManageController(GroupBuyRepository groupBuyRepo,
                                      GroupBuyOrderRepository groupBuyOrderRepo) {
        this.groupBuyRepo = groupBuyRepo;
        this.groupBuyOrderRepo = groupBuyOrderRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        model.addAttribute("groups", groupBuyRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        List<GroupBuyOrder> groupOrders = groupBuyOrderRepo.findAll().stream()
                .filter(o -> storeId != null && storeId.equals(o.getStoreId()))
                .collect(Collectors.toList());
        model.addAttribute("groupOrders", groupOrders);
        model.addAttribute("pageTitle", "拼团管理");
        return "admin/store/group-manage/list";
    }
}
