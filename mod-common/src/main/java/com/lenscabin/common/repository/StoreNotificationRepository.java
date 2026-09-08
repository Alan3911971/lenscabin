package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreNotificationRepository extends JpaRepository<StoreNotification, Long> {
    List<StoreNotification> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreNotification> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}