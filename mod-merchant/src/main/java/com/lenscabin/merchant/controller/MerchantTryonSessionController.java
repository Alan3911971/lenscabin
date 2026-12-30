package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.time.LocalDateTime;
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
                       @RequestParam(required = false, defaultValue = "1") int page,
                       @RequestParam(required = false, defaultValue = "10") int size,
                       Model model) {
        // ---- 2026-11-09 改真分页 ----
        // 原来两条查询：本店全部试戴记录（findByStoreIdOrderByCreatedAtDesc）
        // + recordRepo.findAll() 全表扫一遍、只为捞出 store_id 为空的 web 试戴记录，
        // 然后内存 filter + subList。现在合并成一个条件（本店 OR store_id 为空）下推 SQL。
        // 顺带把 memberMap 从「对全量算」改成「只对当前页算」——原来每翻一页都要回查几百个会员。
        final Long sid = MerchantSessionUtils.currentStoreId();
        final String fSource = (source != null && !source.isBlank()) ? source.trim() : null;
        final String fSn = (deviceSn != null && !deviceSn.isBlank()) ? deviceSn.trim() : null;
        final int sz = size <= 0 ? 10 : Math.min(size, 200);
        final int pg = Math.max(1, page);

        Specification<TryonRecord> baseSpec = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            // 本店记录 + 兼容 web 试戴（store_id 为空）的历史记录
            conds.add(cb.or(cb.equal(root.get("storeId"), sid), cb.isNull(root.get("storeId"))));
            if (fSource != null) {
                // 原实现是 equalsIgnoreCase：用 UPPER 比较，与列排序规则无关
                conds.add(cb.equal(cb.upper(root.get("source").as(String.class)), fSource.toUpperCase()));
            }
            if (fSn != null) {
                String like = "%" + fSn.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                conds.add(cb.like(root.get("deviceSn").as(String.class), like, '\\'));
            }
            return cb.and(conds.toArray(new Predicate[0]));
        };

        Page<TryonRecord> result = sid == null
                ? Page.<TryonRecord>empty(PageRequest.of(pg - 1, sz))
                : recordRepo.findAll(baseSpec, PageRequest.of(pg - 1, sz,
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        List<TryonRecord> records = result.getContent();

        // 会员信息映射（record.customer_id=登录userId，按 StoreMember.user_id 关联）—— 只算当前页
        List<Long> customerIds = records.stream().map(TryonRecord::getCustomerId).filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, StoreMember> memberMap = new HashMap<>();
        for (Long cid : customerIds) {
            memberRepo.findByUserId(cid).stream().findFirst().ifPresent(m -> memberMap.put(cid, m));
        }
        // 会员显示名统一走 MemberNames（真名 → 微信昵称 → 手机尾号 → 未命名顾客），
        // 与会员数据/线下开单页一致；生产 lc_store_member.name 大量为空，直接取 name 会显示空白。
        Map<Long, String> memberNameMap = new HashMap<>();
        Map<Long, String> memberPhoneMap = new HashMap<>();
        memberMap.forEach((cid, m) -> {
            memberNameMap.put(cid, MemberNames.of(m));
            memberPhoneMap.put(cid, m.getPhone() == null ? "" : m.getPhone().trim());
        });

        // 试戴会话统计（口径与列表一致：都在 source/deviceSn 筛选范围内算）
        // 2026-11-09：原来是在已过滤的内存 list 上 stream().filter().count()，
        // 分页后拿不到全量，改为在当前条件之上叠加时间/字段条件做 count 查询。
        long totalTryon = result.getTotalElements();
        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime weekStart = todayStart.minusDays(todayStart.getDayOfWeek().getValue() - 1);
        LocalDateTime monthStart = todayStart.withDayOfMonth(1);

        long todayTryon = 0, weekTryon = 0, monthTryon = 0, withMember = 0, deviceTryon = 0;
        if (sid != null) {
            todayTryon = recordRepo.count((root, q, cb) -> cb.and(
                    baseSpec.toPredicate(root, q, cb),
                    cb.greaterThanOrEqualTo(root.get("createdAt").as(LocalDateTime.class), todayStart)));
            weekTryon = recordRepo.count((root, q, cb) -> cb.and(
                    baseSpec.toPredicate(root, q, cb),
                    cb.greaterThanOrEqualTo(root.get("createdAt").as(LocalDateTime.class), weekStart)));
            monthTryon = recordRepo.count((root, q, cb) -> cb.and(
                    baseSpec.toPredicate(root, q, cb),
                    cb.greaterThanOrEqualTo(root.get("createdAt").as(LocalDateTime.class), monthStart)));
            withMember = recordRepo.count((root, q, cb) -> cb.and(
                    baseSpec.toPredicate(root, q, cb),
                    cb.isNotNull(root.get("customerId"))));
            deviceTryon = recordRepo.count((root, q, cb) -> cb.and(
                    baseSpec.toPredicate(root, q, cb),
                    cb.isNotNull(root.get("deviceSn")),
                    cb.notEqual(root.get("deviceSn").as(String.class), "")));
        }

        model.addAttribute("records", records);
        model.addAttribute("total", totalTryon);
        model.addAttribute("page", pg);
        model.addAttribute("size", sz);
        model.addAttribute("totalPages", result.getTotalPages());
        model.addAttribute("memberMap", memberMap);
        model.addAttribute("memberNameMap", memberNameMap);
        model.addAttribute("memberPhoneMap", memberPhoneMap);
        model.addAttribute("currentSource", source);
        model.addAttribute("deviceSn", deviceSn);
        model.addAttribute("totalTryon", totalTryon);
        model.addAttribute("todayTryon", todayTryon);
        model.addAttribute("weekTryon", weekTryon);
        model.addAttribute("monthTryon", monthTryon);
        model.addAttribute("withMember", withMember);
        model.addAttribute("deviceTryon", deviceTryon);
        model.addAttribute("pageTitle", "试戴会话管理");
        return "tryon-sessions";
    }
}
