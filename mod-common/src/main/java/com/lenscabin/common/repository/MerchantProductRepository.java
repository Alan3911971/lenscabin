package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantProduct;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface MerchantProductRepository extends JpaRepository<MerchantProduct, Long>, JpaSpecificationExecutor<MerchantProduct> {
    List<MerchantProduct> findByFactoryId(Long factoryId);

    /**
     * 门店可见商品：商家商品库同步（sourceStoreId IS NULL）+ 本门店新建（sourceStoreId = storeId）。
     * 不含其它门店新建的商品（2027-01-01，LC-APP-GOODS-STORE-SCOPE-0101）。
     */
    @Query("SELECT p FROM MerchantProduct p WHERE p.factoryId = :factoryId "
            + "AND (p.sourceStoreId IS NULL OR p.sourceStoreId = :storeId)")
    List<MerchantProduct> findByFactoryVisibleToStore(@Param("factoryId") Long factoryId,
                                                      @Param("storeId") Long storeId);

    /** 在架商品按门店可见口径过滤（App 选品池 / 开单选品共用）。 */
    @Query("SELECT p FROM MerchantProduct p WHERE p.status = :status "
            + "AND (p.sourceStoreId IS NULL OR p.sourceStoreId = :storeId)")
    List<MerchantProduct> findByStatusVisibleToStore(@Param("status") String status,
                                                     @Param("storeId") Long storeId);
    List<MerchantProduct> findByFactoryIdAndType(Long factoryId, String type);
    List<MerchantProduct> findByFactoryIdAndStatus(Long factoryId, String status);
    List<MerchantProduct> findByFactoryIdAndTypeAndStatus(Long factoryId, String type, String status);
    Page<MerchantProduct> findByStatus(String status, Pageable pageable);
    Page<MerchantProduct> findByTypeAndStatus(String type, String status, Pageable pageable);
    List<MerchantProduct> findByStatus(String status);
    Page<MerchantProduct> findByCategoryIdAndStatus(Long categoryId, String status, Pageable pageable);
    List<MerchantProduct> findTop10ByStatusOrderByIdDesc(String status);

    List<MerchantProduct> findByIsHotAndStatusOrderBySortOrderAsc(Integer isHot, String status);

    List<MerchantProduct> findByIsNewAndStatusOrderBySortOrderAsc(Integer isNew, String status);

    List<MerchantProduct> findByIsRecommendAndStatusOrderBySortOrderAsc(Integer isRecommend, String status);
}
