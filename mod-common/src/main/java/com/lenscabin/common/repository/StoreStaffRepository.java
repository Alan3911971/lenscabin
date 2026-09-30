package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreStaff;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreStaffRepository extends JpaRepository<StoreStaff, Long> {
    Optional<StoreStaff> findByUsernameAndStoreId(String username, Long storeId);
    Optional<StoreStaff> findByUsername(String username);
    Optional<StoreStaff> findByPhone(String phone);
    List<StoreStaff> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreStaff> findByStoreIdOrderByIdAsc(Long storeId);
}
