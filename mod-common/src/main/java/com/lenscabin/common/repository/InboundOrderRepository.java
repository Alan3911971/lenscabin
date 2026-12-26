package com.lenscabin.common.repository;

import com.lenscabin.common.entity.InboundOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface InboundOrderRepository extends JpaRepository<InboundOrder, Long> {
    List<InboundOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<InboundOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);

    /** 2026-12-26（LC-INV-MENU-1226）：商家管理员视角要看全部门店的入库单 */
    List<InboundOrder> findAllByOrderByCreatedAtDesc();
}
