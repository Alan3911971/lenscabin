package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WxSendLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WxSendLogRepository extends JpaRepository<WxSendLog, Long> {
    List<WxSendLog> findByStoreIdAndAccountIdOrderByIdDesc(Long storeId, Long accountId);
    List<WxSendLog> findByStoreIdAndAccountIdAndTaskIdOrderByIdDesc(Long storeId, Long accountId, Long taskId);
    long countByStoreIdAndAccountIdAndStatus(Long storeId, Long accountId, String status);
    boolean existsByAccountIdAndContactNameAndStatus(Long accountId, String contactName, String status);
}
