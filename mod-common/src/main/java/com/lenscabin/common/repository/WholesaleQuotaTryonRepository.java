package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WholesaleQuotaTryon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface WholesaleQuotaTryonRepository extends JpaRepository<WholesaleQuotaTryon, Long> {
    Optional<WholesaleQuotaTryon> findByFactoryId(Long factoryId);

    @Modifying
    @Transactional
    @Query("UPDATE WholesaleQuotaTryon t SET t.balance = COALESCE(t.balance, 0) + :amt, " +
           "t.totalPurchased = COALESCE(t.totalPurchased, 0) + :amt WHERE t.factoryId = :factoryId")
    int addBalanceAtomic(@Param("factoryId") Long factoryId, @Param("amt") Integer amt);

    @Query(value = "SELECT COALESCE(balance, 0) FROM lc_wholesale_quota_tryon WHERE factory_id = :factoryId",
           nativeQuery = true)
    Long readBalance(@Param("factoryId") Long factoryId);
}