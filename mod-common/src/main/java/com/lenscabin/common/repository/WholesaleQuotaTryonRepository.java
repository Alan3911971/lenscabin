package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WholesaleQuotaTryon;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface WholesaleQuotaTryonRepository extends JpaRepository<WholesaleQuotaTryon, Long> {
    Optional<WholesaleQuotaTryon> findByFactoryId(Long factoryId);
}