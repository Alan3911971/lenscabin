package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreContent;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreContentRepository extends JpaRepository<StoreContent, Long> {
    List<StoreContent> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreContent> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<StoreContent> findByStoreIdAndContentTypeOrderByCreatedAtDesc(Long storeId, String contentType);
}