package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SiteBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface SiteBalanceRepository extends JpaRepository<SiteBalance, Long> {
    Optional<SiteBalance> findBySiteId(Long siteId);
}
