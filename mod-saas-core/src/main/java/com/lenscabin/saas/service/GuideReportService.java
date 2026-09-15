package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class GuideReportService {

    private final SpectacleOrderRepository orderRepo;
    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;
    private final TryonRecordRepository tryonRepo;

    public GuideReportService(SpectacleOrderRepository orderRepo,
                               GuideProfileRepository guideRepo,
                               StoreStaffRepository staffRepo,
                               TryonRecordRepository tryonRepo) {
        this.orderRepo = orderRepo;
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
        this.tryonRepo = tryonRepo;
    }

    /**
     * 导购业绩总览
     */
    public Map<String, Object> getOverview(Long storeId) {
        Map<String, Object> result = new HashMap<>();
        List<GuideProfile> guides = guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<Map<String, Object>> guideStats = new ArrayList<>();

        BigDecimal totalSales = BigDecimal.ZERO;
        int totalOrders = 0;
        int tryonOrders = 0;
        int walkinOrders = 0;

        for (GuideProfile g : guides) {
            List<SpectacleOrder> orders = orderRepo.findByGuideIdOrderByCreatedAtDesc(g.getId());
            // 只统计已收费的订单（实收金额不为空且大于0），排除已退款订单
            List<SpectacleOrder> paidOrders = orders.stream()
                    .filter(o -> o.getActualPayAmount() != null 
                            && o.getActualPayAmount().compareTo(BigDecimal.ZERO) > 0
                            && !"REFUNDED".equals(o.getStatus()))
                    .collect(Collectors.toList());
            BigDecimal guideSales = paidOrders.stream()
                    .map(o -> o.getActualPayAmount() != null ? o.getActualPayAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            long guideTryon = paidOrders.stream()
                    .filter(o -> "GUIDE".equals(o.getOrderSource()) || "AGENT".equals(o.getOrderSource())).count();

            Map<String, Object> stat = new HashMap<>();
            stat.put("guideId", g.getId());
            stat.put("staffId", g.getStaffId());
            stat.put("guideType", g.getGuideType());
            stat.put("orderCount", paidOrders.size());
            stat.put("totalSales", guideSales);
            stat.put("tryonOrders", guideTryon);
            stat.put("walkinOrders", paidOrders.size() - (int) guideTryon);
            stat.put("avgOrderValue", paidOrders.isEmpty() ? BigDecimal.ZERO :
                    guideSales.divide(BigDecimal.valueOf(paidOrders.size()), 2, RoundingMode.HALF_UP));
            guideStats.add(stat);

            totalSales = totalSales.add(guideSales);
            totalOrders += paidOrders.size();
            tryonOrders += (int) guideTryon;
            walkinOrders += paidOrders.size() - (int) guideTryon;
        }

        // 填充导购姓名
        for (Map<String, Object> stat : guideStats) {
            Long staffId = (Long) stat.get("staffId");
            staffRepo.findById(staffId).ifPresent(s -> stat.put("guideName", s.getRealName()));
        }

        result.put("guides", guideStats);
        result.put("totalSales", totalSales);
        result.put("totalOrders", totalOrders);
        result.put("tryonOrders", tryonOrders);
        result.put("walkinOrders", walkinOrders);
        result.put("tryonConversionRate", totalOrders > 0 ?
                BigDecimal.valueOf(tryonOrders).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(totalOrders), 1, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        return result;
    }

    /**
     * 单个导购业绩详情
     */
    public Map<String, Object> getGuideDetail(Long guideId) {
        Map<String, Object> result = new HashMap<>();
        GuideProfile guide = guideRepo.findById(guideId).orElse(null);
        if (guide == null) return result;

        List<SpectacleOrder> orders = orderRepo.findByGuideIdOrderByCreatedAtDesc(guideId);
        // 只统计已收费的订单（实收金额不为空且大于0），排除已退款订单
        List<SpectacleOrder> paidOrders = orders.stream()
                .filter(o -> o.getActualPayAmount() != null 
                        && o.getActualPayAmount().compareTo(BigDecimal.ZERO) > 0
                        && !"REFUNDED".equals(o.getStatus()))
                .collect(Collectors.toList());
        BigDecimal totalSales = paidOrders.stream()
                .map(o -> o.getActualPayAmount() != null ? o.getActualPayAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        staffRepo.findById(guide.getStaffId()).ifPresent(s -> result.put("guideName", s.getRealName()));
        result.put("guide", guide);
        result.put("orders", paidOrders);
        result.put("orderCount", paidOrders.size());
        result.put("totalSales", totalSales);
        result.put("avgOrderValue", paidOrders.isEmpty() ? BigDecimal.ZERO :
                totalSales.divide(BigDecimal.valueOf(paidOrders.size()), 2, RoundingMode.HALF_UP));

        long tryonCount = paidOrders.stream().filter(o -> "GUIDE".equals(o.getOrderSource()) || "AGENT".equals(o.getOrderSource())).count();
        result.put("tryonOrders", tryonCount);
        result.put("walkinOrders", paidOrders.size() - tryonCount);
        return result;
    }

    /**
     * 试戴统计
     */
    public Map<String, Object> getTryonStats(Long storeId) {
        Map<String, Object> result = new HashMap<>();
        List<TryonRecord> records = tryonRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        result.put("totalTryons", records.size());
        result.put("uniqueUsers", records.stream()
                .map(TryonRecord::getCustomerId).filter(Objects::nonNull).distinct().count());
        result.put("deviceTryons", records.stream()
                .filter(r -> "DEVICE".equals(r.getSource())).count());
        result.put("onlineTryons", records.stream()
                .filter(r -> "ONLINE".equals(r.getSource())).count());
        return result;
    }
}
