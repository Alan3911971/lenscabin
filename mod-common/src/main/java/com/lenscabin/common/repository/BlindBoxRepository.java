package com.lenscabin.common.repository;

import com.lenscabin.common.entity.BlindBox;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BlindBoxRepository extends JpaRepository<BlindBox, Long> {
    List<BlindBox> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<BlindBox> findByStoreIdAndStatus(Long storeId, String status);
    long countByStoreIdAndStatus(Long storeId, String status);
}
