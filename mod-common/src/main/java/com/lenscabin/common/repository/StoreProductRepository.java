package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface StoreProductRepository extends JpaRepository<StoreProduct, Long> {
    List<StoreProduct> findByStoreId(Long storeId);
    List<StoreProduct> findByStoreIdAndStatus(Long storeId, String status);
    Optional<StoreProduct> findByStoreIdAndMerchantProductId(Long storeId, Long productId);

    /**
     * 批量版（2026-11-09 新增）：商品列表页要按门店补二级库库存，
     * 原来是「过滤后的每件商品查一次」（工厂有 300 个商品 = 300 次查询，且分页也没能挡住）。
     * 改成只对当前页的 ID 一次 IN 查回。
     */
    List<StoreProduct> findByStoreIdAndMerchantProductIdIn(Long storeId, java.util.Collection<Long> productIds);
    List<StoreProduct> findByStoreIdAndTotalStockLessThan(Long storeId, Integer threshold);

    /**
     * 2026-12-26（LC-INV-MENU-1226）：商家管理员视角要看全部门店的库存商品，
     * 用于库存总览按门店分列汇总。
     */
    List<StoreProduct> findAll();
}

