package com.lenscabin.common.repository;
import com.lenscabin.common.entity.ContentItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ContentItemRepository extends JpaRepository<ContentItem, Long> {
    List<ContentItem> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<ContentItem> findByStoreIdAndStatus(Long storeId, String status);
}