package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantSalesOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantSalesOrderRepository extends JpaRepository<MerchantSalesOrder, Long> {
    List<MerchantSalesOrder> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<MerchantSalesOrder> findByFactoryIdAndStatusOrderByCreatedAtDesc(Long factoryId, String status);
    long countByFactoryIdAndStatus(Long factoryId, String status);
}
