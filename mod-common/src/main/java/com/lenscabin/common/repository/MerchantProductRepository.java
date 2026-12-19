package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantProduct;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.List;

public interface MerchantProductRepository extends JpaRepository<MerchantProduct, Long>, JpaSpecificationExecutor<MerchantProduct> {
    List<MerchantProduct> findByFactoryId(Long factoryId);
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
