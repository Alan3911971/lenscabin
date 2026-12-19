package com.lenscabin.common.repository;

import com.lenscabin.common.entity.TryonMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TryonMediaRepository extends JpaRepository<TryonMedia, Long> {
    List<TryonMedia> findByStoreIdOrderBySortOrderAscCreatedAtDesc(Long storeId);
    List<TryonMedia> findByStoreIdAndStatusOrderBySortOrderAscCreatedAtDesc(Long storeId, String status);
    List<TryonMedia> findByStoreIdAndMediaTypeAndStatusOrderBySortOrderAscCreatedAtDesc(Long storeId, String mediaType, String status);
}
