package com.lenscabin.common.repository;

import com.lenscabin.common.entity.GroupBuyLevel;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface GroupBuyLevelRepository extends JpaRepository<GroupBuyLevel, Long> {
    List<GroupBuyLevel> findByStoreIdOrderByLevelNoAsc(Long storeId);
    List<GroupBuyLevel> findByGroupBuyIdOrderByLevelNoAsc(Long groupBuyId);
}
