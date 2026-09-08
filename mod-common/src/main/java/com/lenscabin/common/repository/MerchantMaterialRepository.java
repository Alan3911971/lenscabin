package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantMaterial;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MerchantMaterialRepository extends JpaRepository<MerchantMaterial, Long> {
    List<MerchantMaterial> findByFactoryIdOrderByCategoryAsc(Long factoryId);
    List<MerchantMaterial> findByFactoryIdAndCategoryOrderByMaterialNameAsc(Long factoryId, String category);
    Optional<MerchantMaterial> findByFactoryIdAndMaterialCode(Long factoryId, String materialCode);
    List<MerchantMaterial> findByFactoryIdAndCurrentStockLessThanEqualAndMinStockGreaterThan(Long factoryId, int stock, int minStock);
}
