package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreWechatConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreWechatConfigRepository extends JpaRepository<StoreWechatConfig, Long> {
    Optional<StoreWechatConfig> findByStoreId(Long storeId);
    List<StoreWechatConfig> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreWechatConfig> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}