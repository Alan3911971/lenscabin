package com.lenscabin.common.repository;

import com.lenscabin.common.entity.InboundOrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface InboundOrderItemRepository extends JpaRepository<InboundOrderItem, Long> {
    List<InboundOrderItem> findByInboundOrderId(Long inboundOrderId);
}
