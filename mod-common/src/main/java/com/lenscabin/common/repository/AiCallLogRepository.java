package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiCallLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface AiCallLogRepository extends JpaRepository<AiCallLog, Long> {
    List<AiCallLog> findBySiteIdOrderByCreatedAtDesc(Long siteId);
}
