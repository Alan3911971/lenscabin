package com.lenscabin.common.repository;

import com.lenscabin.common.entity.InboundOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface InboundOrderRepository extends JpaRepository<InboundOrder, Long> {
    List<InboundOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<InboundOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
