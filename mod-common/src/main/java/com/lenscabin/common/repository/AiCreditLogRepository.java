package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiCreditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AiCreditLogRepository extends JpaRepository<AiCreditLog, Long> {

    List<AiCreditLog> findTop50ByStoreIdOrderByIdDesc(Long storeId);

    /**
     * 回填 token 用：取该店某动作最近一条扣分流水。
     * charge 发生在调用之前，那时还没有 token，只能等调用完再补到这一行上。
     */
    AiCreditLog findFirstByStoreIdAndActionKeyAndRefTypeOrderByIdDesc(Long storeId, String actionKey, String refType);

    List<AiCreditLog> findTop200ByStoreIdOrderByIdDesc(Long storeId);

    /**
     * 全平台积分入账流水（充值 / 赠送），按时间倒序。
     * 采购记录页「积分充值」视图用：一次拿到所有门店的入账记录。
     */
    List<AiCreditLog> findTop300ByRefTypeInOrderByIdDesc(List<String> refTypes);

    /** 对账用：某店流水合计，应等于账户 balance */
    @Query("SELECT COALESCE(SUM(l.changeAmount), 0) FROM AiCreditLog l WHERE l.storeId = :storeId")
    Long sumChangeByStoreId(@Param("storeId") Long storeId);

    /** 某动作的消耗合计，用于看哪个功能最吃积分 */
    @Query("SELECT COALESCE(SUM(-l.changeAmount), 0) FROM AiCreditLog l " +
           "WHERE l.storeId = :storeId AND l.refType = 'CONSUME'")
    Long sumConsumedByStoreId(@Param("storeId") Long storeId);
}
