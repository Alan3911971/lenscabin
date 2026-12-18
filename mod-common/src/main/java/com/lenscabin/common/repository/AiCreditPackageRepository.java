package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiCreditPackage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiCreditPackageRepository extends JpaRepository<AiCreditPackage, String> {
    List<AiCreditPackage> findByEnabledTrueOrderBySortNoAsc();
}
