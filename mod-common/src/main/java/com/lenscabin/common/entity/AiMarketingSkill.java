package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * AI营销技能配置
 */
@Data
@Entity
@Table(name = "lc_ai_marketing_skill")
public class AiMarketingSkill {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "skill_id", length = 64, unique = true, nullable = false)
    private String skillId;

    @Column(name = "skill_name", length = 128, nullable = false)
    private String skillName;

    @Column(name = "skill_description", length = 512)
    private String skillDescription;

    @Column(length = 64, nullable = false)
    private String category;

    @Column(name = "system_prompt", columnDefinition = "TEXT")
    private String systemPrompt;

    @Column(name = "input_params", columnDefinition = "TEXT")
    private String inputParams;

    @Column(name = "output_formats", columnDefinition = "TEXT")
    private String outputFormats;

    private Integer priority = 1;

    private Integer status = 1;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
