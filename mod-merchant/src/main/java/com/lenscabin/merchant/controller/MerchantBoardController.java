package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 门店数据大屏 - 动态 KPI 接口 (T-2)
 * 返回 JSON 供 board.js 调用，与 store-board.html 模板 SSR 互补
 */
@RestController
@RequestMapping("/merchant/stores")
public class MerchantBoardController {

    private final SpectacleOrderRepository orderRepo;
    private final TryonRecordRepository tryonRepo;
    private final StoreStaffRepository staffRepo;

    public MerchantBoardController(SpectacleOrderRepository orderRepo,
                                 TryonRecordRepository tryonRepo,
                                 StoreStaffRepository staffRepo) {
        this.orderRepo = orderRepo;
        this.tryonRepo = tryonRepo;
        this.staffRepo = staffRepo;
    }

    /**
     * 门店数据大屏 KPI JSON
     */
    @GetMapping("/{id}/board/data")
    public Map<String, Object> boardData(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            // 越权防护: 门店员工只能看自己门店
            String role = MerchantSessionUtils.currentRole();
            Long sessionStoreId = MerchantSessionUtils.currentStoreId();
            if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
                r.put("success", false);
                r.put("error", "无权访问该门店数据");
                return r;
            }

            List<SpectacleOrder> orders = orderRepo.findByStoreIdOrderByCreatedAtDesc(id);
            LocalDateTime todayStart = LocalDate.now().atStartOfDay();
            long orderTotal = orders.size();
            long orderToday = orders.stream()
                    .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().isAfter(todayStart))
                    .count();
            java.math.BigDecimal salesTotal = orders.stream()
                    .map(SpectacleOrder::getTotalAmount)
                    .filter(Objects::nonNull)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
            long tryonTotal = tryonRepo.countByStoreId(id);
            long staffCount = staffRepo.findByStoreIdOrderByCreatedAtDesc(id).size();

            r.put("success", true);
            r.put("storeId", id);
            r.put("orderTotal", orderTotal);
            r.put("orderToday", orderToday);
            r.put("salesTotal", salesTotal.toPlainString());
            r.put("tryonTotal", tryonTotal);
            r.put("staffCount", staffCount);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", e.getMessage() != null ? e.getMessage() : "未知错误");
        }
        return r;
    }
}
