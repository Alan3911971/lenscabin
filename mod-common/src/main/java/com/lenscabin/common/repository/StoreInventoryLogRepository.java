package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreInventoryLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface StoreInventoryLogRepository extends JpaRepository<StoreInventoryLog, Long> {
    List<StoreInventoryLog> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreInventoryLog> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);

    /** 2027-01-01（LC-AUTO-OUTBOUND-0101）：明细层去重，排除已按同订单号出过库的商品 */
    @Query("SELECT DISTINCT l.frameId FROM StoreInventoryLog l "
            + "WHERE l.storeId = :storeId AND l.operationType = 'OUTBOUND' "
            + "AND l.remark LIKE CONCAT('%', :orderNo, '%')")
    List<Long> findOutboundProductIdsByStoreAndOrderNo(@Param("storeId") Long storeId,
                                                       @Param("orderNo") String orderNo);
}