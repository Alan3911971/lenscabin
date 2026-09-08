package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreRolePermission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoreRolePermissionRepository extends JpaRepository<StoreRolePermission, Long> {

    List<StoreRolePermission> findByStoreIdAndRole(Long storeId, String role);

    Optional<StoreRolePermission> findByStoreIdAndRoleAndModuleKey(Long storeId, String role, String moduleKey);

    void deleteByStoreIdAndRole(Long storeId, String role);
}
