package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SitePayConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SitePayConfigRepository extends JpaRepository<SitePayConfig, Long> {
    Optional<SitePayConfig> findBySiteId(Long siteId);
}
