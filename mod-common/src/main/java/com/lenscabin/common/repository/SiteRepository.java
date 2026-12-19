package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Site;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface SiteRepository extends JpaRepository<Site, Long> {
    Optional<Site> findByDomain(String domain);
    List<Site> findByStatus(String status);
    List<Site> findByStoreId(Long storeId);
    List<Site> findByFactoryId(Long factoryId);
    Optional<Site> findFirstByStatus(String status);
}
