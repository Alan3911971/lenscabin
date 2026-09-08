package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 社交点赞
 *
 * 消费者对种草内容、评论的点赞。
 * targetType: REVIEW(评价), TRYON(试戴), CONTENT(门店内容), COMMENT(评论)
 */
@Data
@Entity
@Table(name = "lc_social_like", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"userId", "targetType", "targetId"})
}, indexes = {
    @Index(name = "idx_like_target", columnList = "targetType,targetId")
})
public class SocialLike {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 20)
    private String targetType;  // REVIEW, TRYON, CONTENT, COMMENT

    @Column(nullable = false)
    private Long targetId;

    @Column(updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
