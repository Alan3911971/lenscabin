package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaTryon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface StoreQuotaTryonRepository extends JpaRepository<StoreQuotaTryon, Long> {
    Optional<StoreQuotaTryon> findByStoreId(Long storeId);

    /**
     * 原子加试戴次数：数据库侧自增，避免并发回调重复入账时丢次/超发。
     */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaTryon t SET t.balance = COALESCE(t.balance, 0) + :amt, " +
           "t.totalRecharged = COALESCE(t.totalRecharged, 0) + :amt WHERE t.storeId = :storeId")
    int addBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Integer amt);

    /**
     * 原子扣试戴次数：WHERE 里带余额门槛，影响 0 行 = 余额不足或门店无额度行。
     * 调用方必须以返回行数判定成败，不得「扣不到就放行」——那等于白嫖。
     */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaTryon t SET t.balance = COALESCE(t.balance, 0) - :amt, " +
           "t.totalConsumed = COALESCE(t.totalConsumed, 0) + :amt " +
           "WHERE t.storeId = :storeId AND COALESCE(t.balance, 0) >= :amt")
    int deductBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Integer amt);

    /**
     * 试戴成功后退还超预估的部分（原子自增，防止并发覆盖）。
     */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaTryon t SET t.balance = COALESCE(t.balance, 0) + :amt, " +
           "t.totalConsumed = CASE WHEN COALESCE(t.totalConsumed, 0) >= :amt " +
           "                       THEN COALESCE(t.totalConsumed, 0) - :amt ELSE 0 END " +
           "WHERE t.storeId = :storeId")
    int refundBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Integer amt);

    /**
     * 原生 SQL 读余额：addBalanceAtomic 是 JPQL 批量更新，会绕过一级缓存，
     * 此时用 findByStoreId() 可能拿到更新前的旧实体，必须走原生查询重新落库读取。
     */
    @Query(value = "SELECT COALESCE(balance, 0) FROM lc_store_quota_tryon WHERE store_id = :storeId",
           nativeQuery = true)
    Long readBalance(@Param("storeId") Long storeId);
}
