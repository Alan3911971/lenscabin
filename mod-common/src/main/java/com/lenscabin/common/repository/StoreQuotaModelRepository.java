package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaModel;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface StoreQuotaModelRepository extends JpaRepository<StoreQuotaModel, Long> {
    Optional<StoreQuotaModel> findByStoreId(Long storeId);
}
