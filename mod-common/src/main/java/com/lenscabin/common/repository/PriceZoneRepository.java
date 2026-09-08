package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PriceZone;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PriceZoneRepository extends JpaRepository<PriceZone, Long> {
    List<PriceZone> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<PriceZone> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
