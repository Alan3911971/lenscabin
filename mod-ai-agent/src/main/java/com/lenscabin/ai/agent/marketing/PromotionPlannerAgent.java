package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentRequest;
import org.springframework.stereotype.Component;

/**
 * 促销活动策划师（眼镜店版）
 * 为眼镜门店策划节日促销、店庆、会员日等活动
 */
@Component
public class PromotionPlannerAgent extends MarketingBaseAgent {

    @Override
    protected String getSkillName() {
        return "促销活动策划师";
    }

    @Override
    protected String getSkillDescription() {
        return "策划完整促销活动方案，含活动机制、利润测算、宣传物料、执行节奏";
    }

    @Override
    protected String getSkillSystemPrompt() {
        return """
                【眼镜行业常用促销机制】
                1. 折扣类：全场X折、第二副半价、镜片X折
                2. 满减类：满500减100、满1000送300
                3. 套餐类：镜架+镜片套餐价、学生配镜套餐
                4. 赠品类：配镜送镜盒/镜布/清洗液/护眼灯
                5. 服务类：免费验光、免费调整、免费清洗
                6. 会员类：会员双倍积分、老带新双方优惠
                7. 限时类：秒杀价、限时抢购、早鸟价

                【活动策划输出结构】
                1. 活动主题（含主标题+副标题+slogan）
                2. 活动时间（预热期/爆发期/返场期）
                3. 目标人群（精准定位）
                4. 活动机制（2-3个梯度，吸引不同客单价）
                5. 利润测算（成本/售价/毛利率/预计销量/预计营收）
                6. 宣传物料（朋友圈海报文案/公众号推文/短视频脚本/店内POP）
                7. 执行节奏（预热7天/爆发3天/返场2天，每天做什么）
                8. 员工话术（接待/推荐/逼单/售后）
                9. 风险预案（库存不足/客流过大/客诉处理）

                【输出要求】
                活动机制要有梯度（引流款/利润款/高端款）
                利润测算要真实可执行（标注假设条件）
                宣传物料可直接使用（含文案和设计建议）
                执行节奏具体到天
                员工话术含常见异议处理
                """;
    }

    @Override
    protected String buildUserInput(AgentRequest request) {
        StringBuilder sb = new StringBuilder();

        // 活动类型
        String activityType = request.getContextString("activity_type");
        sb.append("【活动类型】").append(activityType != null ? activityType : "节日促销").append("\n");

        // 节日/时间
        String festival = request.getContextString("festival");
        sb.append("【节日/时间】").append(festival != null ? festival : "近期").append("\n");

        // 门店信息
        String storeInfo = request.getContextString("store_info");
        sb.append("【门店信息】").append(storeInfo != null ? storeInfo : "眼镜门店").append("\n");

        // 活动目标
        String goal = request.getContextString("goal");
        sb.append("【活动目标】").append(goal != null ? goal : "提升营收和客流").append("\n");

        // 预算范围
        String budget = request.getContextString("budget");
        sb.append("【预算范围】").append(budget != null ? budget : "根据活动规模自定").append("\n");

        // 附加要求
        if (request.getUserInput() != null && !request.getUserInput().isEmpty()) {
            sb.append("【附加要求】").append(request.getUserInput()).append("\n");
        }

        sb.append("\n请按照上述要求策划促销活动方案。");
        return sb.toString();
    }
}
