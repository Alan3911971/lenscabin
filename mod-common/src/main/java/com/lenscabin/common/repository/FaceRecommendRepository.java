package com.lenscabin.common.repository;

import com.lenscabin.common.entity.FaceRecommend;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FaceRecommendRepository extends JpaRepository<FaceRecommend, Long> {
    List<FaceRecommend> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<FaceRecommend> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
