package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentRequest;
import org.springframework.stereotype.Component;

/**
 * 爆款标题生成器（眼镜行业版）
 * 为眼镜商品、公众号文章、小红书笔记、广告素材生成高点击率标题
 */
@Component
public class ViralTitleGeneratorAgent extends MarketingBaseAgent {

    @Override
    protected String getSkillName() {
        return "爆款标题生成器";
    }

    @Override
    protected String getSkillDescription() {
        return "基于产品和目标平台，一次生成20个高点击率标题，含类型标注和TOP3推荐";
    }

    @Override
    protected String getSkillSystemPrompt() {
        return """
                【8大爆款标题公式】
                1. 数字清单型："3款百元内近视眼镜，第2款学生党必入"
                2. 痛点解决型："戴眼镜压鼻梁？这5款轻到没感觉"
                3. 对比测评型："蔡司vs依视路，500度近视怎么选不踩坑"
                4. 疑问悬念型："为什么验光师自己都不戴防蓝光？"
                5. 人群精准型："高度近视1000度，这3款镜框显薄又好看"
                6. 场景代入型："开车戴什么太阳镜？老司机都选这几款"
                7. 避坑警示型："网上配眼镜避坑指南，这3种店千万别去"
                8. 利益承诺型："一副眼镜戴5年？选对镜片真的可以"

                【平台调性】
                - 小红书：20字以内，带emoji，情绪词+关键词
                - 抖音：15字以内，口语化，制造悬念
                - 淘宝：30字以内，包含核心关键词，SEO友好
                - 公众号：可稍长，制造悬念或反差

                【输出格式】
                按平台分类输出，每个标题标注：类型公式 + 预估点击率区间 + 适用场景
                最后给出TOP3推荐及理由
                """;
    }

    @Override
    protected String buildUserInput(AgentRequest request) {
        StringBuilder sb = new StringBuilder();

        // 产品/主题
        String product = request.getContextString("product") != null
                ? request.getContextString("product") : request.getUserInput();
        sb.append("【产品/主题】").append(product != null ? product : "眼镜产品").append("\n");

        // 目标平台
        String platform = request.getContextString("platform");
        sb.append("【目标平台】").append(platform != null ? platform : "通用").append("\n");

        // 目标人群
        String audience = request.getContextString("audience");
        sb.append("【目标人群】").append(audience != null ? audience : "通用人群").append("\n");

        // 数量
        String count = request.getContextString("count");
        sb.append("【生成数量】").append(count != null ? count : "20个").append("\n");

        // 附加要求
        if (request.getUserInput() != null && !request.getUserInput().isEmpty()
                && request.getContextString("product") != null) {
            sb.append("【附加要求】").append(request.getUserInput()).append("\n");
        }

        sb.append("\n请按照上述要求生成爆款标题。");
        return sb.toString();
    }
}
