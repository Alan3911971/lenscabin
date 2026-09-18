package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PlatformAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlatformAccountRepository extends JpaRepository<PlatformAccount, Long> {
    Optional<PlatformAccount> findByStoreIdAndPlatform(Long storeId, String platform);
    List<PlatformAccount> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<PlatformAccount> findByStoreIdOrderByPlatformAsc(Long storeId);
    List<PlatformAccount> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
