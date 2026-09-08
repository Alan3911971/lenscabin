package com.lenscabin.common.repository;

import com.lenscabin.common.entity.OutboundOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface OutboundOrderRepository extends JpaRepository<OutboundOrder, Long> {
    List<OutboundOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<OutboundOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
