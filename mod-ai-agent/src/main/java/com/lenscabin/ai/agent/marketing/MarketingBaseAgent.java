package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.BaseAgentPlugin;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 营销技能基类
 * 提供通用的营销文案生成能力，包含系统提示词构建和输出格式化
 */
@Slf4j
public abstract class MarketingBaseAgent extends BaseAgentPlugin {

    /**
     * 获取营销技能名称
     */
    protected abstract String getSkillName();

    /**
     * 获取营销技能描述
     */
    protected abstract String getSkillDescription();

    /**
     * 获取该技能的系统提示词
     */
    protected abstract String getSkillSystemPrompt();

    /**
     * 构建用户输入（从 request 中提取参数）
     */
    protected abstract String buildUserInput(AgentRequest request);

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("营销技能[{}]开始处理: storeId={}, userInput={}",
                getSkillName(), request.getStoreId(), request.getUserInput());

        // 1. 边界校验（流水线步骤间传递跳过校验，避免AI输出的否定句等被误拦）
        if (!request.isSkipBoundaryCheck()) {
            AgentResponse boundaryCheck = checkInternalBoundary(request);
            if (boundaryCheck != null) {
                return boundaryCheck;
            }
        }

        // 2. 构建系统提示词
        String systemPrompt = buildSystemPrompt(request);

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
        response.setSuggestions(buildSuggestions(request));

        log.info("营销技能[{}]处理完成", getSkillName());
        return response;
    }

    /**
     * 构建完整系统提示词
     */
    protected String buildSystemPrompt(AgentRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位眼镜零售行业的").append(getSkillName()).append("专家。\n\n");
        sb.append("【技能描述】\n").append(getSkillDescription()).append("\n\n");
        sb.append("【专业能力】\n").append(getSkillSystemPrompt()).append("\n\n");
        sb.append("【输出要求】\n");
        sb.append("1. 输出内容必须专业、实用、可直接使用\n");
        sb.append("2. 适当使用emoji和分段，提升可读性\n");
        sb.append("3. 关键信息用加粗或列表形式突出\n");
        sb.append("4. 结尾给出1-2条执行建议\n");
        sb.append("5. 不使用绝对化用语（最好、第一、100%）\n");
        sb.append("6. 不制造健康焦虑，不虚假承诺\n\n");
        sb.append("【行业背景】\n");
        sb.append("眼镜行业核心产品：近视眼镜、防蓝光眼镜、渐进多焦点、太阳镜、隐形眼镜\n");
        sb.append("核心人群：学生、上班族、高度近视、中老年、司机、儿童\n");
        sb.append("核心品牌：蔡司、依视路、明月、万新、暴龙、陌森\n");
        sb.append("核心场景：验光配镜、护眼科普、时尚搭配、促销活动\n");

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

    /**
     * 构建后续建议
     */
    protected List<String> buildSuggestions(AgentRequest request) {
        List<String> suggestions = new ArrayList<>();
        suggestions.add("生成更多同类型内容");
        suggestions.add("针对特定平台优化");
        suggestions.add("结合当前促销活动调整");
        return suggestions;
    }

    @Override
    public String getAgentType() {
        return "MARKETING_" + getSkillName().toUpperCase();
    }

    @Override
    public String getAgentName() {
        return getSkillName();
    }

    @Override
    public String getDescription() {
        return getSkillDescription();
    }

    @Override
    public String getCategory() {
        return "营销技能";
    }

    @Override
    public String getSystemPrompt() {
        return buildSystemPrompt(new AgentRequest());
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
        capabilities.add("标题优化");
        return capabilities;
    }
}
