package com.lenscabin.common.repository;

import com.lenscabin.common.entity.GuideProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface GuideProfileRepository extends JpaRepository<GuideProfile, Long> {
    List<GuideProfile> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<GuideProfile> findByStaffId(Long staffId);
    Optional<GuideProfile> findByTryonDeviceId(Long tryonDeviceId);
    List<GuideProfile> findByStoreIdAndStatus(Long storeId, String status);
    long countByStoreIdAndStatus(Long storeId, String status);
}

