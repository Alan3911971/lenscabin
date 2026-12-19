package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SocialComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SocialCommentRepository extends JpaRepository<SocialComment, Long> {
    List<SocialComment> findByTargetTypeAndTargetIdAndStatusOrderByCreatedAtAsc(
            String targetType, Long targetId, String status);
    List<SocialComment> findByTargetTypeOrderByCreatedAtDesc(String targetType);
    long countByTargetTypeAndTargetId(String targetType, Long targetId);
}
