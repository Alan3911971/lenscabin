package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PrintTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PrintTemplateRepository extends JpaRepository<PrintTemplate, Long> {

    List<PrintTemplate> findByStoreIdOrderByDocTypeAsc(Long storeId);

    List<PrintTemplate> findByStoreIdAndDocTypeOrderByCreatedAtDesc(Long storeId, String docType);

    Optional<PrintTemplate> findByStoreIdAndDocTypeAndIsDefaultTrue(Long storeId, String docType);

    List<PrintTemplate> findByStoreIdAndStatusOrderByDocTypeAsc(Long storeId, String status);
}
