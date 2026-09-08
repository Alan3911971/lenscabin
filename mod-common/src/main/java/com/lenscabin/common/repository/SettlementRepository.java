package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface SettlementRepository extends JpaRepository<Settlement, Long> {
    List<Settlement> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}