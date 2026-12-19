package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StockInLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StockInLogRepository extends JpaRepository<StockInLog, Long> {
    List<StockInLog> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
