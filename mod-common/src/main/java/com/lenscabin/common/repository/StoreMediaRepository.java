package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreMediaRepository extends JpaRepository<StoreMedia, Long> {
    List<StoreMedia> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
