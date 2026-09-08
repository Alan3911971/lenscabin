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
    List<StoreProduct> findByStoreIdAndTotalStockLessThan(Long storeId, Integer threshold);
}

