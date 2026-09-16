package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * AI技能组合执行日志
 */
@Data
@Entity
@Table(name = "lc_ai_skill_combination_log")
public class SkillCombinationLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "combination_id", length = 64, nullable = false)
    private String combinationId;

    @Column(name = "store_id")
    private Long storeId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "user_input", columnDefinition = "TEXT")
    private String userInput;

    @Column(name = "final_output", columnDefinition = "TEXT")
    private String finalOutput;

    @Column(name = "step_outputs", columnDefinition = "TEXT")
    private String stepOutputs;

    @Column(length = 20)
    private String status = "PENDING";

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();
}
