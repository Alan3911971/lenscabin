package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface ImageAssetRepository extends JpaRepository<ImageAsset, Long> {
    List<ImageAsset> findByStoreIdAndCategoryOrderByCreatedAtDesc(Long storeId, String category);
    List<ImageAsset> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}