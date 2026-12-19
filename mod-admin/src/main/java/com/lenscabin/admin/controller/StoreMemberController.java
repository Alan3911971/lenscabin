package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreFollowup;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreFollowupRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 门店会员管理 Controller
 * 路径: /admin/store/members
 * 会员列表(搜索/等级徽章/累计消费/最后配镜) + 详情(消费记录+回访) + 新增编辑
 */
@Controller
@RequestMapping("/admin/store/members")
public class StoreMemberController {

    private final StoreMemberRepository memberRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final StoreFollowupRepository followupRepo;

    public StoreMemberController(StoreMemberRepository memberRepo,
                                 SpectacleOrderRepository spectacleOrderRepo,
                                 StoreFollowupRepository followupRepo) {
        this.memberRepo = memberRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.followupRepo = followupRepo;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    // ==================== 会员列表 ====================

    @GetMapping
    public String list(@RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String level,
                       Model model) {
        Long storeId = currentStoreId();

        Specification<StoreMember> spec = (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("storeId"), storeId));
            if (keyword != null && !keyword.trim().isEmpty()) {
                String like = "%" + keyword.trim() + "%";
                // MEMBER-NAME-003：name 只存真名，按昵称搜索也得命中，否则清完历史脏数据就搜不到人
                ps.add(cb.or(cb.like(root.get("name"), like),
                        cb.like(root.get("phone"), like),
                        cb.like(root.get("wechatNickname"), like)));
            }
            if (level != null && !level.isEmpty()) {
                ps.add(cb.equal(root.get("memberLevel"), level));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };

        List<StoreMember> members = memberRepo.findAll(spec);

        // 累计消费 + 最后配镜日期(从配镜单聚合)
        List<MemberRow> rows = new ArrayList<>();
        for (StoreMember m : members) {
            List<SpectacleOrder> orders = spectacleOrderRepo.findByMemberIdOrderByCreatedAtDesc(m.getId());
            BigDecimal total = orders.stream()
                    .filter(o -> !"REFUNDED".equals(o.getStatus()))
                    .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            MemberRow row = new MemberRow();
            row.member = m;
            row.totalSpend = total;
            row.orderCount = orders.size();
            row.lastOrder = orders.isEmpty() ? null : orders.get(0);
            rows.add(row);
        }

        model.addAttribute("rows", rows);
        model.addAttribute("keyword", keyword);
        model.addAttribute("level", level);
        model.addAttribute("totalCount", rows.size());

        // 指标卡口径：全店会员全量数据（不受关键字 / 等级筛选影响）
        List<StoreMember> allMembers = memberRepo.findByStoreId(storeId);
        int goldPlus = 0, silver = 0;
        for (StoreMember m : allMembers) {
            String lv = m.getMemberLevel();
            if ("GOLD".equals(lv) || "PLATINUM".equals(lv) || "DIAMOND".equals(lv)) goldPlus++;
            else if ("SILVER".equals(lv)) silver++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("会员总数", allMembers.size(), "accent"),
                ListStats.stat("黄金及以上", goldPlus, "warn"),
                ListStats.stat("白银会员", silver),
                ListStats.stat("普通会员", allMembers.size() - goldPlus - silver)
        ));

        model.addAttribute("pageTitle", "会员管理");
        return "admin/store/members/list";
    }

    // ==================== 会员详情(消费记录 + 回访) ====================

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Long storeId = currentStoreId();
        StoreMember member = memberRepo.findById(id).orElse(null);
        if (member == null || !Objects.equals(member.getStoreId(), storeId)) {
            return "redirect:/admin/store/members";
        }

        List<SpectacleOrder> orders = spectacleOrderRepo.findByMemberIdOrderByCreatedAtDesc(id);
        List<StoreFollowup> allFollowups = followupRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        String phone = member.getPhone();
        List<StoreFollowup> followups = new ArrayList<>();
        for (StoreFollowup f : allFollowups) {
            // 自动生成的回访按 memberId 精确关联; 手写回访(memberId 为空)按手机号兜底
            if (Objects.equals(f.getMemberId(), id)
                    || (f.getMemberId() == null && phone != null && phone.equals(f.getCustomerPhone()))) {
                followups.add(f);
            }
        }

        BigDecimal total = orders.stream()
                .filter(o -> !"REFUNDED".equals(o.getStatus()))
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("member", member);
        model.addAttribute("memberDisplayName", MemberNames.of(member));
        model.addAttribute("memberNameSource", MemberNames.source(member));
        model.addAttribute("orders", orders);
        model.addAttribute("followups", followups);
        model.addAttribute("totalSpend", total);
        model.addAttribute("orderCount", orders.size());
        model.addAttribute("pageTitle", "会员详情");
        return "admin/store/members/detail";
    }

    // ==================== 新增 / 编辑 ====================

    @GetMapping("/create")
    public String create(Model model) {
        model.addAttribute("member", new StoreMember());
        model.addAttribute("pageTitle", "新建会员");
        return "admin/store/members/form";
    }

    @GetMapping("/edit/{id}")
    public String edit(@PathVariable Long id, Model model) {
        Long storeId = currentStoreId();
        StoreMember member = memberRepo.findById(id).orElse(null);
        if (member == null || !Objects.equals(member.getStoreId(), storeId)) {
            return "redirect:/admin/store/members";
        }
        model.addAttribute("member", member);
        model.addAttribute("pageTitle", "编辑会员");
        return "admin/store/members/form";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam String phone,
                       @RequestParam(required = false) String gender,
                       @RequestParam(required = false) String memberLevel,
                       @RequestParam(required = false) String tags,
                       @RequestParam(defaultValue = "ACTIVE") String status,
                       RedirectAttributes ra) {
        Long storeId = currentStoreId();

        StoreMember m;
        if (id != null && id > 0) {
            m = memberRepo.findById(id).orElse(null);
            if (m == null || !Objects.equals(m.getStoreId(), storeId)) {
                ra.addFlashAttribute("error", "会员不存在或无权操作");
                return "redirect:/admin/store/members";
            }
        } else {
            m = new StoreMember();
            m.setStoreId(storeId);
            // 手机号唯一校验(同门店)
            if (memberRepo.findByStoreIdAndPhone(storeId, phone.trim()).isPresent()) {
                ra.addFlashAttribute("error", "该手机号已注册会员");
                return "redirect:/admin/store/members/create";
            }
        }

        m.setName(name.trim());
        m.setPhone(phone.trim());
        m.setGender(gender);
        m.setMemberLevel(memberLevel != null && !memberLevel.isEmpty() ? memberLevel : "NORMAL");
        m.setTags(tags);
        m.setStatus(status);
        memberRepo.save(m);

        ra.addFlashAttribute("success", "会员保存成功");
        return "redirect:/admin/store/members";
    }

    @PostMapping("/level/{id}")
    public String updateLevel(@PathVariable Long id,
                              @RequestParam String memberLevel,
                              RedirectAttributes ra) {
        Long storeId = currentStoreId();
        StoreMember m = memberRepo.findById(id).orElse(null);
        if (m == null || !Objects.equals(m.getStoreId(), storeId)) {
            ra.addFlashAttribute("error", "会员不存在或无权操作");
            return "redirect:/admin/store/members";
        }
        m.setMemberLevel("DIAMOND".equalsIgnoreCase(memberLevel) ? "PLATINUM" : memberLevel);
        memberRepo.save(m);
        ra.addFlashAttribute("success", "等级已更新");
        return "redirect:/admin/store/members/" + id;
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = currentStoreId();
        StoreMember m = memberRepo.findById(id).orElse(null);
        if (m == null || !Objects.equals(m.getStoreId(), storeId)) {
            ra.addFlashAttribute("error", "会员不存在或无权操作");
            return "redirect:/admin/store/members";
        }
        memberRepo.deleteById(id);
        ra.addFlashAttribute("success", "会员已删除");
        return "redirect:/admin/store/members";
    }

    /** 列表行 DTO: 会员 + 聚合消费信息 */
    public static class MemberRow {
        public StoreMember member;
        public BigDecimal totalSpend = BigDecimal.ZERO;
        public int orderCount;
        public SpectacleOrder lastOrder;

        public StoreMember getMember() { return member; }
        public BigDecimal getTotalSpend() { return totalSpend; }
        public int getOrderCount() { return orderCount; }
        public SpectacleOrder getLastOrder() { return lastOrder; }

        /** MEMBER-NAME-003：四级降级显示名（真名→昵称→尾号→未命名顾客），name 为空时不再显示空白 */
        public String getDisplayName() { return MemberNames.of(member); }
        /** REAL / WECHAT / PHONE / NONE，模板据此区分真名与昵称 */
        public String getNameSource() { return MemberNames.source(member); }
    }
}
