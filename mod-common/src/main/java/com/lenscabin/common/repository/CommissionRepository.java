package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface CommissionRepository extends JpaRepository<Commission, Long> {
    List<Commission> findByStoreIdAndPeriod(Long storeId, String period);
    List<Commission> findByGuideIdOrderByCreatedAtDesc(Long guideId);
}