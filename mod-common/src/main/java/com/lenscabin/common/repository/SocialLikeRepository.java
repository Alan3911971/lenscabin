package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SocialLike;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SocialLikeRepository extends JpaRepository<SocialLike, Long> {
    long countByTargetTypeAndTargetId(String targetType, Long targetId);
    boolean existsByUserIdAndTargetTypeAndTargetId(Long userId, String targetType, Long targetId);
    Optional<SocialLike> findByUserIdAndTargetTypeAndTargetId(Long userId, String targetType, Long targetId);
    void deleteByUserIdAndTargetTypeAndTargetId(Long userId, String targetType, Long targetId);
}
