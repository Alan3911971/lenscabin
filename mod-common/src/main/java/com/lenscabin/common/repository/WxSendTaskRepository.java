package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WxSendTask;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WxSendTaskRepository extends JpaRepository<WxSendTask, Long> {
    List<WxSendTask> findByStoreIdOrderByIdDesc(Long storeId);
    List<WxSendTask> findByStoreIdAndAccountIdOrderByIdDesc(Long storeId, Long accountId);
    long countByStoreIdAndAccountIdAndStatus(Long storeId, Long accountId, String status);
}
