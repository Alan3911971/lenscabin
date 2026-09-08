package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Distribute;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DistributeRepository extends JpaRepository<Distribute, Long> {
    List<Distribute> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
