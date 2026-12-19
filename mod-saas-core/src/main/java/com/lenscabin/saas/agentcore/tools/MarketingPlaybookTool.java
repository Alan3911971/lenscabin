package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 营销打法库（只读，不查库）。
 *
 * ── 为什么需要这个工具 ────────────────────────────────────────────
 * 门店说「帮我推广」，模型最常干的事就是写一段「满 300 减 50」然后群发。
 * 那不是营销，那是发广告 —— 发完掉粉、被拉黑，还没人上门。
 * 眼镜零售真正有效的钩子来自**需求周期**（度数变化、镜片老化、耗材耗尽），
 * 不是折扣。这个工具把行业里真正跑得动的 10 种打法固化下来，
 * 让模型从「抄广告语」变成「选对打法」。
 *
 * ── 内容口径（合规）──────────────────────────────────────────────
 * 禁止出现「治愈/恢复视力/降低度数」这类功效承诺 —— 眼镜不是医疗器械，
 * 说了就是虚假宣传。文案要点里已写死这条禁忌。
 */
@Component
public class MarketingPlaybookTool implements AgentTool {

    @Override
    public String name() {
        return "marketing_playbook";
    }

    @Override
    public String description() {
        return "返回眼镜门店可用的营销打法库（10 种，含适用人群、推荐通道、文案要点、禁忌）。"
                + "goal 可传 WAKE(唤醒) / REPURCHASE(复购) / REFERRAL(裂变) / CLEARANCE(清库存) / "
                + "CARE(服务关怀) / ALL。选打法前先用这个，不要自己编营销方式。";
    }

    @Override
    public String argsExample() {
        return "{\"goal\":\"REPURCHASE\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    /** key｜名称｜人群 preset｜通道｜时机｜要点｜禁忌 */
    private static final String[][] BOOK = {
            {"REPURCHASE_REMIND", "配镜周期复查", "REPURCHASE",
                    "短信/公众号（能叫出名字）",
                    "上次配镜满 365 天当月",
                    "提醒「镜片用满一年会有细微划痕、度数也可能变了，来免费复查一次」，复查免费、换镜再谈",
                    "不许说「该换眼镜了」——像催单；不许承诺「戴了度数不涨」"},
            {"SLEEPING_WAKE", "沉睡唤醒", "SLEEPING",
                    "微信个人号（泛触达）/短信",
                    "工作日 10:00-11:30 或 19:00-20:30",
                    "给一个「只对老客」的低门槛理由：免费清洗+镜架调校+验光，不谈价格",
                    "不许群发「全场5折」；沉睡客最反感被当流量"},
            {"POINTS_VALUE", "积分权益兑现", "HIGH_VALUE",
                    "公众号/短信",
                    "积分即将过期前 15 天",
                    "告诉他「你有 X 积分，可以换镜布/护理液/验光券」，把积分变成实物感知",
                    "不许伪造积分数量，必须来自数据库真实值"},
            {"LEVEL_BENEFIT", "等级权益告知", "HIGH_VALUE",
                    "公众号",
                    "等级刚升级或差一单升级时",
                    "「再消费 X 元升金卡，全年免费调校+优先加工」，用增量门槛而不是折扣",
                    "不许承诺未配置的权益"},
            {"CARE_AFTER_SALE", "售后关怀", "ALL",
                    "微信个人号",
                    "配镜后 7 天 / 30 天",
                    "问佩戴是否适应、镜架有没有压鼻梁，附带免费调校邀约。这条不带任何促销",
                    "不许夹带优惠券，关怀就是关怀"},
            {"CONSUMABLE_REBUY", "耗材复购", "REPURCHASE",
                    "微信个人号/公众号",
                    "上次购买护理液/镜布/防雾喷雾后 45-60 天",
                    "按耗材消耗周期提醒补货，可打包「护理套装」",
                    "不许把日抛隐形当月抛卖，这是违规"},
            {"TRYON_TO_STORE", "试戴舱到店转化", "NEW",
                    "微信个人号/公众号",
                    "试戴后 24-48 小时内（热度未退）",
                    "「你在试戴舱试过的那副 XX 还在，到店可以再试一次并看实物镜片」，给专属到店理由",
                    "不许说「线上同款更便宜」——把客人往线上推"},
            {"NEW_ARRIVAL", "新品上新", "ALL",
                    "公众号/微信个人号",
                    "上新首周",
                    "讲清材质/工艺差异（如超轻钛架、防蓝光镀膜），配真实到店可看的理由",
                    "不许用「爆款/网红同款」这类无信息量的词"},
            {"REFERRAL", "老带新", "HIGH_VALUE",
                    "微信个人号（私聊而非群发）",
                    "客人刚取镜、满意度最高时",
                    "「带朋友来配镜，你和朋友各得一次免费验光+镜架保养」，奖励用服务不用现金",
                    "不许做三级分销；不许承诺返现"},
            {"CLEARANCE", "库存清仓", "ALL",
                    "微信个人号/公众号",
                    "换季前 3-4 周，工作日",
                    "讲清「型号停产后配件供应会变」，给型号+数量，不虚构原价",
                    "不许虚构原价划线价；不许把临期当新品"}
    };

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String goal = nvl(args.get("goal")).toUpperCase();
        if ("—".equals(goal) || goal.isEmpty()) goal = "ALL";

        StringBuilder sb = new StringBuilder();
        sb.append("【营销打法库】共 ").append(BOOK.length).append(" 种，按需求周期选，不是按折扣力度选。\n");
        if (!"ALL".equals(goal)) {
            sb.append("当前筛选 goal=").append(goal).append("（其余打法用 goal=ALL 查）\n");
        }

        int shown = 0;
        for (String[] b : BOOK) {
            if (!"ALL".equals(goal) && !matches(b[0], goal)) continue;
            shown++;
            sb.append('\n').append(shown).append(". ").append(b[1]).append("  [key=").append(b[0]).append("]\n");
            sb.append("   人群：preset=").append(b[2]).append("｜通道：").append(b[3]).append('\n');
            sb.append("   时机：").append(b[4]).append('\n');
            sb.append("   怎么打：").append(b[5]).append('\n');
            sb.append("   禁忌：").append(b[6]).append('\n');
        }
        if (shown == 0) {
            sb.append("没有匹配 goal=").append(goal).append(" 的打法，请传 ALL。\n");
        }

        sb.append("\n【选打法的方法】\n");
        sb.append("先看门店数据里哪个人群最大、离需求最近：\n");
        sb.append("· 有大量配镜超一年的 → REPURCHASE_REMIND（复购最强，别浪费在打折上）\n");
        sb.append("· 会员少但微信好友多 → CARE_AFTER_SALE / SLEEPING_WAKE 走个人号泛触达\n");
        sb.append("· 库存压着不动 → CLEARANCE，但要先查库存有没有真实滞销款\n");
        sb.append("· 刚做完试戴的多 → TRYON_TO_STORE\n");
        sb.append("⚠ 一次只推一种打法。同时推三种，门店一个都执行不了。\n");
        return sb.toString();
    }

    /** goal → 匹配哪些打法 key */
    private boolean matches(String key, String goal) {
        switch (goal) {
            case "WAKE":
                return key.startsWith("SLEEPING") || key.startsWith("CARE") || key.startsWith("POINTS");
            case "REPURCHASE":
                return key.startsWith("REPURCHASE") || key.startsWith("CONSUMABLE") || key.startsWith("TRYON");
            case "REFERRAL":
                return key.startsWith("REFERRAL") || key.startsWith("LEVEL");
            case "CLEARANCE":
                return key.startsWith("CLEARANCE") || key.startsWith("NEW_ARRIVAL");
            case "CARE":
                return key.startsWith("CARE") || key.startsWith("LEVEL") || key.startsWith("POINTS");
            default:
                return true;
        }
    }
}
