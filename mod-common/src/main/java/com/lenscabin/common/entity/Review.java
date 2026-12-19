package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_review")
public class Review {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId;

    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false)
    private Long userId;

    @Column(length = 50)
    private String userNickname;

    @Column(nullable = false)
    private Integer rating;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(length = 500)
    private String images;

    @Column(length = 20)
    private String status = "SHOW";

    @Column(length = 20)
    private String lensType;

    @Column(length = 20)
    private String refractiveIndex;

    @Column
    private Boolean hasPrescriptionService;

    @Column(length = 500)
    private String merchantReply;

    @Column
    private LocalDateTime merchantReplyAt;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
