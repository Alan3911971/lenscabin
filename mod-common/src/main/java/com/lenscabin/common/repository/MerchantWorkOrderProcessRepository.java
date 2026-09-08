package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantWorkOrderProcess;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantWorkOrderProcessRepository extends JpaRepository<MerchantWorkOrderProcess, Long> {
    List<MerchantWorkOrderProcess> findByWorkOrderIdOrderByProcessSeqAsc(Long workOrderId);
    List<MerchantWorkOrderProcess> findByWorkOrderIdAndStatus(Long workOrderId, String status);
}
