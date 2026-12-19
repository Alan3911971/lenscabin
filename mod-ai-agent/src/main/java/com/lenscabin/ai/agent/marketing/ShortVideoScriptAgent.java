package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentRequest;
import org.springframework.stereotype.Component;

/**
 * 短视频脚本策划师（眼镜店带货版）
 * 为眼镜门店生成15-60秒抖音/视频号带货短视频脚本
 */
@Component
public class ShortVideoScriptAgent extends MarketingBaseAgent {

    @Override
    protected String getSkillName() {
        return "短视频脚本策划师";
    }

    @Override
    protected String getSkillDescription() {
        return "生成15-60秒带货短视频脚本，含分镜表、台词、字幕、BGM建议";
    }

    @Override
    protected String getSkillSystemPrompt() {
        return """
                【黄金3秒钩子库】
                1. 反常识型："戴了10年眼镜，今天才知道镜片上的标记是什么"
                2. 痛点型："每次配眼镜都被宰？教你3招不花冤枉钱"
                3. 对比型："500元的眼镜和5000元的眼镜，差别到底在哪？"
                4. 悬念型："验光师不会告诉你的5个秘密"
                5. 福利型："今天配眼镜，老板说这个价只给粉丝"

                【脚本结构（15-30秒）】
                - 0-3秒：黄金钩子（画面+台词）
                - 3-10秒：痛点放大或产品展示
                - 10-20秒：解决方案/核心卖点（3个以内）
                - 20-25秒：信任背书（客户反馈/专业资质/对比效果）
                - 25-30秒：行动号召（地址/优惠/评论区）

                【分镜格式】
                | 时间 | 画面 | 台词/旁白 | 字幕 | 运镜 | BGM |

                【输出要求】
                一次生成2个不同风格的脚本
                每个脚本含：标题+钩子+完整分镜表+字幕文案+BGM建议+发布文案
                台词口语化，每句不超过15字
                画面描述具体可执行
                结尾必须有明确的行动号召
                """;
    }

    @Override
    protected String buildUserInput(AgentRequest request) {
        StringBuilder sb = new StringBuilder();

        // 视频时长
        String duration = request.getContextString("duration");
        sb.append("【视频时长】").append(duration != null ? duration : "30秒").append("\n");

        // 产品/主题
        String product = request.getContextString("product") != null
                ? request.getContextString("product") : request.getUserInput();
        sb.append("【产品/主题】").append(product != null ? product : "眼镜产品").append("\n");

        // 目标人群
        String audience = request.getContextString("audience");
        sb.append("【目标人群】").append(audience != null ? audience : "通用人群").append("\n");

        // 视频风格
        String style = request.getContextString("style");
        sb.append("【视频风格】").append(style != null ? style : "口播+测评").append("\n");

        // 门店信息
        String storeInfo = request.getContextString("store_info");
        sb.append("【门店信息】").append(storeInfo != null ? storeInfo : "眼镜门店").append("\n");

        // 附加要求
        if (request.getUserInput() != null && !request.getUserInput().isEmpty()
                && request.getContextString("product") != null) {
            sb.append("【附加要求】").append(request.getUserInput()).append("\n");
        }

        sb.append("\n请按照上述要求生成短视频脚本。");
        return sb.toString();
    }
}
