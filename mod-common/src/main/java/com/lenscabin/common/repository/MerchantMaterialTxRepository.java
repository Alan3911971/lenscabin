package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantMaterialTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MerchantMaterialTxRepository extends JpaRepository<MerchantMaterialTransaction, Long> {
    List<MerchantMaterialTransaction> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<MerchantMaterialTransaction> findByMaterialIdOrderByCreatedAtDesc(Long materialId);
    List<MerchantMaterialTransaction> findByFactoryIdAndTypeOrderByCreatedAtDesc(Long factoryId, String type);
}
