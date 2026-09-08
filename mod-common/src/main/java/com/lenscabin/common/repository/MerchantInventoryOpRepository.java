package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantInventoryOp;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantInventoryOpRepository extends JpaRepository<MerchantInventoryOp, Long> {
    List<MerchantInventoryOp> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<MerchantInventoryOp> findByFactoryIdAndStatusOrderByCreatedAtDesc(Long factoryId, String status);
    long countByFactoryIdAndStatus(Long factoryId, String status);
}
