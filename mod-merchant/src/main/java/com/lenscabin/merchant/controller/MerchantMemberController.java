package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.common.audit.AuditLogger;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 会员管理（2026-10-21 从 MerchantStoreController 拆分，P1 第 3 期）
 *
 * <p>原 1487 行巨类按职责域拆分，本类承接「会员管理」域：
 * 会员列表、导出、会员档案、手动添加会员。类级映射 /merchant 与原巨类一致，
 * 方法路径 /stores/{id}/customers*、/stores/{id}/members/add 保持不变，用户无感知。
 */
@Controller
@RequestMapping("/merchant")
public class MerchantMemberController {

    private final StoreRepository storeRepo;
    private final StoreMemberRepository memberRepo;
    private final TryonRecordRepository tryonRepo;
    private final SpectacleOrderRepository orderRepo;
    private final AddressRepository addressRepo;
    private final CouponRecordRepository couponRecordRepo;
    private final PointsLogRepository pointsLogRepo;

    public MerchantMemberController(StoreRepository storeRepo,
                                    StoreMemberRepository memberRepo,
                                    TryonRecordRepository tryonRepo,
                                    SpectacleOrderRepository orderRepo,
                                    AddressRepository addressRepo,
                                    CouponRecordRepository couponRecordRepo,
                                    PointsLogRepository pointsLogRepo) {
        this.storeRepo = storeRepo;
        this.memberRepo = memberRepo;
        this.tryonRepo = tryonRepo;
        this.orderRepo = orderRepo;
        this.addressRepo = addressRepo;
        this.couponRecordRepo = couponRecordRepo;
        this.pointsLogRepo = pointsLogRepo;
    }

    @GetMapping("/stores/{id}/customers")
    public String storeCustomers(@PathVariable Long id, @RequestParam(required = false) String channel,
                                @RequestParam(required = false) String tryonSource,
                                @RequestParam(required = false, defaultValue = "1") int page,
                                @RequestParam(required = false, defaultValue = "10") int size,
                                Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            String role = MerchantSessionUtils.currentRole();
            if ("FACTORY_ADMIN".equals(role)) return "redirect:/merchant/stores";
            Long sid = MerchantSessionUtils.currentStoreId();
            return sid != null ? "redirect:/merchant/stores/" + sid + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        /* 2026-12-02：母店可查看本厂二级店的会员数据，统一按 MerchantScope 判定 */
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        // 全渠道会员: 从 lc_store_member 读取 (ONLINE/TRYON/MANUAL/OFFLINE)
        /* 2026-12-02 用户口径：会员是总店（母店）的会员，二级店不建自己的会员池。
           所以二级店的「会员数据」= 总店会员中「在本店下过单」的那部分；
           母店（总店）仍看自己门店名下的全量会员。 */
        Long masterId = com.lenscabin.merchant.config.MerchantScope.masterStoreId(storeRepo, store.getFactoryId());
        boolean isMasterView = masterId != null && masterId.equals(id);
        List<StoreMember> members = scopedMembers(store, channel);
        // 批量取试戴次数(按 user_id 关联 lc_tryon_record.customer_id)
        Map<Long, Long> tryonCountMap = new HashMap<>();
        Map<Long, LocalDateTime> lastTryonMap = new HashMap<>();
        Map<Long, String> tryonSourceMap = new HashMap<>();
        Map<Long, String> deviceSnMap = new HashMap<>();
        List<Long> userIds = members.stream().map(StoreMember::getUserId).filter(Objects::nonNull).distinct().toList();
        if (!userIds.isEmpty()) {
            // 库内聚合（2026-11-09）：原来把 membership 对应的试戴记录整实体拉回内存累加。
            // 计数一条 SQL；「最近一次来源/设备」另一条 SQL，同秒按 id 倒序取最新，结果稳定。
            for (Object[] row : tryonRepo.countGroupByCustomerIds(userIds)) {
                Long cid = ((Number) row[0]).longValue();
                tryonCountMap.put(cid, ((Number) row[1]).longValue());
                Object last = row[2];
                if (last instanceof java.time.LocalDateTime ldt) {
                    lastTryonMap.put(cid, ldt);
                } else if (last instanceof java.sql.Timestamp ts) {
                    lastTryonMap.put(cid, ts.toLocalDateTime());
                }
            }
            for (Object[] row : tryonRepo.latestSourceGroupByCustomerIds(userIds)) {
                Long cid = ((Number) row[0]).longValue();
                if (tryonSourceMap.containsKey(cid)) continue;   // 同秒多条时只认 id 最大的那条
                tryonSourceMap.put(cid, (String) row[1]);
                if (row[2] != null) deviceSnMap.put(cid, (String) row[2]);
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StoreMember m : members) {
            Map<String, Object> row = new HashMap<>();
            row.put("memberId", m.getId());
            // MEMBER-NAME-002：真名 → 微信昵称 → 尾号 → 未命名顾客（name 只存商家录入的真名）
            row.put("name", MemberNames.of(m));
            row.put("nameSource", MemberNames.source(m));
            row.put("phone", m.getPhone() != null ? m.getPhone() : "-");
            row.put("channel", m.getChannel() != null ? m.getChannel() : "MANUAL");
            row.put("channelName", channelName(m.getChannel()));
            row.put("tryonCount", tryonCountMap.getOrDefault(m.getUserId(), 0L));
            row.put("lastTryon", lastTryonMap.get(m.getUserId()));
            row.put("tryonSource", tryonSourceMap.get(m.getUserId()));
            row.put("tryonSourceName", tryonSourceName(tryonSourceMap.get(m.getUserId())));
            row.put("deviceSn", deviceSnMap.get(m.getUserId()));
            row.put("userId", m.getUserId());
            row.put("lastVisitAt", m.getLastVisitAt());
            rows.add(row);
        }
        // 试戴来源过滤
        if (tryonSource != null && !tryonSource.isEmpty()) {
            rows = rows.stream().filter(r -> tryonSource.equals(r.get("tryonSource"))).collect(Collectors.toList());
        }

        // 分页
        int total = rows.size();
        int totalPages = (total + size - 1) / size;
        if (totalPages < 1) totalPages = 1;
        if (page < 1) page = 1;
        if (page > totalPages) page = totalPages;
        int fromIndex = (page - 1) * size;
        int toIndex = Math.min(fromIndex + size, total);
        List<Map<String, Object>> pageRows = fromIndex >= total ? List.of() : rows.subList(fromIndex, toIndex);

        // 会员统计数据
        long totalMembers = rows.size();
        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime weekStart = todayStart.minusDays(todayStart.getDayOfWeek().getValue() - 1);
        LocalDateTime monthStart = todayStart.withDayOfMonth(1);

        long todayNew = members.stream().filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(todayStart)).count();
        long weekNew = members.stream().filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(weekStart)).count();
        long monthNew = members.stream().filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(monthStart)).count();
        long totalTryonCount = tryonCountMap.values().stream().mapToLong(Long::longValue).sum();
        long membersWithTryon = tryonCountMap.size();

        model.addAttribute("store", store);
        model.addAttribute("storeName", store.getStoreName());
        model.addAttribute("customerRows", pageRows);
        model.addAttribute("total", total);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("totalMembers", totalMembers);
        model.addAttribute("todayNew", todayNew);
        model.addAttribute("weekNew", weekNew);
        model.addAttribute("monthNew", monthNew);
        model.addAttribute("totalTryonCount", totalTryonCount);
        model.addAttribute("membersWithTryon", membersWithTryon);
        model.addAttribute("selectedChannel", channel);
        model.addAttribute("selectedTryonSource", tryonSource);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(role));
        model.addAttribute("memberScopeNote", isMasterView ? null : "会员档案归属总店，本页只显示在本店消费过的总店会员");
        model.addAttribute("pageTitle", "会员数据 - " + store.getStoreName());
        return "customers";
    }

    /**
     * 导出会员数据 Excel(CSV), 遵循当前全部筛选条件
     */
    @GetMapping("/stores/{id}/customers/export")
    public void exportCustomers(@PathVariable Long id,
                                @RequestParam(required = false) String channel,
                                @RequestParam(required = false) String tryonSource,
                                HttpServletResponse response) throws Exception {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND, "门店不存在");
            return;
        }
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=customers_export.csv");
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("会员姓名,手机号,渠道,试戴来源,试戴次数,最近试戴时间,最后到店时间,用户ID\n");

        // 全渠道会员: 从 lc_store_member 读取
        List<StoreMember> members = scopedMembers(store, channel);
        // 批量取试戴次数
        Map<Long, Long> tryonCountMap = new HashMap<>();
        Map<Long, LocalDateTime> lastTryonMap = new HashMap<>();
        Map<Long, String> tryonSourceMap = new HashMap<>();
        List<Long> userIds = members.stream().map(StoreMember::getUserId).filter(Objects::nonNull).toList();
        if (!userIds.isEmpty()) {
            for (TryonRecord tr : tryonRepo.findByCustomerIdInOrderByCreatedAtDesc(userIds)) {
                tryonCountMap.merge(tr.getCustomerId(), 1L, Long::sum);
                lastTryonMap.putIfAbsent(tr.getCustomerId(), tr.getCreatedAt());
                if (!tryonSourceMap.containsKey(tr.getCustomerId())) {
                    tryonSourceMap.put(tr.getCustomerId(), tr.getSource());
                }
            }
        }
        for (StoreMember m : members) {
            String memberTryonSource = tryonSourceMap.get(m.getUserId());
            // 试戴来源过滤
            if (tryonSource != null && !tryonSource.isEmpty() && !tryonSource.equals(memberTryonSource)) {
                continue;
            }
            writer.write(String.valueOf(MemberNames.of(m)) + ",");
            writer.write(String.valueOf(m.getPhone() != null ? m.getPhone() : "") + ",");
            writer.write(channelName(m.getChannel()) + ",");
            writer.write(tryonSourceName(memberTryonSource) + ",");
            writer.write(String.valueOf(tryonCountMap.getOrDefault(m.getUserId(), 0L)) + ",");
            writer.write(String.valueOf(lastTryonMap.get(m.getUserId()) != null ? lastTryonMap.get(m.getUserId()) : "") + ",");
            writer.write(String.valueOf(m.getLastVisitAt() != null ? m.getLastVisitAt() : "") + ",");
            writer.write(String.valueOf(m.getUserId() != null ? m.getUserId() : "") + "\n");
        }
        writer.flush();
    }

    /**
     * 会员档案：会员信息 + AI试戴记录明细 (2026-09-08)
     * GET /merchant/stores/{id}/customers/{memberId}
     * 试戴记录按 member.userId 关联 lc_tryon_record.customer_id
     */
    @GetMapping("/stores/{id}/customers/{memberId}")
    public String customerProfile(@PathVariable Long id, @PathVariable Long memberId, Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            return "redirect:/merchant/board/fullscreen";
        }
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        /* 2026-12-02：母店可查看本厂二级店的会员数据，统一按 MerchantScope 判定 */
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        StoreMember member = memberRepo.findById(memberId).orElse(null);
        if (member == null) {
            return "redirect:/merchant/stores/" + id + "/customers";
        }
        List<TryonRecord> records = member.getUserId() != null
                ? tryonRepo.findByCustomerIdOrderByCreatedAtDesc(member.getUserId())
                : new ArrayList<>();
        // 查询会员的全部订单：根据 user_id 查询，而不是 member_id
        List<SpectacleOrder> orders = member.getUserId() != null
                ? orderRepo.findByMemberIdOrderByCreatedAtDesc(member.getUserId())
                : new ArrayList<>();
        // 查询会员的地址
        List<Address> addresses = member.getUserId() != null
                ? addressRepo.findByUserIdOrderByIsDefaultDescCreatedAtDesc(member.getUserId())
                : new ArrayList<>();
        // 查询会员的优惠券
        List<CouponRecord> coupons = couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(member.getId());
        // 查询会员的积分记录
        List<PointsLog> pointsLogs = pointsLogRepo.findByMemberIdOrderByCreatedAtDesc(member.getId(),
            org.springframework.data.domain.PageRequest.of(0, 10)).getContent();

        model.addAttribute("store", store);
        model.addAttribute("member", member);
        model.addAttribute("memberDisplayName", MemberNames.of(member));
        model.addAttribute("memberNameSource", MemberNames.source(member));
        model.addAttribute("records", records);
        model.addAttribute("orders", orders);
        model.addAttribute("addresses", addresses);
        model.addAttribute("coupons", coupons);
        model.addAttribute("pointsLogs", pointsLogs);
        model.addAttribute("pageTitle", "会员档案 - " + MemberNames.of(member));
        // 指标卡（2026-12-17 列表页标准块）：口径为该会员的全量数据
        // （积分记录列表只取最近 10 条，故积分数用 member.points 而非 pointsLogs.size()）
        java.math.BigDecimal orderAmount = orders.stream()
                .map(SpectacleOrder::getTotalAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("累计订单", orders.size()),
                ListStats.stat("订单总额", "¥" + orderAmount.setScale(2, java.math.RoundingMode.HALF_UP), "accent"),
                ListStats.stat("AI试戴次数", records.size()),
                ListStats.stat("持有优惠券", coupons.size()),
                ListStats.stat("收货地址", addresses.size()),
                ListStats.stat("当前积分", member.getPoints() != null ? member.getPoints() : 0, "ok")
        ));
        return "customer-profile";
    }

    /**
     * 门店视角的会员集合（页面与导出口径共用）。
     *
     * <p>2026-12-02 用户口径：会员是总店的会员。母店看自己名下全量会员；
     * 二级店不建自己的会员池，只看「总店会员中在本店下过单」的那部分。
     */
    private List<StoreMember> scopedMembers(Store store, String channel) {
        Long masterId = com.lenscabin.merchant.config.MerchantScope.masterStoreId(storeRepo, store.getFactoryId());
        if (masterId != null && masterId.equals(store.getId())) {
            return (channel != null && !channel.isBlank())
                    ? memberRepo.findByStoreIdAndChannel(store.getId(), channel)
                    : memberRepo.findByStoreId(store.getId());
        }
        List<SpectacleOrder> storeOrders = orderRepo.findByStoreIdOrderByCreatedAtDesc(store.getId());
        Set<Long> buyerUserIds = storeOrders.stream()
                .map(SpectacleOrder::getMemberId)
                .filter(Objects::nonNull).filter(v -> v > 0)
                .collect(Collectors.toSet());
        Set<String> buyerPhones = storeOrders.stream()
                .map(SpectacleOrder::getConsumerPhone)
                .filter(p -> p != null && !p.isBlank())
                .collect(Collectors.toSet());
        if (masterId == null || (buyerUserIds.isEmpty() && buyerPhones.isEmpty())) return List.of();
        return memberRepo.findByStoreId(masterId).stream()
                .filter(m -> (m.getUserId() != null && buyerUserIds.contains(m.getUserId()))
                        || (m.getPhone() != null && buyerPhones.contains(m.getPhone())))
                .filter(m -> channel == null || channel.isBlank() || channel.equals(m.getChannel()))
                .collect(Collectors.toList());
    }

    /** 试戴来源中文名 */
    private String tryonSourceName(String src) {        if (src == null) return null;
        return switch (src) {
            case "ONLINE" -> "线上试戴";
            case "DEVICE" -> "AI试戴机";
            case "KIOSK" -> "试戴舱";
            case "MOBILE" -> "手机试戴";
            case "PC" -> "电脑试戴";
            default -> src;
        };
    }

    /** 渠道中文名 */
    private String channelName(String ch) {
        if (ch == null) return "手动添加";
        return switch (ch) {
            case "ONLINE" -> "线上";
            case "TRYON" -> "试戴舱";
            case "OFFLINE" -> "线下";
            default -> "手动添加";
        };
    }

    /**
     * 手动添加会员 (channel=MANUAL)
     */
    @PostMapping("/stores/{id}/members/add")
    public String addMember(@PathVariable Long id,
                            @RequestParam String name,
                            @RequestParam(required = false) String phone,
                            RedirectAttributes ra) {
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        /* 2026-12-02：母店可查看本厂二级店的会员数据，统一按 MerchantScope 判定 */
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        StoreMember m = new StoreMember();
        m.setStoreId(id);
        m.setName(name);
        m.setPhone(phone != null ? phone.trim() : null);
        m.setChannel("MANUAL");
        m.setStatus("ACTIVE");
        m.setLastVisitAt(LocalDateTime.now());
        memberRepo.save(m);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "member.add", m.getId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store_member", String.valueOf(m.getId()), null, null);
        ra.addFlashAttribute("success", "会员已添加");
        return "redirect:/merchant/stores/" + id + "/customers";
    }
}
