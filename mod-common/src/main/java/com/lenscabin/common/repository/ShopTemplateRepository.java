package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface ShopTemplateRepository extends JpaRepository<ShopTemplate, Long> {
    List<ShopTemplate> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<ShopTemplate> findByStoreIdAndTemplateType(Long storeId, String templateType);
}