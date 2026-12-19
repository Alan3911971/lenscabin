package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_content_item")
public class ContentItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(length=200) private String title;
    @Column(columnDefinition="TEXT") private String content;
    @Column(length=20) private String contentType; // ARTICLE/VIDEO/IMAGE
    @Column(length=20) private String status="DRAFT"; // DRAFT/REVIEWING/APPROVED/PUBLISHED
    @Column(length=500) private String videoUrl;
    @Column(length=500) private String coverImage;
    private Long agentTaskId; // 关联 AI Agent 任务
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime publishedAt;
}