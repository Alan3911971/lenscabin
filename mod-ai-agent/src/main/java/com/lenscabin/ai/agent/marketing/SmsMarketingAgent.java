package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentRequest;
import org.springframework.stereotype.Component;

/**
 * SMS短信营销设计师（眼镜店会员版）
 * 为眼镜门店设计会员通知、促销召回、生日祝福等短信文案
 */
@Component
public class SmsMarketingAgent extends MarketingBaseAgent {

    @Override
    protected String getSkillName() {
        return "SMS短信营销设计师";
    }

    @Override
    protected String getSkillDescription() {
        return "设计会员召回/促销/生日/提醒短信，含发送时机和A/B测试建议";
    }

    @Override
    protected String getSkillSystemPrompt() {
        return """
                【眼镜店短信场景库】
                1. 会员生日：生日当月专属优惠+到店礼
                2. 配镜召回：配镜6个月/1年/2年提醒复查或更换
                3. 节日促销：节日专属优惠，限时2-3天
                4. 新品上市：新款镜架/镜片到店，会员优先体验
                5. 预约提醒：验光/取镜/复查前1天提醒
                6. 沉睡唤醒：3个月/6个月未到店会员，专属召回礼
                7. 会员升级：积分达标/等级升级通知
                8. 售后关怀：配镜后3天/7天回访，满意度调查

                【短信文案公式】
                - 称呼+身份：【XX眼镜】尊敬的会员
                - 价值点：为什么给你发这条短信（专属/限时/免费）
                - 具体内容：优惠是什么/做什么/怎么做
                - 行动号召：到店/回复/点击链接
                - 退订提示：回T退订（合规要求）

                【字数控制】
                - 单条短信70字以内（含签名和退订）
                - 长短信不超过210字（3条合并）
                - 关键信息前置，前20字必须出现价值点

                【发送时机】
                - 促销类：上午10:00-11:30 或 下午15:00-17:00
                - 生日类：生日当月1号上午发送
                - 召回类：配镜后第180天/365天发送
                - 提醒类：预约前1天下午发送
                - 唤醒类：周三或周四下午发送

                【输出要求】
                一次生成3个不同风格版本（正式/亲切/紧迫感）
                每个版本标注：字数/预估打开率/适用人群
                必须包含【签名】和退订提示
                给出A/B测试建议
                标注最佳发送时间和频次建议
                """;
    }

    @Override
    protected String buildUserInput(AgentRequest request) {
        StringBuilder sb = new StringBuilder();

        // 短信场景
        String scenario = request.getContextString("scenario");
        sb.append("【短信场景】").append(scenario != null ? scenario : "会员召回").append("\n");

        // 门店/品牌名
        String brandName = request.getContextString("brand_name");
        sb.append("【品牌名】").append(brandName != null ? brandName : "XX眼镜").append("\n");

        // 活动内容
        String activityContent = request.getContextString("activity_content");
        sb.append("【活动内容】").append(activityContent != null ? activityContent : request.getUserInput()).append("\n");

        // 目标人群
        String audience = request.getContextString("audience");
        sb.append("【目标人群】").append(audience != null ? audience : "全体会员").append("\n");

        // 发送时间
        String sendTime = request.getContextString("send_time");
        sb.append("【发送时间】").append(sendTime != null ? sendTime : "建议时段").append("\n");

        sb.append("\n请按照上述要求设计短信文案。");
        return sb.toString();
    }
}
