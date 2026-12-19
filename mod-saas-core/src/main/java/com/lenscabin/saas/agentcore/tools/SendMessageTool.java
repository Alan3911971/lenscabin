package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 会员侧消息推送（高危，只登记不执行）：公众号 / 短信 / 邮件。
 *
 * 三条通道合并成一个工具，是因为它们对模型的区别只有「发给谁」，
 * 参数完全一样（文案 + 人群）。合成一个能少一个工具位，模型少一次选错的机会。
 *
 * ── 每个通道的真实天花板必须在确认单上写明 ────────────────────────
 * 公众号：只有关注了公众号、且 wechat_openid 有值的会员才收得到（当前 10/16）。
 *        客服消息受「48 小时内互动过」限制，超窗口会返回 45015；模板消息需服务号报备模板。
 * 短信  ：需要服务商账号（阿里云/腾讯云），没配就是「未开通」，不许显示成发送成功。
 * 邮件  ：会员表**没有 email 列**，收件人恒为 0 —— 这条通道目前是空的，必须直说。
 */
@Component
public class SendMessageTool implements AgentTool {

    public static final String NAME = "send_message";


    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "【高危·需人工确认】给会员发公众号消息 / 短信 / 邮件。channel 必填：MP(公众号) / SMS(短信) / EMAIL(邮件)。"
                + "适合精准触达（能叫出名字、知道上次配镜时间）。只生成待确认单，不会真的发送。"
                + "微信个人号群发请用 wechat_mass，不要用这个。";
    }

    @Override
    public String argsExample() {
        return "{\"channel\":\"SMS\",\"audience\":\"配镜满一年会员\",\"content\":\"李女士，您上次配镜已满一年，镜片用久了会有细微划痕影响视物清晰度。本周到店可免费复查度数+镜架调校，不收取费用。\"}";
    }

    @Override
    public boolean dangerous() {
        return true;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        validate(args);
        return "OK（已生成待确认单，未发送）";
    }

    @Override
    public String confirmText(Map<String, Object> args, AgentToolContext ctx) {
        validate(args);
        String channel = nvl(args.get("channel")).toUpperCase();
        String content = nvl(args.get("content"));
        String audience = nvl(args.get("audience"));

        StringBuilder sb = new StringBuilder();
        if ("MP".equals(channel)) {
            long openid = ChannelProbe.openidMembers(ctx);
            boolean cfg = ChannelProbe.mpConfigured(ctx);
            sb.append("【公众号消息】").append(audience).append('\n');
            sb.append("可达人数：").append(openid).append(" 人（已关注公众号且有 openid）");
            sb.append("\n公众号配置：").append(cfg ? "已配置" : "⚠ 未配置 appid/appsecret，无法发送");
            sb.append("\n文案：").append(content);
            sb.append("\n\n⚠ 微信客服消息要求用户 48 小时内与公众号互动过，超出会报 45015；")
                    .append("超窗口的会员需要改用模板消息（需服务号并在微信后台报备模板）。");
            if (!cfg) sb.append("\n⚠ 确认后仍发不出去：先去门店后台配置公众号 appid/appsecret。");
        } else if ("SMS".equals(channel)) {
            long phone = ChannelProbe.phoneMembers(ctx);
            boolean cfg = ChannelProbe.smsConfigured(ctx);
            sb.append("【短信】").append(audience).append('\n');
            sb.append("可达人数：").append(phone).append(" 人（会员有手机号）");
            sb.append("\n短信服务商：").append(cfg ? "已配置" : "⚠ 未开通（缺服务商账号）");
            sb.append("\n文案：").append(content);
            if (!cfg) {
                sb.append("\n\n⚠ 短信通道未开通：确认后也发不出去。需要在系统配置里填入短信服务商的")
                        .append("AccessKey/签名/模板ID 才能真正下发。");
            }
        } else {
            long phone = ChannelProbe.phoneMembers(ctx);
            boolean hasEmailCol = ChannelProbe.memberHasEmailColumn(ctx);
            sb.append("【邮件】").append(audience).append('\n');
            if (!hasEmailCol) {
                sb.append("可达人数：0 人 —— 会员表没有 email 字段，没有任何收件人。");
                sb.append("\n\n⚠ 这条通道目前是空的。要用邮件，得先给会员表加 email 字段并让门店补录；")
                        .append("国内眼镜客群邮件打开率也很低，建议改用短信或公众号。");
            } else {
                long emails = 0;
                try {
                    Long v = ctx.jdbc.queryForObject(
                            "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                                    + "AND email IS NOT NULL AND email<>''", Long.class, ctx.storeId);
                    emails = v == null ? 0 : v;
                } catch (Exception ignore) {
                }
                sb.append("可达人数：").append(emails).append(" 人（有邮箱的会员）");
                sb.append("\nSMTP：").append(ChannelProbe.emailConfigured(ctx) ? "已配置" : "⚠ 未配置");
                sb.append("\n文案：").append(content);
            }
            if (phone == 0) sb.append("\n（旁注：本店会员手机号也为 0 条，短信同样不可用）");
        }
        return sb.toString();
    }

    private void validate(Map<String, Object> args) {
        String channel = nvl(args.get("channel")).toUpperCase();
        if (!"MP".equals(channel) && !"SMS".equals(channel) && !"EMAIL".equals(channel)) {
            throw new NonRetryable("channel 只能是 MP / SMS / EMAIL");
        }
        String content = nvl(args.get("content"));
        if ("—".equals(content) || content.length() < 5) {
            throw new NonRetryable("推送文案太短，必须写清具体内容");
        }
        if (content.length() > 500) {
            throw new NonRetryable("推送文案超过 500 字，请精简");
        }
    }
}
