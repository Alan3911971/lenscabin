package com.lenscabin.ai.agent.marketing;

import java.util.Arrays;
import java.util.List;

/**
 * 营销技能配置
 * 每个营销技能的配置信息，用于可配置的通用营销Agent
 */
public class MarketingSkillConfig {

    private String skillId;
    private String skillName;
    private String skillDescription;
    private String category;
    private String systemPrompt;
    private List<String> inputParams;
    private List<String> outputFormats;
    private int priority;

    public MarketingSkillConfig() {
    }

    public MarketingSkillConfig(String skillId, String skillName, String skillDescription,
                                String category, String systemPrompt, List<String> inputParams,
                                List<String> outputFormats, int priority) {
        this.skillId = skillId;
        this.skillName = skillName;
        this.skillDescription = skillDescription;
        this.category = category;
        this.systemPrompt = systemPrompt;
        this.inputParams = inputParams;
        this.outputFormats = outputFormats;
        this.priority = priority;
    }

    public String getSkillId() {
        return skillId;
    }

    public void setSkillId(String skillId) {
        this.skillId = skillId;
    }

    public String getSkillName() {
        return skillName;
    }

    public void setSkillName(String skillName) {
        this.skillName = skillName;
    }

    public String getSkillDescription() {
        return skillDescription;
    }

    public void setSkillDescription(String skillDescription) {
        this.skillDescription = skillDescription;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public List<String> getInputParams() {
        return inputParams;
    }

    public void setInputParams(List<String> inputParams) {
        this.inputParams = inputParams;
    }

    public List<String> getOutputFormats() {
        return outputFormats;
    }

    public void setOutputFormats(List<String> outputFormats) {
        this.outputFormats = outputFormats;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    /**
     * 构建完整系统提示词
     */
    public String buildFullSystemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位眼镜零售行业的").append(skillName).append("专家。\n\n");
        sb.append("【技能描述】\n").append(skillDescription).append("\n\n");
        sb.append("【专业能力】\n").append(systemPrompt).append("\n\n");
        sb.append("【输入参数】\n");
        if (inputParams != null && !inputParams.isEmpty()) {
            for (String param : inputParams) {
                sb.append("- ").append(param).append("\n");
            }
        }
        sb.append("\n【输出格式】\n");
        if (outputFormats != null && !outputFormats.isEmpty()) {
            for (String format : outputFormats) {
                sb.append("- ").append(format).append("\n");
            }
        }
        sb.append("\n【输出要求】\n");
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
     * 获取默认输入参数提示
     */
    public String getDefaultInputHint() {
        if (inputParams == null || inputParams.isEmpty()) {
            return "请描述您的需求";
        }
        return "请提供以下信息：" + String.join("、", inputParams);
    }

    /**
     * 构建后续建议
     */
    public List<String> buildSuggestions() {
        return Arrays.asList(
            "生成更多同类型内容",
            "针对特定平台优化",
            "结合当前促销活动调整"
        );
    }
}
