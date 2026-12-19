package com.lenscabin.common.repository;

import com.lenscabin.common.entity.CustomerProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CustomerProfileRepository extends JpaRepository<CustomerProfile, Long> {
    Optional<CustomerProfile> findByOpenid(String openid);
    Optional<CustomerProfile> findByUnionId(String unionId);
    Optional<CustomerProfile> findByPhone(String phone);
    List<CustomerProfile> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<CustomerProfile> findByOpenidIsNotNull();
    List<CustomerProfile> findByOpenidIsNotNullAndNicknameContaining(String nickname);
}
