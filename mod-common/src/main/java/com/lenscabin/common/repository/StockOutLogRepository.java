package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StockOutLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StockOutLogRepository extends JpaRepository<StockOutLog, Long> {
    List<StockOutLog> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
