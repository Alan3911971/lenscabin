package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/** 门店后台 — 试戴会话管理 */
@Controller
@RequestMapping("/merchant/tryon-sessions")
public class MerchantTryonSessionController {

    private final TryonRecordRepository recordRepo;
    private final StoreMemberRepository memberRepo;

    public MerchantTryonSessionController(TryonRecordRepository recordRepo, StoreMemberRepository memberRepo) {
        this.recordRepo = recordRepo;
        this.memberRepo = memberRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String source,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String deviceSn,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<TryonRecord> records;
        if (storeId != null) {
            records = new ArrayList<>(recordRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
            // 兼容 web 试戴（store_id 为空）的记录，归当前门店展示
            records.addAll(recordRepo.findAll().stream()
                    .filter(r -> r.getStoreId() == null)
                    .sorted(Comparator.comparing(TryonRecord::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList());
        } else {
            records = List.of();
        }

        // 会话类型筛选
        if (source != null && !source.isBlank()) {
            final String src = source;
            records = records.stream().filter(r -> src.equalsIgnoreCase(r.getSource())).collect(Collectors.toList());
        }
        // 设备编号筛选
        if (deviceSn != null && !deviceSn.isBlank()) {
            String sn = deviceSn.trim();
            records = records.stream().filter(r -> r.getDeviceSn() != null && r.getDeviceSn().contains(sn)).collect(Collectors.toList());
        }

        // 会员信息映射（record.customer_id=登录userId，按 StoreMember.user_id 关联）
        List<Long> customerIds = records.stream().map(TryonRecord::getCustomerId).filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, StoreMember> memberMap = new HashMap<>();
        for (Long cid : customerIds) {
            memberRepo.findByUserId(cid).stream().findFirst().ifPresent(m -> memberMap.put(cid, m));
        }

        model.addAttribute("records", records);
        model.addAttribute("memberMap", memberMap);
        model.addAttribute("currentSource", source);
        model.addAttribute("deviceSn", deviceSn);
        model.addAttribute("pageTitle", "试戴会话管理");
        return "tryon-sessions";
    }
}
