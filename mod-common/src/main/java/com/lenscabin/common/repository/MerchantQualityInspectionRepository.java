package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantQualityInspection;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantQualityInspectionRepository extends JpaRepository<MerchantQualityInspection, Long> {
    List<MerchantQualityInspection> findByWorkOrderIdOrderByCreatedAtDesc(Long workOrderId);
    List<MerchantQualityInspection> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<MerchantQualityInspection> findByFactoryIdAndInspectionTypeOrderByCreatedAtDesc(Long factoryId, String type);
}
