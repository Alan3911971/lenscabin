package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 微信个人号群发（高危，只登记不执行）。
 *
 * 落到门店已有的「微信营销 Agent」群发通道上：
 * 店内虚拟机内官方微信客户端扫码登录 → Agent 模拟人逐条发送 → 已发过的自动跳过。
 * 这里只生成待确认单，真正的任务下发由确认接口写 lc_wx_send_task。
 *
 * ── 必须写进确认单的三个真实约束 ──────────────────────────────────
 * 1. 好友池 phone 全空 → 只能按备注名泛触达，文案里不能出现「你上次买的那副」这种个人化内容。
 * 2. 已发去重：同一批人 7 天内不重复发，否则会被当骚扰。
 * 3. 没有 ONLINE 账号 = 点了确认也发不出去，必须在确认单上先写明。
 */
@Component
public class WechatMassTool implements AgentTool {

    public static final String NAME = "wechat_mass";

    /** 频控：同一联系人 N 天内不重复触达 */
    public static final int COOLDOWN_DAYS = 7;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "【高危·需人工确认】用门店微信个人号给好友池批量发消息。"
                + "适合泛触达（好友池人多但没手机号）。调用前必须先用 segment_audience 确认好友池人数和在线账号数。"
                + "本工具只生成待确认单，不会真的发送。";
    }

    @Override
    public String argsExample() {
        return "{\"audience\":\"沉睡90天以上老客\",\"content\":\"王哥，镜架用久了容易变形压鼻梁，这周来店里免费帮您调校顺便清洗，不用花钱\",\"groupFilter\":\"\"}";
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
        String content = nvl(args.get("content"));
        String groupFilter = nvl(args.get("groupFilter"));
        if ("—".equals(groupFilter)) groupFilter = "";

        long friends = ChannelProbe.friendsInGroups(ctx, groupFilter);
        long online = ChannelProbe.onlineAccounts(ctx);
        String accNames = ChannelProbe.onlineAccountNames(ctx);

        StringBuilder sb = new StringBuilder();
        sb.append("【微信个人号群发】").append(nvl(args.get("audience"))).append('\n');
        sb.append("执行账号：").append(online > 0 ? online + " 个在线（" + accNames + "）" : "⚠ 没有在线微信号").append('\n');
        sb.append("目标好友：").append(groupFilter.isEmpty() ? "全部好友池" : "分组「" + groupFilter + "」")
                .append("，共 ").append(friends).append(" 人");
        sb.append("\n去重：同一好友 ").append(COOLDOWN_DAYS).append(" 天内已发过的不再重复发");
        sb.append("\n文案：").append(content);
        sb.append("\n\n⚠ 好友池手机号为空，只能按微信备注名泛触达，文案里不要写「你上次买的」这类个人化内容。");
        if (online == 0) {
            sb.append("\n⚠ 当前无在线微信号：确认后任务会排队，等手机扫码上线才会真正发出。");
        }
        return sb.toString();
    }

    private void validate(Map<String, Object> args) {
        String content = nvl(args.get("content"));
        if ("—".equals(content) || content.length() < 5) {
            throw new NonRetryable("群发文案太短，必须写清具体内容");
        }
        if (content.length() > 500) {
            throw new NonRetryable("群发文案超过 500 字，微信里没人看长文，请精简到 150 字内");
        }
    }
}
