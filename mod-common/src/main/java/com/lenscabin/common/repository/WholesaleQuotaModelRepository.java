package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WholesaleQuotaModel;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface WholesaleQuotaModelRepository extends JpaRepository<WholesaleQuotaModel, Long> {
    Optional<WholesaleQuotaModel> findByFactoryId(Long factoryId);
}