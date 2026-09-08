package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店数据报表服务 (PH1-21): 5 组报表口径, 直查业务表(数据量小), 不做预聚合。
 * 时间约定沿用 ARCH-1: startDate/endDate, endDate +1 天含当天(由 Controller 处理)。
 */
@Service
public class StoreReportService {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRefundRepository refundRepo;
    private final StoreMemberRepository memberRepo;
    private final TryonRecordRepository tryonRepo;

    public StoreReportService(SpectacleOrderRepository orderRepo,
                              StoreRefundRepository refundRepo,
                              StoreMemberRepository memberRepo,
                              TryonRecordRepository tryonRepo) {
        this.orderRepo = orderRepo;
        this.refundRepo = refundRepo;
        this.memberRepo = memberRepo;
        this.tryonRepo = tryonRepo;
    }

    // ─── 1. 营业额 日/周/月报 ───
    public List<Map<String, Object>> revenue(Long storeId, LocalDateTime start, LocalDateTime end, String granularity) {
        List<SpectacleOrder> orders = orderRepo.findByStoreIdAndPayTimeBetween(storeId, start, end);
        List<StoreRefund> refunds = refundRepo.findByStoreIdAndCreatedAtBetween(storeId, start, end);

        Map<String, Map<String, Object>> buckets = new LinkedHashMap<>();
        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalRefund = BigDecimal.ZERO;
        long totalOrders = 0;

        for (SpectacleOrder o : orders) {
            if ("CANCELLED".equals(o.getStatus()) || o.getPayTime() == null) continue;
            String key = bucketKey(o.getPayTime().toLocalDate(), granularity);
            Map<String, Object> b = buckets.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("date", k);
                m.put("orderCount", 0);
                m.put("gross", BigDecimal.ZERO);
                m.put("refund", BigDecimal.ZERO);
                return m;
            });
            BigDecimal gross = amountOf(o);
            b.put("orderCount", (int) b.get("orderCount") + 1);
            b.put("gross", ((BigDecimal) b.get("gross")).add(gross));
            totalGross = totalGross.add(gross);
            totalOrders++;
        }

        for (StoreRefund r : refunds) {
            if (r.getRefundAmount() == null) continue;
            if (!"APPROVED".equals(r.getStatus()) && !"COMPLETED".equals(r.getStatus())) continue;
            if (r.getCreatedAt() == null) continue;
            String key = bucketKey(r.getCreatedAt().toLocalDate(), granularity);
            Map<String, Object> b = buckets.get(key);
            if (b == null) continue;
            b.put("refund", ((BigDecimal) b.get("refund")).add(r.getRefundAmount()));
            totalRefund = totalRefund.add(r.getRefundAmount());
        }

        List<Map<String, Object>> result = new ArrayList<>(buckets.values());
        for (Map<String, Object> b : result) {
            BigDecimal gross = (BigDecimal) b.get("gross");
            BigDecimal refund = (BigDecimal) b.get("refund");
            BigDecimal net = gross.subtract(refund);
            int cnt = (int) b.get("orderCount");
            b.put("net", net);
            b.put("avgOrder", cnt == 0 ? BigDecimal.ZERO : net.divide(BigDecimal.valueOf(cnt), 2, RoundingMode.HALF_UP));
        }
        // 汇总行
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("date", "TOTAL");
        summary.put("orderCount", (int) totalOrders);
        summary.put("gross", totalGross);
        summary.put("refund", totalRefund);
        summary.put("net", totalGross.subtract(totalRefund));
        summary.put("avgOrder", totalOrders == 0 ? BigDecimal.ZERO
                : totalGross.subtract(totalRefund).divide(BigDecimal.valueOf(totalOrders), 2, RoundingMode.HALF_UP));
        result.add(summary);
        return result;
    }

    private String bucketKey(LocalDate d, String granularity) {
        String g = granularity == null ? "day" : granularity;
        if ("week".equals(g)) {
            return d.getYear() + "-W" + String.format("%02d", d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        }
        if ("month".equals(g)) {
            return d.getYear() + "-" + String.format("%02d", d.getMonthValue());
        }
        return d.toString();
    }

    private BigDecimal amountOf(SpectacleOrder o) {
        if (o.getActualPayAmount() != null) return o.getActualPayAmount();
        if (o.getTotalAmount() != null) return o.getTotalAmount();
        return BigDecimal.ZERO;
    }

    // ─── 2. 配镜量统计 ───
    public Map<String, Object> volume(Long storeId, LocalDateTime start, LocalDateTime end) {
        List<SpectacleOrder> orders = orderRepo.findByStoreIdAndCreatedAtBetween(storeId, start, end);
        int total = 0;
        int frames = 0;
        int lenses = 0;
        Map<String, Integer> byMode = new LinkedHashMap<>();
        for (SpectacleOrder o : orders) {
            if ("CANCELLED".equals(o.getStatus())) continue;
            total++;
            if (o.getFrameId() != null) frames++;
            if (o.getLensId() != null) lenses++;
            String mode = o.getProcessMode() != null ? o.getProcessMode() : "NONE";
            byMode.merge(mode, 1, Integer::sum);
        }
        List<Map<String, Object>> modes = new ArrayList<>();
        for (Map.Entry<String, Integer> e : byMode.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("processMode", e.getKey());
            m.put("count", e.getValue());
            m.put("pct", total == 0 ? 0 : Math.round(e.getValue() * 10000.0 / total) / 100.0);
            modes.add(m);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("frameCount", frames);
        result.put("lensCount", lenses);
        result.put("processModes", modes);
        return result;
    }

    // ─── 3. 镜架/镜片销售排行 TOP10 ───
    public List<Map<String, Object>> ranking(Long storeId, LocalDateTime start, LocalDateTime end, String type) {
        List<SpectacleOrder> orders = orderRepo.findByStoreIdAndPayTimeBetween(storeId, start, end);
        boolean lens = "lens".equalsIgnoreCase(type);
        Map<String, Map<String, Object>> agg = new LinkedHashMap<>();
        for (SpectacleOrder o : orders) {
            if (o.getPayTime() == null) continue;
            if ("CANCELLED".equals(o.getStatus()) || "REFUNDED".equals(o.getStatus())) continue;
            Long id = lens ? o.getLensId() : o.getFrameId();
            String name = lens ? o.getLensName() : o.getFrameName();
            if (id == null || name == null || name.isBlank()) continue;
            String key = lens ? ("L" + id) : ("F" + id);
            Map<String, Object> item = agg.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", name);
                m.put("qty", 0);
                m.put("amt", BigDecimal.ZERO);
                return m;
            });
            item.put("qty", (int) item.get("qty") + 1);
            BigDecimal amt = lens
                    ? (o.getLensPrice() != null ? o.getLensPrice() : BigDecimal.ZERO)
                    : (o.getFramePrice() != null ? o.getFramePrice() : BigDecimal.ZERO);
            item.put("amt", ((BigDecimal) item.get("amt")).add(amt));
        }
        List<Map<String, Object>> list = new ArrayList<>(agg.values());
        list.sort((a, b) -> ((BigDecimal) b.get("amt")).compareTo((BigDecimal) a.get("amt")));
        return list.subList(0, Math.min(10, list.size()));
    }

    // ─── 4. 客流量统计 ───
    public Map<String, Object> traffic(Long storeId, LocalDateTime start, LocalDateTime end) {
        long newMembers = memberRepo.countByStoreIdAndCreatedAtBetween(storeId, start, end);
        long visits = memberRepo.countByStoreIdAndLastVisitAtBetween(storeId, start, end);
        long tryons = tryonRepo.countByStoreIdAndCreatedAtBetween(storeId, start, end);
        long converted = orderRepo.countByStoreIdAndOrderSourceAndCreatedAtBetween(
                storeId, "TRYON_CONVERT", start, end);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("newMembers", newMembers);
        result.put("storeVisits", visits);
        result.put("tryonCount", tryons);
        result.put("tryonConvertOrders", converted);
        result.put("tryonConvertRate", tryons == 0 ? 0 : Math.round(converted * 10000.0 / tryons) / 100.0);
        return result;
    }

    // ─── 5. 店员业绩 ───
    public List<Map<String, Object>> staff(Long storeId, LocalDateTime start, LocalDateTime end) {
        List<SpectacleOrder> orders = orderRepo.findByStoreIdAndCreatedAtBetween(storeId, start, end);
        Map<String, Map<String, Object>> agg = new LinkedHashMap<>();
        for (SpectacleOrder o : orders) {
            if ("CANCELLED".equals(o.getStatus())) continue;
            String key = o.getStaffId() == null ? "staff-unknown" : ("S" + o.getStaffId());
            Map<String, Object> item = agg.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("staffId", o.getStaffId());
                m.put("staffName", o.getStaffName() != null ? o.getStaffName() : "未分配");
                m.put("orders", 0);
                m.put("sales", BigDecimal.ZERO);
                m.put("refunds", 0);
                return m;
            });
            item.put("orders", (int) item.get("orders") + 1);
            item.put("sales", ((BigDecimal) item.get("sales")).add(amountOf(o)));
            if ("REFUNDED".equals(o.getStatus())) {
                item.put("refunds", (int) item.get("refunds") + 1);
            }
        }
        List<Map<String, Object>> list = new ArrayList<>(agg.values());
        for (Map<String, Object> m : list) {
            int cnt = (int) m.get("orders");
            int refunds = (int) m.get("refunds");
            m.put("refundRate", cnt == 0 ? 0 : Math.round(refunds * 10000.0 / cnt) / 100.0);
        }
        list.sort((a, b) -> ((BigDecimal) b.get("sales")).compareTo((BigDecimal) a.get("sales")));
        return list;
    }
}
