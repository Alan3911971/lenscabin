package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PrescriptionPackage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PrescriptionPackageRepository extends JpaRepository<PrescriptionPackage, Long> {
    List<PrescriptionPackage> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<PrescriptionPackage> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
