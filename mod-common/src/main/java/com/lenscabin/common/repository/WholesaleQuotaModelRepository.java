package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WholesaleQuotaModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface WholesaleQuotaModelRepository extends JpaRepository<WholesaleQuotaModel, Long> {
    Optional<WholesaleQuotaModel> findByFactoryId(Long factoryId);

    /** 原子加批发额度：避免「读-改-写」在并发确认下丢额度 */
    @Modifying
    @Transactional
    @Query("UPDATE WholesaleQuotaModel m SET m.balance = COALESCE(m.balance, 0) + :amt, " +
           "m.totalPurchased = COALESCE(m.totalPurchased, 0) + :amt WHERE m.factoryId = :factoryId")
    int addBalanceAtomic(@Param("factoryId") Long factoryId, @Param("amt") Long amt);

    /** 原子扣批发额度：影响 0 行表示余额不足，调用方必须拒绝 */
    @Modifying
    @Transactional
    @Query("UPDATE WholesaleQuotaModel m SET m.balance = m.balance - :amt, " +
           "m.totalDistributed = COALESCE(m.totalDistributed, 0) + :amt " +
           "WHERE m.factoryId = :factoryId AND m.balance >= :amt")
    int deductBalanceAtomic(@Param("factoryId") Long factoryId, @Param("amt") Long amt);

    @Query(value = "SELECT COALESCE(balance, 0) FROM lc_wholesale_quota_model WHERE factory_id = :factoryId",
           nativeQuery = true)
    Long readBalance(@Param("factoryId") Long factoryId);
}