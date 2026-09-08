package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantBomItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantBomItemRepository extends JpaRepository<MerchantBomItem, Long> {
    List<MerchantBomItem> findByFactoryId(Long factoryId);
    List<MerchantBomItem> findByBomCode(String bomCode);
}
