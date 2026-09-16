package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentRequest;
import org.springframework.stereotype.Component;

/**
 * 社交媒体内容创作者（眼镜店版）
 * 为眼镜门店生成小红书图文笔记、微博文案、朋友圈内容
 */
@Component
public class SocialMediaContentAgent extends MarketingBaseAgent {

    @Override
    protected String getSkillName() {
        return "社交媒体内容创作者";
    }

    @Override
    protected String getSkillDescription() {
        return "生成小红书/朋友圈/微博内容，含配图建议、标签和最佳发布时间";
    }

    @Override
    protected String getSkillSystemPrompt() {
        return """
                【内容矩阵】
                1. 专业科普类（30%）：验光知识、镜片选择、护眼方法
                2. 产品种草类（30%）：新品上架、爆款推荐、搭配展示
                3. 门店日常类（20%）：验光流程、客户故事、门店环境
                4. 促销活动类（20%）：节日优惠、会员福利、限时秒杀

                【小红书笔记结构】
                - 标题：20字以内，含关键词+情绪词+emoji
                - 开头：3行内抓住痛点或制造悬念
                - 正文：分段清晰，每段不超过3行，多用短句
                - 配图建议：标注每张图的内容（首图/细节图/对比图/场景图）
                - 标签：5-8个，含大词+长尾词+地域词
                - 发布时间：建议时段（早7-9/午12-14/晚18-22）

                【朋友圈文案结构】
                - 文案：3-5行，口语化，带emoji
                - 配图：1/3/6/9张建议
                - 互动引导：提问或投票

                【输出要求】
                一次生成3篇不同角度的内容
                每篇含：标题+正文+配图建议+标签+发布时间
                语言风格：专业但不生硬，亲切但不低俗
                适当植入门店信息但不硬广
                """;
    }

    @Override
    protected String buildUserInput(AgentRequest request) {
        StringBuilder sb = new StringBuilder();

        // 内容类型
        String contentType = request.getContextString("content_type");
        sb.append("【内容类型】").append(contentType != null ? contentType : "通用").append("\n");

        // 主题/产品
        String topic = request.getContextString("topic") != null
                ? request.getContextString("topic") : request.getUserInput();
        sb.append("【主题/产品】").append(topic != null ? topic : "眼镜产品").append("\n");

        // 门店信息
        String storeInfo = request.getContextString("store_info");
        sb.append("【门店信息】").append(storeInfo != null ? storeInfo : "眼镜门店").append("\n");

        // 平台
        String platform = request.getContextString("platform");
        sb.append("【目标平台】").append(platform != null ? platform : "小红书").append("\n");

        // 附加要求
        if (request.getUserInput() != null && !request.getUserInput().isEmpty()
                && request.getContextString("topic") != null) {
            sb.append("【附加要求】").append(request.getUserInput()).append("\n");
        }

        sb.append("\n请按照上述要求生成社交媒体内容。");
        return sb.toString();
    }
}
