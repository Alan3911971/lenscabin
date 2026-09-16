package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.BaseAgentPlugin;
import com.lenscabin.ai.core.DraftWriter;
import com.lenscabin.ai.service.MediaParseService;
import com.lenscabin.saas.service.ModelRouterService;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 可配置的通用营销Agent
 * 通过MarketingSkillConfig配置动态支持50个营销技能，避免每个技能一个Java类
 */
@Slf4j
public class ConfigurableMarketingAgent extends BaseAgentPlugin {

    private final MarketingSkillConfig config;

    public ConfigurableMarketingAgent(MarketingSkillConfig config) {
        this.config = config;
    }

    /**
     * 手动注入Spring依赖（因为Agent是通过new创建的，不是Spring Bean）
     */
    public void setDependencies(ModelRouterService modelRouterService,
                                 DraftWriter draftWriter,
                                 MediaParseService mediaParseService) {
        this.modelRouterService = modelRouterService;
        this.draftWriter = draftWriter;
        this.mediaParseService = mediaParseService;
    }

    public MarketingSkillConfig getConfig() {
        return config;
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("营销技能[{}]开始处理: storeId={}, userInput={}",
                config.getSkillName(), request.getStoreId(), request.getUserInput());

        // 1. 边界校验（流水线步骤间传递跳过校验，避免AI输出的否定句等被误拦）
        if (!request.isSkipBoundaryCheck()) {
            AgentResponse boundaryCheck = checkInternalBoundary(request);
            if (boundaryCheck != null) {
                return boundaryCheck;
            }
        }

        // 2. 构建系统提示词
        String systemPrompt = config.buildFullSystemPrompt();

        // 3. 构建用户输入
        String userInput = buildUserInput(request);

        // 4. 调用 AI 模型（max_tokens=600，规避OmniRoute对长生成的15秒限流）
        String aiReply = callAiModel(request, systemPrompt, userInput, 600);

        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_EMPTY", "AI模型返回为空，请稍后重试");
        }

        // 5. 构建响应
        AgentResponse response = new AgentResponse();
        response.setSuccess(true);
        response.setMessage(aiReply);
        response.setRawAiReply(aiReply);
        response.setTokensUsed(request.getMaxTokens());
        response.setSuggestions(config.buildSuggestions());

        log.info("营销技能[{}]处理完成", config.getSkillName());
        return response;
    }

    /**
     * 构建用户输入
     */
    protected String buildUserInput(AgentRequest request) {
        StringBuilder sb = new StringBuilder();

        // 用户原始输入
        if (request.getUserInput() != null && !request.getUserInput().isEmpty()) {
            sb.append("【用户需求】\n").append(request.getUserInput()).append("\n\n");
        }

        // 如果输入为空，给出默认提示
        if (sb.length() == 0) {
            sb.append(config.getDefaultInputHint());
        }

        return sb.toString();
    }

    /**
     * 边界校验
     */
    protected AgentResponse checkInternalBoundary(AgentRequest request) {
        if (request.getUserInput() == null || request.getUserInput().isEmpty()) {
            // 允许空输入，使用默认参数
            return null;
        }

        String input = request.getUserInput().toLowerCase();
        List<String> blockedKeywords = Arrays.asList(
                "政治", "色情", "赌博", "毒品", "暴力", "恐怖",
                "最好的", "第一品牌", "100%有效", "根治近视", "治愈近视"
        );

        for (String keyword : blockedKeywords) {
            if (input.contains(keyword)) {
                log.warn("营销技能输入被拦截: keyword={}, input={}", keyword, request.getUserInput());
                return AgentResponse.blocked("输入包含敏感或违规内容：" + keyword);
            }
        }

        return null;
    }

    @Override
    public String getAgentType() {
        return "MARKETING_" + config.getSkillId().toUpperCase();
    }

    @Override
    public String getIcon() {
        String category = config.getCategory();
        if (category == null) return "📊";
        switch (category) {
            case "文案与内容": return "✍️";
            case "转化与落地页": return "📝";
            case "SEO与搜索": return "🔍";
            case "广告与投放": return "💰";
            case "增长与留存": return "📈";
            case "定价与优惠": return "🎯";
            case "销售与渠道": return "🤝";
            case "其他营销": return "🌐";
            default: return "📊";
        }
    }

    @Override
    public String getAgentName() {
        return config.getSkillName();
    }

    @Override
    public String getDescription() {
        return config.getSkillDescription();
    }

    @Override
    public String getCategory() {
        return "营销技能-" + config.getCategory();
    }

    @Override
    public String getSystemPrompt() {
        return config.buildFullSystemPrompt();
    }

    @Override
    public String getDraftTableName() {
        // 营销技能不需要草稿表
        return null;
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        // 营销技能不涉及业务数据修改，返回空列表
        return new ArrayList<>();
    }

    @Override
    public List<String> getAllowedCapabilities() {
        List<String> capabilities = new ArrayList<>();
        capabilities.add("文案生成");
        capabilities.add("内容策划");
        capabilities.add("活动策划");
        capabilities.add("数据分析");
        return capabilities;
    }
}
