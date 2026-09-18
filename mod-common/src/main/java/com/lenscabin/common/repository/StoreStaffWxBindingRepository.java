package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreStaffWxBinding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoreStaffWxBindingRepository extends JpaRepository<StoreStaffWxBinding, Long> {
    Optional<StoreStaffWxBinding> findByOpenidAndWxAppidAndStatus(String openid, String wxAppid, String status);
    Optional<StoreStaffWxBinding> findByStaffIdAndStoreIdAndStatus(Long staffId, Long storeId, String status);
    List<StoreStaffWxBinding> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    boolean existsByOpenidAndWxAppidAndStatus(String openid, String wxAppid, String status);
}
