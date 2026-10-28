package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 生成营销方案卡 + 直接产出待确认发送单。
 *
 * ── 为什么把「出方案」和「建发送单」合成一个工具 ──────────────────────
 * 原来的四步链路是 圈人→选打法→出方案→建单，实测下来模型几乎走不完：
 * 单轮 5~12s，四步加收尾要 5~6 轮，网关一拥挤就撞墙钟，
 * 结果就是方案写得很漂亮、最后一轮的发送单没生成 —— 闭环断在最值钱的那一步。
 * 这四步里真正需要模型判断的只有「圈人」和「写文案」；
 * 「选哪个通道、生成什么格式的发送单」是确定性的，交给代码最稳。
 * 合成后：segment_audience（1 轮）→ draft_campaign（1 轮）→ FINAL（1 轮），
 * 三轮收敛，且不改文案就不用再跑一遍。
 *
 * ── 为什么不直接发送 ─────────────────────────────────────────────
 * 这个工具本身不是 dangerous，但它往 ctx.pending 里塞的是**待确认卡片**，
 * 不触发任何真实发送。真正执行要走独立的确认接口（见 MerchantAiMarketingController）。
 * 闸门在代码层，不在提示词层。
 *
 * ── 合规口径 ─────────────────────────────────────────────────────
 * 依据《广告法》第十七条（非医疗机构不得宣称疾病治疗功能）与第九条（绝对化用语）。
 * 眼镜属于一般商品，「治疗近视/恢复视力/降低度数/摘掉眼镜」均为违规表述。
 */
@Component
public class DraftCampaignTool implements AgentTool {

    /** 医疗功效类宣称 —— 触发即打回 */
    private static final String[] MEDICAL_CLAIMS = {
            "治愈", "治疗", "疗效", "恢复视力", "提升视力", "降低度数", "降度数",
            "摘掉眼镜", "摘镜", "矫正近视", "防控近视", "逆转近视", "改善近视"
    };

    /** 绝对化用语 —— 《广告法》第九条明令禁止 */
    private static final String[] ABSOLUTE_TERMS = {
            "最好", "最佳", "第一品牌", "全国第一", "国家级", "世界级", "顶级",
            "100%", "百分百", "永久", "永不", "绝对"
    };

    private final WechatMassTool wechatMassTool;
    private final SendMessageTool sendMessageTool;

    public DraftCampaignTool(WechatMassTool wechatMassTool, SendMessageTool sendMessageTool) {
        this.wechatMassTool = wechatMassTool;
        this.sendMessageTool = sendMessageTool;
    }

    @Override
    public String name() {
        return "draft_campaign";
    }

    @Override
    public String description() {
        return "出营销方案并生成待确认发送单（唯一能产出发送单的工具）。"
                + "channel 决定走哪条通道：微信个人号 / 公众号 / 短信。"
                + "它会自动做广告法合规检查，不通过会打回让你改文案；通过后会直接生成待店长确认的发送单。"
                + "本工具不会真的发送任何内容。";
    }

    @Override
    public String argsExample() {
        return "{\"playbook\":\"SLEEPING_WAKE\",\"audience\":\"沉睡90天以上老客\",\"audienceSize\":4,"
                + "\"channel\":\"微信个人号\",\"content\":\"王哥，镜架戴久了容易变形压鼻梁，这周到店里免费帮您调校顺便清洗，不收费用\",\"timing\":\"工作日10点-11点半\",\"expectation\":\"预计回复2-3人，到店1-2人\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        String playbook = nvl(args.get("playbook"));
        String audience = nvl(args.get("audience"));
        String rawChannel = nvl(args.get("channel"));
        String content = nvl(args.get("content"));
        String timing = nvl(args.get("timing"));
        String expectation = nvl(args.get("expectation"));
        String channel = normalizeChannel(rawChannel);

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if ("—".equals(content) || content.length() < 10) {
            errors.add("文案为空或太短，必须写出真实可发的一段话（至少 10 字）");
        }
        if (content.length() > 300) {
            warnings.add("文案 " + content.length() + " 字偏长，微信/短信里建议压到 150 字内");
        }
        // 通道没识别出来时要早说，否则最后一步才发现白干
        if (rawChannel.isEmpty() || "—".equals(rawChannel)) {
            errors.add("channel 为空。必须写明走哪条通道：微信个人号 / 公众号 / 短信");
        } else if (channel == null) {
            errors.add("channel「" + rawChannel + "」识别不了。只能写：微信个人号 / 公众号 / 短信");
        }
        if ("—".equals(audience) || audience.isEmpty()) {
            errors.add("audience 为空。必须写清打的是哪批人（名称 + 人数）");
        }

        // 医疗功效宣称 —— 硬错，必须改
        for (String w : MEDICAL_CLAIMS) {
            if (content.contains(w)) {
                errors.add("出现医疗功效宣称「" + w + "」：《广告法》第十七条，眼镜不得宣称治疗/矫正近视。"
                        + "改成「复查度数」「镜片老化影响清晰度」这类客观描述");
            }
        }
        // 绝对化用语 —— 《广告法》第九条
        for (String w : ABSOLUTE_TERMS) {
            if (content.contains(w)) {
                errors.add("出现绝对化用语「" + w + "」：《广告法》第九条禁止。删掉或改成「本店常用」「较」等留有余地的说法");
            }
        }

        // 行动指令：没有下一步动作的营销文案等于白写
        boolean hasAction = content.contains("到店") || content.contains("来店") || content.contains("回复")
                || content.contains("预约") || content.contains("领取") || content.contains("联系");
        if (content.length() >= 10 && !hasAction) {
            warnings.add("文案里没有明确的下一步动作（到店/回复/预约/领取），客人看完不知道要干什么");
        }
        if ("—".equals(expectation) || expectation.isEmpty()) {
            warnings.add("没写预期效果。至少要给一个可验证的数字（预计到店 X 人 / 预计回复 X 人）");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("【方案卡").append(errors.isEmpty() ? "·合规检查通过" : "·未通过").append("】\n");
        sb.append("打法：").append(playbook).append('\n');
        sb.append("人群：").append(audience);
        int size = toInt(args.get("audienceSize"), -1);
        if (size > 0) sb.append("（").append(size).append(" 人）");
        sb.append('\n');
        sb.append("通道：").append(rawChannel).append('\n');
        sb.append("时机：").append(timing).append('\n');
        sb.append("预期：").append(expectation).append('\n');
        sb.append("文案：").append(content).append('\n');

        if (!errors.isEmpty()) {
            sb.append("\n✗ 必须修改（这些发出去会被处罚/投诉）：\n");
            for (String e : errors) sb.append("  · ").append(e).append('\n');
            sb.append("改完文案后重新调用 draft_campaign，才会生成发送单。\n");
            return sb.toString();
        }

        // ── 校验通过：直接在代码层构造待确认发送单 ──
        // 模型不参与「怎么建单」，它只负责把文案和人群说清楚。
        String confirmText;
        String toolName;
        Map<String, Object> pendingArgs = new LinkedHashMap<>();
        if ("WECHAT_MASS".equals(channel)) {
            toolName = WechatMassTool.NAME;
            String groupFilter = nvl(args.get("groupFilter"));
            if ("—".equals(groupFilter)) groupFilter = "";
            pendingArgs.put("audience", audience);
            pendingArgs.put("content", content);
            pendingArgs.put("groupFilter", groupFilter);
            if (args.get("accountId") != null) pendingArgs.put("accountId", args.get("accountId"));
        } else {
            toolName = SendMessageTool.NAME;
            pendingArgs.put("channel", channel);
            pendingArgs.put("audience", audience);
            pendingArgs.put("content", content);
        }

        try {
            AgentTool target = WechatMassTool.NAME.equals(toolName) ? wechatMassTool : sendMessageTool;
            confirmText = target.confirmText(pendingArgs, ctx);
        } catch (AgentTool.NonRetryable e) {
            // 通道本身不可用（如邮件通道为空）：如实说卡在哪，绝不假装建了单
            sb.append("\n✗ 发送单没生成：").append(e.getMessage()).append('\n');
            sb.append("换一条通道（微信个人号 / 公众号 / 短信）重写文案后再调用。\n");
            return sb.toString();
        } catch (Exception e) {
            sb.append("\n✗ 发送单生成失败：").append(e.getMessage()).append('\n');
            return sb.toString();
        }

        // 防重复：同一工具已有待确认单就不再塞第二张
        boolean dup = false;
        for (AgentToolContext.PendingAction p : ctx.pending) {
            if (toolName.equals(p.tool)) dup = true;
        }
        if (!dup) {
            ctx.pending.add(new AgentToolContext.PendingAction(toolName, pendingArgs, confirmText));
        }

        sb.append("\n✓ 已生成待确认发送单（不会自动发送，需店长在页面上点确认）\n");
        sb.append("────────────────\n").append(confirmText).append('\n');
        sb.append("────────────────\n");
        if (!warnings.isEmpty()) {
            sb.append("\n△ 建议改进（不拦，但会影响效果）：\n");
            for (String w : warnings) sb.append("  · ").append(w).append('\n');
        }
        sb.append("\n下一步：直接输出 FINAL，把上面这套方案讲给店长，并说明需要他点确认。\n");
        return sb.toString();
    }

    /**
     * 把模型可能写的各种中文说法归一化成通道标识。
     * 顺序很重要：必须先判「公众号」，否则「公众号」里含「微信」会被误判成个人号。
     */
    private String normalizeChannel(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String s = raw.toUpperCase();
        if (s.contains("公众号") || s.contains("服务号") || s.equals("MP")) return "MP";
        if (s.contains("个人号") || s.contains("微信") || s.contains("WECHAT")) return "WECHAT_MASS";
        if (s.contains("短信") || s.equals("SMS")) return "SMS";
        if (s.contains("邮件") || s.contains("邮箱") || s.equals("EMAIL")) return "EMAIL";
        return null;
    }

    private int toInt(Object o, int def) {
        if (o == null) return def;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** 供外部复用文案校验规则 */
    public static boolean hasMedicalClaim(String content) {
        for (String w : MEDICAL_CLAIMS) {
            if (content != null && content.contains(w)) return true;
        }
        return false;
    }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
