package com.lenscabin.common.repository;

import com.lenscabin.common.entity.OutboundOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface OutboundOrderRepository extends JpaRepository<OutboundOrder, Long> {
    List<OutboundOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<OutboundOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);

    /** 2026-12-26（LC-INV-MENU-1226）：商家管理员视角要看全部门店的出库单 */
    List<OutboundOrder> findAllByOrderByCreatedAtDesc();

    /** 2027-01-01（LC-AUTO-OUTBOUND-0101）：按关联订单号做自动出库幂等判据 */
    List<OutboundOrder> findByRelatedOrderNo(String relatedOrderNo);
}
