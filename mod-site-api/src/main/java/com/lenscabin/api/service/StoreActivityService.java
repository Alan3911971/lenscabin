package com.lenscabin.api.service;

import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.entity.GroupBuy;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.common.repository.GroupBuyRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店对外活动（秒杀 / 拼团）的读取与组装。
 *
 * <p>PC 官网首页与小程序首页共用这一份实现，保证两端口径一致：
 * 不会出现「小程序有活动、PC 没有」或反过来的情况。</p>
 *
 * <p><b>口径</b>：只取 status = ACTIVE 的活动；配了时间窗的必须命中当前时间；
 * start/end 为空视为不限时。</p>
 */
@Service
public class StoreActivityService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final FlashSaleRepository saleRepo;
    private final GroupBuyRepository groupRepo;
    private final MerchantProductRepository productRepo;

    public StoreActivityService(FlashSaleRepository saleRepo,
                                GroupBuyRepository groupRepo,
                                MerchantProductRepository productRepo) {
        this.saleRepo = saleRepo;
        this.groupRepo = groupRepo;
        this.productRepo = productRepo;
    }

    public List<Map<String, Object>> flashSales(Long storeId) {
        List<MerchantProduct> products = products();
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> list = new ArrayList<>();
        for (FlashSale s : saleRepo.findByStoreIdAndStatus(storeId, "ACTIVE")) {
            if (!inWindow(now, s.getStartTime(), s.getEndTime())) continue;
            Map<String, Object> m = new HashMap<>();
            m.put("id", s.getId());
            m.put("activityNo", s.getActivityNo());
            m.put("name", s.getProductName());
            m.put("type", "FLASH_SALE");
            m.put("typeLabel", "秒杀");
            m.put("originalPrice", money(s.getOriginalPrice()));
            m.put("activityPrice", money(s.getSeckillPrice()));
            m.put("stockTotal", s.getTotalStock());
            m.put("stockSold", s.getSoldStock());
            m.put("stockLeft", Math.max(0, s.getTotalStock() - s.getSoldStock() - s.getLockedStock()));
            m.put("limitPerPerson", s.getLimitPerPerson());
            m.put("channel", s.getChannel());
            m.put("startTime", s.getStartTime() == null ? null : s.getStartTime().format(TS));
            m.put("endTime", s.getEndTime() == null ? null : s.getEndTime().format(TS));
            m.put("hasDeadline", s.getStartTime() != null && s.getEndTime() != null);
            m.put("remark", s.getRemark());
            applyProduct(m, s.getProductId(), s.getProductName(), products);
            list.add(m);
        }
        list.sort(Comparator.comparingInt(x -> -num(x.get("stockLeft"))));
        return list;
    }

    public List<Map<String, Object>> groupBuys(Long storeId) {
        List<MerchantProduct> products = products();
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> list = new ArrayList<>();
        for (GroupBuy g : groupRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            if (!"ACTIVE".equals(g.getStatus())) continue;
            if (!inWindow(now, g.getStartTime(), g.getEndTime())) continue;
            Map<String, Object> m = new HashMap<>();
            m.put("id", g.getId());
            m.put("activityNo", g.getActivityNo());
            m.put("name", g.getProductName());
            m.put("type", "GROUP_BUY");
            m.put("typeLabel", "拼团");
            m.put("originalPrice", money(g.getOriginalPrice()));
            m.put("activityPrice", money(g.getGroupPrice()));
            m.put("groupSize", g.getGroupSize());
            m.put("formedGroups", g.getFormedGroups());
            m.put("orderCount", g.getOrderCount());
            m.put("maxGroups", g.getMaxGroups());
            m.put("groupType", g.getGroupType());
            m.put("channel", g.getChannel());
            m.put("startTime", g.getStartTime() == null ? null : g.getStartTime().format(TS));
            m.put("endTime", g.getEndTime() == null ? null : g.getEndTime().format(TS));
            m.put("hasDeadline", g.getStartTime() != null && g.getEndTime() != null);
            m.put("remark", g.getRemark());
            applyProduct(m, g.getProductId(), g.getProductName(), products);
            list.add(m);
        }
        list.sort(Comparator.comparingInt(x -> -num(x.get("formedGroups"))));
        return list;
    }

    private List<MerchantProduct> products() {
        try {
            return productRepo.findByStatus("ACTIVE");
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private boolean inWindow(LocalDateTime now, LocalDateTime start, LocalDateTime end) {
        if (start != null && now.isBefore(start)) return false;
        if (end != null && now.isAfter(end)) return false;
        return true;
    }

    /**
     * 补商品信息：优先用活动自带的 productId；没有则按活动名去商品表匹配一次。
     * 匹配不上不影响活动本身返回，只是没有跳转目标与主图。
     */
    private void applyProduct(Map<String, Object> m, Long productId, String activityName, List<MerchantProduct> products) {
        MerchantProduct hit = null;
        if (productId != null) {
            for (MerchantProduct p : products) {
                if (productId.equals(p.getId())) { hit = p; break; }
            }
        }
        if (hit == null && activityName != null && !activityName.isBlank()) {
            String key = activityName.trim();
            for (MerchantProduct p : products) {
                if (p.getName() != null && p.getName().contains(key)) { hit = p; break; }
            }
            if (hit == null) {
                for (MerchantProduct p : products) {
                    if (p.getName() != null && key.contains(p.getName().trim())) { hit = p; break; }
                }
            }
        }
        if (hit == null) {
            m.put("productId", productId);
            m.put("productName", activityName);
            m.put("productImage", null);
            m.put("linkable", false);
            return;
        }
        m.put("productId", hit.getId());
        m.put("productName", hit.getName());
        // 商品主图可能是 /uploads/xxx 相对路径，PC 与小程序都要完整 URL 才能显示
        m.put("productImage", absoluteUrl(hit.getMainImage()));
        m.put("linkable", true);
    }

    /**
     * 相对路径补成 https://lenscabin.com 绝对地址；已是 http(s) 或空值的原样返回。
     */
    private String absoluteUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String u = url.trim();
        if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("data:")) return u;
        if (u.startsWith("/")) return "https://lenscabin.com" + u;
        return u;
    }

    private String money(BigDecimal v) {
        if (v == null) return null;
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private int num(Object o) {
        try {
            return o == null ? 0 : Integer.parseInt(String.valueOf(o));
        } catch (Exception e) {
            return 0;
        }
    }
}
