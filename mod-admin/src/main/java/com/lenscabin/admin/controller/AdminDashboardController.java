package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 第一期: 营业看板 Dashboard 数据接口
 * GET /admin/dashboard/today — 今日营收/配镜数/新客数/待取镜/最近10单
 */
@RestController
@RequestMapping("/admin/dashboard")
public class AdminDashboardController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreMemberRepository memberRepo;

    public AdminDashboardController(SpectacleOrderRepository orderRepo,
                                    StoreMemberRepository memberRepo) {
        this.orderRepo = orderRepo;
        this.memberRepo = memberRepo;
    }

    @GetMapping("/today")
    public Map<String, Object> today() {
        Map<String, Object> result = new HashMap<>();
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) {
            result.put("error", "未登录或无门店");
            return result;
        }

        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        List<SpectacleOrder> all = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

        // 今日订单
        List<SpectacleOrder> todayOrders = all.stream()
            .filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isBefore(todayStart))
            .collect(Collectors.toList());

        // 今日营收: 已支付订单的实付金额合计(实付为空时回退总价)
        BigDecimal todayRevenue = todayOrders.stream()
            .filter(o -> "PAID".equals(o.getStatus()) || "PENDING_PROCESS".equals(o.getStatus())
                || "PROCESSING".equals(o.getStatus()) || "PENDING_DELIVERY".equals(o.getStatus())
                || "COMPLETED".equals(o.getStatus()))
            .map(o -> o.getActualPayAmount() != null ? o.getActualPayAmount()
                : (o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO))
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 今日配镜数
        long todayOrderCount = todayOrders.size();

        // 今日新客数
        List<StoreMember> members = memberRepo.findByStoreId(storeId);
        long newCustomers = members.stream()
            .filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(todayStart))
            .count();

        // 待取镜(PENDING_DELIVERY 已到店待取)
        long awaitingPickup = orderRepo.countByStoreIdAndStatus(storeId, "PENDING_DELIVERY");

        // 最近10单
        List<Map<String, Object>> recentOrders = all.stream()
            .limit(10)
            .map(o -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", o.getId());
                m.put("orderNo", o.getOrderNo());
                m.put("consumerName", o.getConsumerName());
                m.put("frameName", o.getFrameName());
                m.put("lensName", o.getLensName());
                m.put("totalAmount", o.getTotalAmount());
                m.put("status", o.getStatus());
                m.put("createdAt", o.getCreatedAt() != null ? o.getCreatedAt().toString() : null);
                return m;
            })
            .collect(Collectors.toList());

        result.put("todayRevenue", todayRevenue);
        result.put("todayOrders", todayOrderCount);
        result.put("newCustomers", newCustomers);
        result.put("awaitingPickup", awaitingPickup);
        result.put("recentOrders", recentOrders);
        return result;
    }
}
