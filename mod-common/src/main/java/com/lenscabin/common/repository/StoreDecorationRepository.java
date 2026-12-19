package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreDecoration;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreDecorationRepository extends JpaRepository<StoreDecoration, Long> {
    List<StoreDecoration> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreDecoration> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}