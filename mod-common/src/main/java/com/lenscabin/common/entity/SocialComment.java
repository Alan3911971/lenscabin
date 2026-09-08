package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 社交评论
 *
 * 消费者对种草内容、评价的回复/评论。
 */
@Data
@Entity
@Table(name = "lc_social_comment", indexes = {
    @Index(name = "idx_comment_target", columnList = "targetType,targetId"),
    @Index(name = "idx_comment_user", columnList = "userId")
})
public class SocialComment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(length = 50)
    private String userNickname;

    @Column(length = 500)
    private String userAvatar;

    @Column(nullable = false, length = 20)
    private String targetType;  // REVIEW, TRYON, CONTENT

    @Column(nullable = false)
    private Long targetId;

    /** 父评论ID（回复评论时使用） */
    private Long parentId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(length = 20)
    private String status = "SHOW";  // SHOW, HIDDEN

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
