package com.lenscabin.ai.agent.marketing;

import com.lenscabin.common.entity.AiMarketingSkill;
import com.lenscabin.common.repository.AiMarketingSkillRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.List;

/**
 * 营销技能数据初始化器
 * 在应用启动时将硬编码的50个技能配置同步到数据库
 */
@Slf4j
@Component
public class MarketingSkillDataInitializer {

    @Autowired
    private AiMarketingSkillRepository skillRepository;

    @Autowired
    private MarketingSkillRegistry skillRegistry;

    private static final ObjectMapper JSON = new ObjectMapper();

    @PostConstruct
    public void init() {
        log.info("开始初始化营销技能数据到数据库...");
        List<MarketingSkillConfig> skills = skillRegistry.getAllSkills();
        int created = 0;
        int updated = 0;

        for (MarketingSkillConfig config : skills) {
            try {
                AiMarketingSkill entity = skillRepository.findBySkillId(config.getSkillId()).orElse(null);
                if (entity == null) {
                    entity = new AiMarketingSkill();
                    entity.setSkillId(config.getSkillId());
                    created++;
                } else {
                    updated++;
                }
                entity.setSkillName(config.getSkillName());
                entity.setSkillDescription(config.getSkillDescription());
                entity.setCategory(config.getCategory());
                entity.setSystemPrompt(config.getSystemPrompt());
                entity.setInputParams(toJson(config.getInputParams()));
                entity.setOutputFormats(toJson(config.getOutputFormats()));
                entity.setPriority(config.getPriority());
                entity.setStatus(1);
                skillRepository.save(entity);
            } catch (Exception e) {
                log.error("同步营销技能失败: {} - {}", config.getSkillId(), e.getMessage());
            }
        }

        log.info("营销技能数据初始化完成: 新增{}个, 更新{}个", created, updated);
    }

    private String toJson(Object obj) {
        try {
            return JSON.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }
}
