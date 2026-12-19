package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreConfigRepository extends JpaRepository<StoreConfig, Long> {
    List<StoreConfig> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<StoreConfig> findByStoreIdAndConfigKey(Long storeId, String configKey);
}
