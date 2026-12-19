package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 客服会话消息（user=顾客 / ai=AI客服 / human=人工客服）
 */
@Data
@Entity
@Table(name = "lc_cs_message",
       indexes = {
           @Index(name = "idx_cs_msg_session", columnList = "sessionId,createdAt")
       })
public class CsMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long sessionId;

    /** user / ai / human */
    @Column(nullable = false, length = 10)
    private String sender;

    /** text / image / video */
    @Column(nullable = false, length = 10)
    private String type = "text";

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    /** 图片/视频消息的完整URL */
    @Column(columnDefinition = "TEXT")
    private String mediaUrl;

    private LocalDateTime createdAt = LocalDateTime.now();
}
