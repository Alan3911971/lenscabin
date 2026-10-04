package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreStaffWxBinding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoreStaffWxBindingRepository extends JpaRepository<StoreStaffWxBinding, Long> {
    Optional<StoreStaffWxBinding> findByOpenidAndWxAppidAndStatus(String openid, String wxAppid, String status);
    Optional<StoreStaffWxBinding> findByStaffIdAndStoreIdAndStatus(Long staffId, Long storeId, String status);
    List<StoreStaffWxBinding> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    /** 某团队已绑定成员（团队 key 存于 wx_appid，如 TEAM:wechat） */
    List<StoreStaffWxBinding> findByStoreIdAndWxAppidAndStatusOrderByIdDesc(Long storeId, String wxAppid, String status);
    boolean existsByOpenidAndWxAppidAndStatus(String openid, String wxAppid, String status);
}
