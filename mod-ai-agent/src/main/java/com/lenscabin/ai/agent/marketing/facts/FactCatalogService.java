package com.lenscabin.ai.agent.marketing.facts;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 事实 catalog 装配（T4 阶段 A，设计稿 §2/§3 A1）。
 *
 * - 事实全部来自既有业务表，实时装配，不落快照、零维护成本（红线 §8.1/§8.5）；
 * - 活动类只装配 ACTIVE 且在有效期内的（DRAFT 活动不得被引用，红线 §8.6）；
 * - 任何查询异常返回空 catalog（核验器对空 catalog 直接返回空报告，不伤主链）。
 */
@Slf4j
@Service
public class FactCatalogService {

    private static final int MAX_PRODUCTS = 200;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<FactCard> loadCatalog(Long storeId) {
        List<FactCard> catalog = new ArrayList<>();
        try {
            loadProducts(catalog, storeId);
            loadPackages(catalog, storeId);
            loadStores(catalog, storeId);
            loadActiveGroupBuys(catalog, storeId);
        } catch (Exception e) {
            log.warn("[FactCatalog] catalog 装配失败，返回空 catalog（核验器降级为空报告）: {}", e.getMessage());
            return new ArrayList<>();
        }
        return catalog;
    }

    private void loadProducts(List<FactCard> catalog, Long storeId) {
        String sql = "SELECT id, name, brand, material, lens_refractive_index, lens_function, "
                + "degree_range, retail_price, market_price, weight "
                + "FROM lc_merchant_product WHERE status = 'ACTIVE' ORDER BY id LIMIT " + MAX_PRODUCTS;
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql)) {
            Long id = ((Number) row.get("id")).longValue();
            String name = str(row.get("name"));
            if (name == null) {
                continue;
            }
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "brand",
                    name, str(row.get("brand")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "material",
                    name, str(row.get("material")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "lens_refractive_index",
                    name, str(row.get("lens_refractive_index")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "lens_function",
                    name, str(row.get("lens_function")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "degree_range",
                    name, str(row.get("degree_range")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "retail_price",
                    name, num(row.get("retail_price")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "market_price",
                    name, num(row.get("market_price")), null));
            Object weight = row.get("weight");
            if (weight != null && "BigDecimal".equals(weight.getClass().getSimpleName())
                    && ((java.math.BigDecimal) weight).signum() > 0) {
                addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PRODUCT, "lc_merchant_product", id, "weight",
                        name, num(weight), null));
            }
        }
    }

    private void loadPackages(List<FactCard> catalog, Long storeId) {
        String sql = "SELECT id, package_name, price FROM lc_prescription_package "
                + "WHERE status = 'ACTIVE' ORDER BY id LIMIT 50";
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql)) {
            Long id = ((Number) row.get("id")).longValue();
            String name = str(row.get("package_name"));
            if (name == null) {
                continue;
            }
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_PACKAGE, "lc_prescription_package", id, "price",
                    name, num(row.get("price")), "套餐「" + name + "」价格 " + num(row.get("price")) + " 元"));
        }
    }

    private void loadStores(List<FactCard> catalog, Long storeId) {
        String sql = "SELECT id, store_name, business_hours, phone, address, store_level FROM lc_store ORDER BY id";
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql)) {
            Long id = ((Number) row.get("id")).longValue();
            String name = str(row.get("store_name"));
            if (name == null) {
                continue;
            }
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_STORE, "lc_store", id, "business_hours",
                    name, str(row.get("business_hours")), name + " 营业时间 " + str(row.get("business_hours"))));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_STORE, "lc_store", id, "phone",
                    name, str(row.get("phone")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_STORE, "lc_store", id, "address",
                    name, str(row.get("address")), null));
        }
    }

    /**
     * 只装配 ACTIVE 且当前时间在 [start_time, end_time] 内的拼团（DRAFT 不得引用，红线 §8.6）。
     * factId: activity:lc_group_buy:{id}:{field}，validUntil = end_time。
     */
    private void loadActiveGroupBuys(List<FactCard> catalog, Long storeId) {
        String sql = "SELECT id, product_name, original_price, group_price, start_time, end_time "
                + "FROM lc_group_buy WHERE status = 'ACTIVE' "
                + "AND start_time <= NOW() AND end_time >= NOW() ORDER BY id LIMIT 50";
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql)) {
            Long id = ((Number) row.get("id")).longValue();
            String name = str(row.get("product_name"));
            java.time.LocalDateTime end = row.get("end_time") == null ? null
                    : ((java.sql.Timestamp) row.get("end_time")).toLocalDateTime();
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_ACTIVITY, "lc_group_buy", id, "original_price",
                    name, num(row.get("original_price")), null));
            addIfNotNull(catalog, FactCard.of(FactCard.TYPE_ACTIVITY, "lc_group_buy", id, "group_price",
                    name, num(row.get("group_price")), null));
            for (FactCard c : catalog) {
                if (FactCard.TYPE_ACTIVITY.equals(c.getType()) && id.equals(c.getRowId())) {
                    c.setValidUntil(end);
                }
            }
        }
    }

    // ---------- 工具 ----------

    private static void addIfNotNull(List<FactCard> catalog, FactCard card) {
        if (card.getValue() != null && !card.getValue().trim().isEmpty()) {
            if (card.getDisplay() == null) {
                card.setDisplay(card.getSubject() + " · " + card.getField() + " = " + card.getValue());
            }
            catalog.add(card);
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private static String num(Object o) {
        if (o == null) {
            return null;
        }
        try {
            return new java.math.BigDecimal(String.valueOf(o)).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
