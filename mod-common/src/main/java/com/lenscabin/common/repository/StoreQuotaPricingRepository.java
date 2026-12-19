package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaPricing;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface StoreQuotaPricingRepository extends JpaRepository<StoreQuotaPricing, Long> {
    Optional<StoreQuotaPricing> findByFactoryIdAndQuotaType(Long factoryId, String quotaType);
    java.util.List<StoreQuotaPricing> findByFactoryId(Long factoryId);
}
