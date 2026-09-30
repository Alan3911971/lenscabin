package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface StoreMemberRepository extends JpaRepository<StoreMember, Long>, JpaSpecificationExecutor<StoreMember> {
    List<StoreMember> findByStoreId(Long storeId);
    Optional<StoreMember> findByStoreIdAndPhone(Long storeId, String phone);
    Optional<StoreMember> findByStoreIdAndWechatOpenid(Long storeId, String wechatOpenid);
    Optional<StoreMember> findByStoreIdAndUserId(Long storeId, Long userId);
    List<StoreMember> findByStoreIdAndChannel(Long storeId, String channel);
    List<StoreMember> findByUserId(Long userId);
    // ===== PH1-21 数据报表: 客流量 =====
    long countByStoreIdAndCreatedAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    long countByStoreIdAndLastVisitAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
}
