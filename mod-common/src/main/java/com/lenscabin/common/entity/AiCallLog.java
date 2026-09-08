package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_ai_call_log")
public class AiCallLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId;

    @Column(length = 100)
    private String modelName;    // AI 模型名称

    @Column(length = 50)
    private String callType;     // tryon, recommend, analysis

    @Column(nullable = false, precision = 10, scale = 4)
    private BigDecimal cost;     // 调用费用

    @Column(columnDefinition = "TEXT")
    private String requestBody;

    @Column(columnDefinition = "TEXT")
    private String responseBody;

    @Column(length = 20)
    private String status = "SUCCESS"; // SUCCESS, FAILED

    private LocalDateTime createdAt = LocalDateTime.now();
}
