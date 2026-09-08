package com.lenscabin.site.controller;

import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import java.util.*;
import java.util.stream.Collectors;

/**
 * MEMBER-CENTER-FE-005 v2: 会员中心 4 大新模块页面路由 (C 端)
 * 处方 / 积分 / 卡券 / 售后 — 页面由 Thymeleaf 渲染,
 * 页面内 JS 调用 mod-site-api 的 /api/v1/* REST 接口 (BE-004 契约)。
 *
 * memberId 解析: 当前登录 SiteUser.userId -> lc_store_member.user_id (MEMBER-FULL-001 打通字段)
 * 若未找到关联门店会员, 页面 JS 将以空态展示并提示绑定/到店建档。
 *
 * @author codex-d1
 * @since 2026-08-17
 */
@Controller
@RequestMapping("/member-center")
public class MemberCenterPageController {

    private final StoreMemberRepository storeMemberRepository;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final PaymentRecordRepository paymentRepo;
    private final TryonRecordRepository tryonRepo;

    public MemberCenterPageController(StoreMemberRepository storeMemberRepository,
                                     SpectacleOrderRepository spectacleOrderRepo,
                                     PaymentRecordRepository paymentRepo,
                                     TryonRecordRepository tryonRepo) {
        this.storeMemberRepository = storeMemberRepository;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.paymentRepo = paymentRepo;
        this.tryonRepo = tryonRepo;
    }

    private UserSession getCurrentUser(HttpSession session) {
        return AuthController.getCurrentUser(session);
    }

    /** 当前用户 -> 门店会员 memberId (按当前站点) */
    private Long resolveMemberId(HttpSession session) {
        UserSession user = getCurrentUser(session);
        if (user == null) return null;
        Long siteId = TenantFilter.getCurrentSiteId();
        if (siteId == null) return null;
        var opt = storeMemberRepository.findByStoreIdAndUserId(siteId, user.getUserId());
        return opt.map(StoreMember::getId).orElse(null);
    }

    /** 我的处方 */
    @GetMapping("/prescriptions")
    public String prescriptions(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("memberId", resolveMemberId(session));
        model.addAttribute("phone", user.getPhone());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-prescriptions";
    }

    /** 我的积分 */
    @GetMapping("/points")
    public String points(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("memberId", resolveMemberId(session));
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-points";
    }

    /** 我的卡券 */
    @GetMapping("/coupons")
    public String coupons(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("memberId", resolveMemberId(session));
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-coupons";
    }

    /** 售后服务 */
    @GetMapping("/aftersale")
    public String aftersale(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("memberId", resolveMemberId(session));
        model.addAttribute("phone", user.getPhone());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-aftersale";
    }

    /**
     * WALLET-FE-003 (codex-d1, 2026-08-19): 我的钱包入口页面
     * 调用契约: GET /api/v1/saas/wallet/list?memberId= -> 按商家分组钱包
     *          GET /api/v1/saas/wallet/balance?memberId=&storeId= -> 单商家余额
     *          POST /api/v1/saas/wallet/pay -> 消费扣减 (刷新演示)
     *          GET /api/v1/saas/wallet/transactions?memberId=&storeId= -> 流水
     */
    @GetMapping("/wallet")
    public String wallet(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("memberId", resolveMemberId(session));
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-wallet";
    }

    /**
     * 我的缴费记录: 收款退款流水 (2.8 C端)
     * 查当前用户的全部订单关联支付记录
     */
    @GetMapping("/payments")
    public String payments(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        Long siteId = TenantFilter.getCurrentSiteId();

        // 查当前用户的所有门店会员
        List<StoreMember> members = storeMemberRepository.findByUserId(user.getUserId());
        Set<Long> memberIds = members.stream().map(StoreMember::getId).collect(Collectors.toSet());

        // 查关联订单(通过 memberId 或 consumerPhone)
        List<SpectacleOrder> orders = spectacleOrderRepo.findAll().stream()
                .filter(o -> (o.getMemberId() != null && memberIds.contains(o.getMemberId())) ||
                             (user.getPhone() != null && user.getPhone().equals(o.getConsumerPhone())))
                .collect(Collectors.toList());
        Set<Long> orderIds = orders.stream().map(SpectacleOrder::getId).collect(Collectors.toSet());
        Map<Long, String> orderNoMap = new HashMap<>();
        for (SpectacleOrder o : orders) {
            orderNoMap.put(o.getId(), o.getOrderNo());
        }

        // 查支付记录
        List<PaymentRecord> payments = paymentRepo.findAll().stream()
                .filter(p -> orderIds.contains(p.getOrderId()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .collect(Collectors.toList());

        model.addAttribute("payments", payments);
        model.addAttribute("orderNoMap", orderNoMap);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-payments";
    }

    /**
     * 我的试戴记录: 线上试戴 / AI试戴机试戴 (2.8 C端)
     * 不展示原始面部底层采集参数(保护隐私)
     */
    @GetMapping("/tryon-records")
    public String tryonRecords(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";

        // 查当前用户关联的门店会员
        List<StoreMember> members = storeMemberRepository.findByUserId(user.getUserId());
        Set<Long> memberUserIds = new HashSet<>();
        memberUserIds.add(user.getUserId());
        for (StoreMember m : members) {
            if (m.getUserId() != null) memberUserIds.add(m.getUserId());
        }

        // 查试戴记录(按 customerId = userId 关联)
        List<TryonRecord> records = new ArrayList<>();
        for (Long uid : memberUserIds) {
            records.addAll(tryonRepo.findByCustomerIdOrderByCreatedAtDesc(uid));
        }
        records.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));

        model.addAttribute("tryonRecords", records);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/member-tryon-records";
    }
}
