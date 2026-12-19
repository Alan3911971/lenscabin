package com.lenscabin.ai.agent.marketing;

import com.lenscabin.common.entity.SkillCombination;
import com.lenscabin.common.repository.SkillCombinationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 技能组合数据初始化器
 * 预置常用的技能组合
 */
@Slf4j
@Component
public class SkillCombinationDataInitializer {

    @Autowired
    private SkillCombinationRepository combinationRepository;

    private static final ObjectMapper JSON = new ObjectMapper();

    @PostConstruct
    public void init() {
        log.info("开始初始化技能组合数据...");
        int created = 0;

        // 组合1：爆款内容生产流水线
        created += createIfNotExists("content_pipeline", "爆款内容生产流水线",
                "从选题到发布的完整内容生产流程，一键生成高质量营销内容",
                "内容营销",
                buildSteps(
                        step("creative_ideas", "选题策划", "为以下需求生成3个内容选题：\n{userInput}"),
                        step("viral_title", "标题生成", "根据以下内容生成5个爆款标题：\n{lastOutput}"),
                        step("social_content", "正文创作", "根据以下标题和选题，创作完整的小红书种草文案：\n{lastOutput}\n\n原始需求：{userInput}"),
                        step("marketing_psychology", "发布优化", "分析以下文案的营销心理学效果，并给出发布优化建议：\n{lastOutput}")
                ));

        // 组合2：促销活动全流程
        created += createIfNotExists("promotion_full", "促销活动全流程策划",
                "从活动策划到推广的完整促销活动方案，覆盖策划、文案、推广全流程",
                "促销活动",
                buildSteps(
                        step("promotion_planner", "活动策划", "为以下需求策划完整的促销活动方案：\n{userInput}"),
                        step("viral_title", "宣传标题", "根据以下促销活动方案，生成5个宣传标题：\n{lastOutput}"),
                        step("social_content", "推广文案", "根据以下促销活动方案和标题，创作小红书和公众号推广文案：\n{lastOutput}"),
                        step("ads_creative", "广告创意", "根据以下促销活动方案，生成信息流广告创意（标题+描述+图片建议）：\n{step_0_output}")
                ));

        // 组合3：新品上市营销方案
        created += createIfNotExists("new_product_launch", "新品上市营销方案",
                "新品上市的完整营销方案，从市场分析到推广执行",
                "产品营销",
                buildSteps(
                        step("competitor_profile", "竞品分析", "分析以下新品的竞品情况：\n{userInput}"),
                        step("pricing_strategy", "定价策略", "根据以下竞品分析，为新品制定定价策略：\n{lastOutput}"),
                        step("marketing_plan", "营销规划", "根据以下定价策略，制定新品上市营销规划：\n{lastOutput}"),
                        step("kol_koc", "KOL合作", "根据以下营销规划，制定KOL/KOC合作方案：\n{lastOutput}")
                ));

        // 组合4：用户增长闭环
        created += createIfNotExists("growth_loop", "用户增长闭环方案",
                "从获客到留存的完整用户增长方案，覆盖拉新、激活、留存、推荐全流程",
                "用户增长",
                buildSteps(
                        step("lead_magnet", "获客钩子", "为以下产品设计获客钩子（Lead Magnet）：\n{userInput}"),
                        step("free_tool_growth", "免费工具", "根据以下获客钩子，设计免费工具增长方案：\n{lastOutput}"),
                        step("churn_prevention", "留存策略", "根据以下增长方案，制定用户流失预警与挽回策略：\n{lastOutput}"),
                        step("viral_referral", "裂变推荐", "根据以下留存策略，设计裂变推荐系统：\n{lastOutput}")
                ));

        // 组合5：SEO内容矩阵
        created += createIfNotExists("seo_content_matrix", "SEO内容矩阵构建",
                "从关键词研究到内容创作的完整SEO内容矩阵方案",
                "SEO优化",
                buildSteps(
                        step("seo_audit", "SEO诊断", "对以下网站进行SEO诊断：\n{userInput}"),
                        step("site_architecture", "站点架构", "根据以下SEO诊断，优化站点架构：\n{lastOutput}"),
                        step("programmatic_seo", "批量内容", "根据以下站点架构，规划批量SEO内容：\n{lastOutput}"),
                        step("schema_markup", "结构化数据", "为以下内容规划Schema结构化数据标记：\n{lastOutput}")
                ));

        log.info("技能组合数据初始化完成: 新增{}个", created);
    }

    private int createIfNotExists(String combinationId, String name, String description,
                                    String category, String steps) {
        if (combinationRepository.findByCombinationId(combinationId).isPresent()) {
            return 0;
        }
        try {
            SkillCombination combination = new SkillCombination();
            combination.setCombinationId(combinationId);
            combination.setName(name);
            combination.setDescription(description);
            combination.setCategory(category);
            combination.setSteps(steps);
            combination.setStatus(1);
            combinationRepository.save(combination);
            log.info("创建技能组合: {} ({})", name, combinationId);
            return 1;
        } catch (Exception e) {
            log.error("创建技能组合失败: {} - {}", name, e.getMessage());
            return 0;
        }
    }

    private String buildSteps(Map<String, Object>... steps) {
        try {
            return JSON.writeValueAsString(List.of(steps));
        } catch (Exception e) {
            return "[]";
        }
    }

    private Map<String, Object> step(String skillId, String name, String inputTemplate) {
        Map<String, Object> step = new HashMap<>();
        step.put("skillId", skillId);
        step.put("name", name);
        step.put("inputTemplate", inputTemplate);
        return step;
    }
}
