package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SiteUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.List;

@Repository
public interface SiteUserRepository extends JpaRepository<SiteUser, Long> {
    Optional<SiteUser> findBySiteIdAndUsername(Long siteId, String username);
    Optional<SiteUser> findBySiteIdAndEmail(Long siteId, String email);
    Optional<SiteUser> findByUsernameAndRole(String username, String role);
    Optional<SiteUser> findBySiteIdAndRole(Long siteId, String role);
    Optional<SiteUser> findFirstBySiteIdAndRole(Long siteId, String role);
    Optional<SiteUser> findFirstByUsernameAndRole(String username, String role);
    Optional<SiteUser> findByPhone(String phone);
    Optional<SiteUser> findByUsername(String username);
}
