package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionMember;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface FissionMemberRepository extends JpaRepository<FissionMember, Long> {
    Optional<FissionMember> findByUserIdAndPlanId(Long userId, Long planId);
    Optional<FissionMember> findByUserId(Long userId);
    Optional<FissionMember> findByOrderNo(String orderNo);
    List<FissionMember> findByPromoterIdOrderByJoinedAtDesc(Long promoterId);
    List<FissionMember> findByStoreId(Long storeId);
}
