package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaTryon;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface StoreQuotaTryonRepository extends JpaRepository<StoreQuotaTryon, Long> {
    Optional<StoreQuotaTryon> findByStoreId(Long storeId);
}
