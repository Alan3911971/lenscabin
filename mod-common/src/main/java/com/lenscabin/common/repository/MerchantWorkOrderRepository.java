package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantWorkOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantWorkOrderRepository extends JpaRepository<MerchantWorkOrder, Long> {
    List<MerchantWorkOrder> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<MerchantWorkOrder> findByFactoryIdAndStatusOrderByCreatedAtDesc(Long factoryId, String status);
    long countByFactoryIdAndStatus(Long factoryId, String status);
    List<MerchantWorkOrder> findByFactoryIdAndSourceStoreIdOrderByCreatedAtDesc(Long factoryId, Long storeId);
}
